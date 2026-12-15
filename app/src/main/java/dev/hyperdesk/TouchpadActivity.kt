package dev.hyperdesk

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import dev.hyperdesk.shell.ShellClient
import dev.hyperdesk.shell.ShellServer.Pointer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns the phone's OLED screen into a Precision Trackpad, Touch Bar, Media Deck, Shortcut Deck,
 * and Numpad for the desktop monitor.
 */
class TouchpadActivity : Activity() {
    companion object {
        private const val BTN_LEFT = 272
        private const val BTN_RIGHT = 273
        private const val BTN_MIDDLE = 274

        @Volatile private var instance: TouchpadActivity? = null

        /** Bring the touchpad to the front on the phone with its keyboard up. */
        fun showKeyboard(ctx: Context) {
            val a = instance
            if (a != null && a.resumed) a.setKeyboard(true) else open(ctx, keyboard = true)
        }

        fun hideKeyboard() { instance?.setKeyboard(false) }

        fun open(ctx: Context, keyboard: Boolean = false) {
            val i = Intent(ctx, TouchpadActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("keyboard", keyboard)
            val o = ActivityOptions.makeBasic()
            o.launchDisplayId = 0
            try { ctx.startActivity(i, o.toBundle()) } catch (_: Exception) {}
        }
    }

    private enum class DeckMode(val label: String) {
        PAD("Pad"),
        KB("KB"),
        KEYS("Keys"),
        MEDIA("Media"),
        NUMPAD("123"),
    }

    private enum class HapticKind { CLICK, TICK, SNAP }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var outerFrame: FrameLayout
    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private var bottomBar: LinearLayout? = null
    private lateinit var wsRow: LinearLayout
    private lateinit var padContainer: FrameLayout
    private lateinit var padView: PadView
    private var leftDeck: FrameLayout? = null
    private var keysDeck: LinearLayout? = null
    private var mediaDeck: LinearLayout? = null
    private var numpadDeck: LinearLayout? = null
    private var landscapeKeyboard: LandscapeKeyboard? = null
    private var preBlackoutDeck: DeckMode? = null
    private lateinit var tuningOverlay: FrameLayout
    private lateinit var typer: EditText

    private var statusView: TextView? = null
    private var hudView: TextView? = null
    private var dimBtn: TextView? = null
    private val hideOnBlackout = ArrayList<View>()
    private var volumeSeek: SeekBar? = null
    private var volumeLabel: TextView? = null

    private var isLandscape = false
    private val monoRegular = Typeface.MONOSPACE
    private val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private var appliedTheme: Theme? = null

    private val wsButtons = ArrayList<TextView>()
    private val modeButtons = HashMap<DeckMode, TextView>()
    private val modifierChips = HashMap<Int, TextView>()
    private var activeModifiers = 0

    // Inline tuning controls synced on open/resume
    private var ptrSeek: SeekBar? = null
    private var ptrVal: TextView? = null
    private var scrSeek: SeekBar? = null
    private var scrVal: TextView? = null
    private var dimSeek: SeekBar? = null
    private var dimVal: TextView? = null
    private val tuningSyncs = ArrayList<() -> Unit>()

    private var deckMode = DeckMode.PAD
    /** 0 = normal, 1 = dim (custom %), 2 = pure black OLED blackout (1% brightness, zero chrome). */
    private var oledStage = 1
    private var lastLitStage = 1
    private var resumed = false
    private var wantKeyboard = false

    private val hideHud = Runnable {
        hudView?.animate()?.alpha(0f)?.setDuration(240)?.start()
    }
    private val idleBlackoutRunnable = Runnable {
        if (resumed && oledStage != 2 && Prefs.touchpadIdleBlackout > 0 && tuningOverlay.visibility != View.VISIBLE) {
            setOledStage(2)
        }
    }

    private fun resetIdleTimer() {
        ui.removeCallbacks(idleBlackoutRunnable)
        val secs = Prefs.touchpadIdleBlackout
        if (resumed && oledStage != 2 && secs > 0) {
            ui.postDelayed(idleBlackoutRunnable, secs * 1000L)
        }
    }

    private fun applyKeepAwake() {
        if (Prefs.touchpadKeepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("keyboard", false)) {
            wantKeyboard = true
            if (resumed) setKeyboard(true)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("oledStage", oledStage)
        outState.putInt("lastLitStage", lastLitStage)
    }

    override fun onPause() {
        resumed = false
        ui.removeCallbacks(idleBlackoutRunnable)
        padView.cancelTransientState()
        super.onPause()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun setKeyboard(show: Boolean) {
        val imm = getSystemService(InputMethodManager::class.java)
        if (show) {
            if (oledStage == 2) setOledStage(lastLitStage)
            typer.requestFocus()
            // The window may have only just gained focus; the keyboard request is ignored before that.
            typer.postDelayed({ imm.showSoftInput(typer, 0) }, 120)
        } else {
            imm.hideSoftInputFromWindow(typer.windowToken, 0)
        }
    }

    private fun toggleKeyboard() =
        setKeyboard(window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) != true)

    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun desk() = DeskService.instance?.desk

    private fun haptic(kind: HapticKind) {
        if (!Prefs.touchpadHaptics || !::padView.isInitialized) return
        val flag = when (kind) {
            HapticKind.CLICK -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
            HapticKind.TICK -> HapticFeedbackConstants.CLOCK_TICK
            HapticKind.SNAP -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CONTEXT_CLICK
        }
        padView.performHapticFeedback(flag)
    }

    private fun flashHud(text: String) {
        val h = hudView ?: return
        if (oledStage == 2) return
        h.text = text
        h.animate().cancel()
        h.alpha = 1f
        ui.removeCallbacks(hideHud)
        ui.postDelayed(hideHud, 1300)
    }

    private fun pillBg(color: Int, radiusDp: Int = 0, strokeColor: Int? = C.stroke.toArgb(), strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null && strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun syncSystemBars(black: Boolean) {
        val bg = if (black) Color.BLACK else C.bg.toArgb()
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val flags = if (!black && !C.dark) mask else 0
        window.insetsController?.setSystemBarsAppearance(flags, mask)
    }

    private fun toggleOrientation() {
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        C.apply(this)
        appliedTheme = C.theme
        instance = this
        wantKeyboard = intent.getBooleanExtra("keyboard", false)
        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        applyKeepAwake()

        outerFrame = FrameLayout(this).apply {
            setBackgroundColor(C.bg.toArgb())
            clipChildren = false
            clipToPadding = false
        }
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.bg.toArgb())
            clipChildren = false
            clipToPadding = false
            if (isLandscape) setPadding(dp(6), dp(6), dp(6), dp(6))
            else setPadding(dp(10), dp(8), dp(10), dp(10))
        }

        // Shared pad container (full-height right panel in landscape, or center area in portrait)
        padContainer = FrameLayout(this)
        padView = PadView(this)
        padContainer.addView(padView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        statusView = TextView(this).apply {
            setTextColor(C.dim.toArgb())
            textSize = if (isLandscape) 11.5f else 13f
            typeface = monoRegular
            gravity = Gravity.CENTER
            isClickable = false
            alpha = 0.78f
        }
        padContainer.addView(
            statusView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                val m = dp(if (isLandscape) 14 else 28)
                leftMargin = m; rightMargin = m
            },
        )

        hudView = TextView(this).apply {
            setTextColor(C.text.toArgb())
            textSize = 13f
            typeface = monoBold
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = pillBg(C.bg.toArgb(), radiusDp = 0, strokeColor = C.accent.toArgb(), strokeDp = 2)
            alpha = 0f
            isClickable = false
        }
        padContainer.addView(
            hudView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(12)
            },
        )

        fun holdMouseButton(text: String, btnCode: Int): TextView = TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(C.text.toArgb())
            textSize = if (isLandscape) 11.5f else 13f
            typeface = monoBold
            val idleBg = pillBg(C.surface.toArgb(), radiusDp = 0)
            val activeBg = pillBg(C.accent.toArgb(), radiusDp = 0, strokeColor = C.accent.toArgb())
            background = idleBg
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.background = activeBg
                        (v as TextView).setTextColor(C.onAccent.toArgb())
                        haptic(HapticKind.CLICK)
                        ShellClient.pointer(Pointer.BUTTON, btnCode, 1)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = idleBg
                        (v as TextView).setTextColor(C.text.toArgb())
                        ShellClient.pointer(Pointer.BUTTON, btnCode, 0)
                    }
                }
                true
            }
        }

        fun clickToolButton(text: String, textSizeSp: Float = 13f, onClick: () -> Unit): TextView = TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(C.text.toArgb())
            textSize = textSizeSp
            typeface = monoRegular
            background = pillBg(C.surface.toArgb(), radiusDp = 0)
            setOnClickListener { haptic(HapticKind.TICK); onClick() }
        }

        if (isLandscape) {
            topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(8))
            }

            // Top-left mouse cluster under the left thumb
            fun addMouseChip(label: String, widthDp: Int, heightDp: Int, code: Int) {
                val b = holdMouseButton(label, code)
                hideOnBlackout += b
                topBar.addView(b, LinearLayout.LayoutParams(dp(widthDp), dp(heightDp)).apply { rightMargin = dp(4) })
            }
            addMouseChip("Left", 60, 44, BTN_LEFT)
            addMouseChip("Right", 60, 44, BTN_RIGHT)
            addMouseChip("Mid", 42, 44, BTN_MIDDLE)

            // Deck mode tabs (Pad | KB | Keys | Media | 123)
            val modesRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), 0, dp(4), 0)
            }
            hideOnBlackout += modesRow
            for (m in DeckMode.entries) {
                val tab = TextView(this).apply {
                    text = m.label
                    gravity = Gravity.CENTER
                    textSize = 11f
                    typeface = monoBold
                    setPadding(dp(7), dp(4), dp(7), dp(4))
                    setOnClickListener {
                        haptic(HapticKind.TICK)
                        switchDeck(m)
                    }
                }
                modeButtons[m] = tab
                modesRow.addView(tab, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                    leftMargin = dp(2)
                })
            }
            topBar.addView(modesRow)

            wsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            hideOnBlackout += wsRow
            topBar.addView(wsRow, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val rotateBtn = clickToolButton("↻", 13f) { toggleOrientation() }
            val gearBtn = clickToolButton("⚙", 12f) { toggleTuningOverlay() }
            hideOnBlackout += rotateBtn
            hideOnBlackout += gearBtn
            topBar.addView(rotateBtn, LinearLayout.LayoutParams(dp(34), dp(38)).apply { leftMargin = dp(3) })
            topBar.addView(gearBtn, LinearLayout.LayoutParams(dp(34), dp(38)).apply { leftMargin = dp(3) })

            dimBtn = clickToolButton("Dim", 11.5f) { setOledStage(if (oledStage == 0) 1 else 0) }.apply {
                setOnLongClickListener {
                    haptic(HapticKind.SNAP)
                    setOledStage(2)
                    true
                }
            }
            topBar.addView(dimBtn, LinearLayout.LayoutParams(dp(46), dp(38)).apply { leftMargin = dp(3) })

            rootLayout.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

            val bodyRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                clipToPadding = false
            }

            val deck = FrameLayout(this).apply {
                clipChildren = false
                clipToPadding = false
            }
            leftDeck = deck
            val kb = LandscapeKeyboard(
                this,
                deskProvider = ::desk,
                hapticsEnabled = { Prefs.touchpadHaptics },
                onKeyFlash = ::flashHud,
            )
            landscapeKeyboard = kb
            deck.addView(kb, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

            keysDeck = buildKeysDeck().also {
                it.visibility = View.GONE
                deck.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            mediaDeck = buildMediaDeck().also {
                it.visibility = View.GONE
                deck.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            numpadDeck = buildNumpadDeck().also {
                it.visibility = View.GONE
                deck.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            bodyRow.addView(deck, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 2.35f))
            bodyRow.addView(
                padContainer,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f).apply { leftMargin = dp(8) },
            )
            rootLayout.addView(bodyRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            // Portrait: Touch Bar -> Deck -> Bottom click bar
            topBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(8))
            }
            hideOnBlackout += topBar
            wsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topBar.addView(wsRow, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val modesRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (m in DeckMode.entries.filter { it != DeckMode.KB }) {
                val tab = TextView(this).apply {
                    text = m.label
                    gravity = Gravity.CENTER
                    textSize = 12f
                    typeface = monoBold
                    setPadding(dp(9), dp(6), dp(9), dp(6))
                    setOnClickListener {
                        haptic(HapticKind.TICK)
                        switchDeck(m)
                    }
                }
                modeButtons[m] = tab
                modesRow.addView(tab, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)).apply {
                    leftMargin = dp(3)
                })
            }
            val rotateBtn = TextView(this).apply {
                text = "↻"
                gravity = Gravity.CENTER
                textSize = 14f
                typeface = monoRegular
                setTextColor(C.text.toArgb())
                background = pillBg(C.field.toArgb(), radiusDp = 0)
                setOnClickListener {
                    haptic(HapticKind.TICK)
                    toggleOrientation()
                }
            }
            modesRow.addView(rotateBtn, LinearLayout.LayoutParams(dp(34), dp(34)).apply { leftMargin = dp(3) })
            topBar.addView(modesRow)
            rootLayout.addView(topBar)

            val deck = FrameLayout(this)
            deck.addView(padContainer, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

            keysDeck = buildKeysDeck().also {
                it.visibility = View.GONE
                deck.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            mediaDeck = buildMediaDeck().also {
                it.visibility = View.GONE
                deck.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            numpadDeck = buildNumpadDeck().also {
                it.visibility = View.GONE
                deck.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            rootLayout.addView(deck, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
            }
            bottomBar = bar
            fun addBottom(v: View, weight: Float, hideInBlack: Boolean = true) {
                if (hideInBlack) hideOnBlackout += v
                bar.addView(v, LinearLayout.LayoutParams(0, dp(54), weight).apply { setMargins(dp(3), 0, dp(3), 0) })
            }
            addBottom(holdMouseButton("Left", BTN_LEFT), 1.8f)
            addBottom(holdMouseButton("Mid", BTN_MIDDLE), 0.9f)
            addBottom(holdMouseButton("Right", BTN_RIGHT), 1.5f)
            addBottom(clickToolButton("Kb", 13f, ::toggleKeyboard), 1.0f)
            addBottom(clickToolButton("⚙", 13f) { toggleTuningOverlay() }, 0.95f)
            dimBtn = clickToolButton("Dim", 13f) { setOledStage(if (oledStage == 0) 1 else 0) }.apply {
                setOnLongClickListener {
                    haptic(HapticKind.SNAP)
                    setOledStage(2)
                    true
                }
            }
            addBottom(dimBtn!!, 1.15f, hideInBlack = false)
            rootLayout.addView(bar)
        }

        // Hidden single-space EditText to bridge the phone's IME onto the monitor
        typer = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            setText(" ")
            setSelection(1)
            addTextChangedListener(object : TextWatcher {
                private var busy = false
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable) {
                    if (busy) return
                    val d = desk()
                    if (s.isEmpty()) d?.sendKey(KeyEvent.KEYCODE_DEL)
                    else if (s.length > 1) {
                        for (part in s.substring(1).split('\n').withIndex()) {
                            if (part.index > 0) d?.sendKey(KeyEvent.KEYCODE_ENTER)
                            if (part.value.isNotEmpty()) d?.typeText(part.value)
                        }
                    }
                    busy = true
                    s.replace(0, s.length, " ")
                    typer.setSelection(1)
                    busy = false
                }
            })
            setOnEditorActionListener { _, _, _ -> desk()?.sendKey(KeyEvent.KEYCODE_ENTER); true }
        }
        outerFrame.addView(typer, FrameLayout.LayoutParams(1, 1))
        outerFrame.addView(rootLayout, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Live Tuning Overlay
        tuningOverlay = buildTuningOverlay()
        tuningOverlay.visibility = View.GONE
        outerFrame.addView(tuningOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        setContentView(outerFrame)
        outerFrame.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(android.view.WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }

        rebuildWorkspaces()
        switchDeck(if (isLandscape) DeckMode.KB else DeckMode.PAD)
        val initialOled = savedInstanceState?.getInt("oledStage") ?: Prefs.touchpadDefaultOled
        lastLitStage = savedInstanceState?.getInt("lastLitStage") ?: if (initialOled != 2) initialOled else 1
        setOledStage(initialOled)
    }

    // ---- Deck Builders ----------------------------------------------------------------------------

    private fun makeActionKey(
        label: String,
        weight: Float = 1f,
        accent: Boolean = false,
        modStyle: Boolean = false,
        repeatable: Boolean = false,
        onClick: () -> Unit,
    ): TextView =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = if (isLandscape) 12f else 13f
            typeface = monoBold
            val bg = when {
                accent -> C.accent.toArgb()
                modStyle -> C.code.toArgb()
                else -> C.surface.toArgb()
            }
            setTextColor(if (accent) C.onAccent.toArgb() else C.text.toArgb())
            background = pillBg(bg, radiusDp = 0, strokeColor = if (accent) C.accent.toArgb() else C.stroke.toArgb())
            if (repeatable) {
                var repeating = false
                val repeatTask = object : Runnable {
                    override fun run() {
                        if (!repeating) return
                        haptic(HapticKind.TICK)
                        onClick()
                        postDelayed(this, 60L)
                    }
                }
                setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.alpha = 0.65f
                            haptic(HapticKind.CLICK)
                            onClick()
                            repeating = true
                            postDelayed(repeatTask, 380L)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            v.alpha = 1f
                            repeating = false
                            removeCallbacks(repeatTask)
                        }
                    }
                    true
                }
            } else {
                setOnClickListener {
                    haptic(HapticKind.CLICK)
                    onClick()
                }
            }
            val m = dp(if (isLandscape) 2 else 3)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight).apply {
                setMargins(m, m, m, m)
            }
        }

    private fun makeRow(vararg views: View, rowWeight: Float = 1f): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (v in views) addView(v)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, rowWeight)
        }

    private fun sendShortcutKey(code: Int, fixedMeta: Int = 0) {
        val d = desk() ?: return
        val meta = fixedMeta or activeModifiers
        d.dispatchVirtualKey(code, meta)
        if (activeModifiers != 0) {
            activeModifiers = 0
            refreshModifierChips()
        }
    }

    private fun refreshModifierChips() {
        for ((bit, v) in modifierChips) {
            val on = (activeModifiers and bit) != 0
            v.setTextColor(if (on) C.onAccent.toArgb() else C.text.toArgb())
            v.background = pillBg(
                if (on) C.accent.toArgb() else C.code.toArgb(),
                radiusDp = 0,
                strokeColor = if (on) C.accent.toArgb() else C.stroke.toArgb(),
            )
        }
    }

    private fun buildKeysDeck(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(2), 0, dp(2))

        val mods = listOf(
            KeyEvent.META_CTRL_ON to "Ctrl",
            KeyEvent.META_ALT_ON to "Alt",
            KeyEvent.META_META_ON to "Super",
            KeyEvent.META_SHIFT_ON to "Shift",
        )
        val modRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.9f)
        }
        for ((bit, name) in mods) {
            val chip = makeActionKey(name, modStyle = true) {
                activeModifiers = activeModifiers xor bit
                refreshModifierChips()
            }
            modifierChips[bit] = chip
            modRow.addView(chip)
        }
        addView(modRow)

        addView(makeRow(
            makeActionKey("Undo") { sendShortcutKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON) },
            makeActionKey("Redo") { sendShortcutKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON) },
            makeActionKey("Cut") { sendShortcutKey(KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON) },
            makeActionKey("Copy") { sendShortcutKey(KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON) },
            makeActionKey("Paste") { sendShortcutKey(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON) },
            makeActionKey("All") { sendShortcutKey(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON) },
        ))

        addView(makeRow(
            makeActionKey("Esc", modStyle = true) { sendShortcutKey(KeyEvent.KEYCODE_ESCAPE) },
            makeActionKey("Tab", modStyle = true) { sendShortcutKey(KeyEvent.KEYCODE_TAB) },
            makeActionKey("Alt+Tab", weight = 1.25f, modStyle = true) { desk()?.switchNextAutoCommit(false) },
            makeActionKey("⌫", modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_DEL) },
            makeActionKey("Del", modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_FORWARD_DEL) },
            makeActionKey("⏎", weight = 1.2f, accent = true) { sendShortcutKey(KeyEvent.KEYCODE_ENTER) },
        ))

        addView(makeRow(
            makeActionKey("Menu") { desk()?.toggleMenu() },
            makeActionKey("Apps") { desk()?.toggleApps() },
            makeActionKey("Overvw") { desk()?.toggleOverview() },
            makeActionKey("Quake") { desk()?.toggleQuake() },
            makeActionKey("Float") { desk()?.toggleFloating() },
            makeActionKey("Full") { desk()?.focusedTask()?.let { desk()?.toggleFullscreen(it) } },
            makeActionKey("Close", modStyle = true) { desk()?.focusedTask()?.let { desk()?.close(it) } },
        ))

        // True 2-row Inverted-T thumb navigation cluster at the bottom
        addView(makeRow(
            makeActionKey("Home", modStyle = true) { sendShortcutKey(KeyEvent.KEYCODE_MOVE_HOME) },
            makeActionKey("PgUp", modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_PAGE_UP) },
            makeActionKey("↑", weight = 1.2f, modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_DPAD_UP) },
            makeActionKey("PgDn", modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_PAGE_DOWN) },
            makeActionKey("End", modStyle = true) { sendShortcutKey(KeyEvent.KEYCODE_MOVE_END) },
        ))

        addView(makeRow(
            makeActionKey("Back", modStyle = true) { sendShortcutKey(KeyEvent.KEYCODE_BACK) },
            makeActionKey("←", weight = 1.2f, modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_DPAD_LEFT) },
            makeActionKey("↓", weight = 1.2f, modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_DPAD_DOWN) },
            makeActionKey("→", weight = 1.2f, modStyle = true, repeatable = true) { sendShortcutKey(KeyEvent.KEYCODE_DPAD_RIGHT) },
            makeActionKey("Space") { sendShortcutKey(KeyEvent.KEYCODE_SPACE) },
        ))
    }

    private fun dispatchMediaKey(code: Int) {
        val am = getSystemService(AudioManager::class.java)
        val now = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun syncVolumeSlider() {
        val am = getSystemService(AudioManager::class.java) ?: return
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeSeek?.max = max
        volumeSeek?.progress = cur
        volumeLabel?.text = "Volume ${((cur * 100f) / max).toInt()}%"
    }

    private fun buildMediaDeck(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(2), dp(4), dp(2), dp(4))

        addView(makeRow(
            makeActionKey("Night Light") { desk()?.toggleNightLight() },
            makeActionKey("Screenshot") { desk()?.screenshot() },
            makeActionKey("Region Shot") { desk()?.regionScreenshot() },
        ))

        addView(makeRow(
            makeActionKey("Record") { desk()?.toggleRecording() },
            makeActionKey("Quick Panel") { desk()?.toggleQuick() },
            makeActionKey("Lock Screen", modStyle = true) {
                DeskService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            },
        ))

        val volBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = pillBg(C.code.toArgb(), radiusDp = 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f).apply {
                setMargins(dp(3), dp(4), dp(3), dp(4))
            }
        }
        val volTop = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val lbl = TextView(context).apply {
            setTextColor(C.text.toArgb())
            textSize = 13f
            typeface = monoBold
        }
        volumeLabel = lbl
        volTop.addView(lbl, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val muteBtn = TextView(context).apply {
            text = "Mute"
            setTextColor(C.text.toArgb())
            textSize = 12f
            typeface = monoRegular
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = pillBg(C.surface.toArgb(), radiusDp = 0)
            setOnClickListener {
                haptic(HapticKind.CLICK)
                getSystemService(AudioManager::class.java)?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
                syncVolumeSlider()
            }
        }
        volTop.addView(muteBtn)
        volBox.addView(volTop)

        val sb = SeekBar(context).apply {
            val tint = android.content.res.ColorStateList.valueOf(C.accent.toArgb())
            progressTintList = tint
            thumbTintList = tint
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val am = getSystemService(AudioManager::class.java) ?: return
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0)
                    val m = max.coerceAtLeast(1)
                    lbl.text = "Volume ${((p * 100f) / m).toInt()}%"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { haptic(HapticKind.TICK) }
            })
        }
        volumeSeek = sb
        volBox.addView(sb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(4)
        })
        addView(volBox)
        syncVolumeSlider()

        // Tall thumb-zone transport controls at the bottom
        addView(makeRow(
            makeActionKey("Prev", weight = 1f) { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
            makeActionKey("Play / Pause", weight = 1.8f, accent = true) { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
            makeActionKey("Next", weight = 1f) { dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) },
            rowWeight = 1.25f,
        ))
    }

    private fun buildNumpadDeck(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(2), dp(4), dp(2), dp(4))

        addView(makeRow(
            makeActionKey("(", modStyle = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_9, KeyEvent.META_SHIFT_ON) },
            makeActionKey(")", modStyle = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_0, KeyEvent.META_SHIFT_ON) },
            makeActionKey("Tab", modStyle = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_TAB) },
            makeActionKey("⌫", modStyle = true, repeatable = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_DEL) },
            rowWeight = 0.78f,
        ))
        addView(makeRow(
            makeActionKey("7") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_7) },
            makeActionKey("8") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_8) },
            makeActionKey("9") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_9) },
            makeActionKey("/", modStyle = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_SLASH) },
        ))
        addView(makeRow(
            makeActionKey("4") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_4) },
            makeActionKey("5") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_5) },
            makeActionKey("6") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_6) },
            makeActionKey("*", modStyle = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_NUMPAD_MULTIPLY) },
        ))
        addView(makeRow(
            makeActionKey("1") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_1) },
            makeActionKey("2") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_2) },
            makeActionKey("3") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_3) },
            makeActionKey("-", modStyle = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_MINUS) },
        ))
        addView(makeRow(
            makeActionKey("0", weight = 1.5f) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_0) },
            makeActionKey(".") { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_PERIOD) },
            makeActionKey("+", modStyle = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_EQUALS, KeyEvent.META_SHIFT_ON) },
            makeActionKey("⏎", weight = 1.5f, accent = true) { desk()?.dispatchVirtualKey(KeyEvent.KEYCODE_ENTER) },
        ))
    }

    // ---- Inline Live Tuning Overlay ---------------------------------------------------------------

    private fun buildTuningOverlay(): FrameLayout {
        val scrim = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(180, 0, 0, 0))
            setOnClickListener { toggleTuningOverlay(false) }
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = pillBg(C.bg.toArgb(), radiusDp = 0, strokeColor = C.accent.toArgb(), strokeDp = 2)
            isClickable = true
        }
        card.addView(TextView(this).apply {
            text = "Touchpad Settings"
            setTextColor(C.text.toArgb())
            textSize = 17f
            typeface = monoBold
        })

        fun addSection(title: String) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(14)
                }
            }
            val lbl = TextView(this).apply {
                text = title.uppercase()
                setTextColor(C.accent.toArgb())
                textSize = 11f
                typeface = monoBold
            }
            val sep = View(this).apply {
                setBackgroundColor(C.stroke.toArgb())
                layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f).apply {
                    leftMargin = dp(10)
                }
            }
            row.addView(lbl)
            row.addView(sep)
            card.addView(row)
        }

        fun addLiveSlider(
            label: String,
            min: Int,
            max: Int,
            step: Int = 5,
            get: () -> Int,
            set: (Int) -> Unit,
            onRefs: (SeekBar, TextView) -> Unit,
        ) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(4))
            }
            val titleTv = TextView(this).apply {
                text = label
                setTextColor(C.text.toArgb())
                textSize = 14f
                typeface = monoRegular
            }
            val valTv = TextView(this).apply {
                text = "${get()}%"
                setTextColor(C.accent.toArgb())
                textSize = 14f
                typeface = monoBold
                gravity = Gravity.END
            }
            val minus = TextView(this).apply {
                text = "−"
                gravity = Gravity.CENTER
                typeface = monoRegular
                setTextColor(C.text.toArgb())
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = pillBg(C.field.toArgb(), radiusDp = 0)
            }
            val plus = TextView(this).apply {
                text = "+"
                gravity = Gravity.CENTER
                typeface = monoRegular
                setTextColor(C.text.toArgb())
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = pillBg(C.field.toArgb(), radiusDp = 0)
            }
            row.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(valTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
            row.addView(minus, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(4) })
            row.addView(plus)
            card.addView(row)

            val sb = SeekBar(this).apply {
                val tint = android.content.res.ColorStateList.valueOf(C.accent.toArgb())
                progressTintList = tint
                thumbTintList = tint
                this.max = max - min
                progress = (get() - min).coerceIn(0, this.max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        val v = min + p
                        set(v)
                        valTv.text = "$v%"
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) { haptic(HapticKind.TICK) }
                })
            }
            minus.setOnClickListener {
                val next = (get() - step).coerceIn(min, max)
                set(next); sb.progress = next - min; valTv.text = "$next%"
                haptic(HapticKind.TICK)
            }
            plus.setOnClickListener {
                val next = (get() + step).coerceIn(min, max)
                set(next); sb.progress = next - min; valTv.text = "$next%"
                haptic(HapticKind.TICK)
            }
            onRefs(sb, valTv)
            card.addView(sb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }

        fun addChipGrid(items: List<Triple<String, () -> Boolean, (Boolean) -> Unit>>) {
            for (pair in items.chunked(2)) {
                val r = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, 0)
                }
                for ((idx, item) in pair.withIndex()) {
                    val (name, get, set) = item
                    val chip = TextView(this).apply {
                        gravity = Gravity.CENTER
                        textSize = 13f
                        typeface = monoBold
                        setPadding(dp(8), dp(10), dp(8), dp(10))
                    }
                    fun sync() {
                        val on = get()
                        chip.text = if (on) "$name ✓" else name
                        chip.setTextColor(if (on) C.onAccent.toArgb() else C.text.toArgb())
                        chip.background = pillBg(
                            if (on) C.accent.toArgb() else C.field.toArgb(),
                            radiusDp = 0,
                            strokeColor = if (on) C.accent.toArgb() else C.stroke.toArgb(),
                        )
                    }
                    sync()
                    tuningSyncs.add(::sync)
                    chip.setOnClickListener {
                        set(!get())
                        sync()
                        haptic(HapticKind.CLICK)
                    }
                    r.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx == 0 && pair.size > 1) rightMargin = dp(6)
                    })
                }
                card.addView(r)
            }
        }

        fun addChoiceRow(title: String, choices: List<Pair<Int, String>>, get: () -> Int, set: (Int) -> Unit) {
            card.addView(TextView(this).apply {
                text = title
                setTextColor(C.text.toArgb())
                textSize = 13f
                typeface = monoRegular
                setPadding(0, dp(10), 0, dp(6))
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val pills = ArrayList<Pair<Int, TextView>>()
            fun sync() {
                val cur = get()
                for ((v, tv) in pills) {
                    val on = v == cur
                    tv.setTextColor(if (on) C.onAccent.toArgb() else C.text.toArgb())
                    tv.background = pillBg(
                        if (on) C.accent.toArgb() else C.field.toArgb(),
                        radiusDp = 0,
                        strokeColor = if (on) C.accent.toArgb() else C.stroke.toArgb(),
                    )
                }
            }
            for ((idx, pair) in choices.withIndex()) {
                val (v, label) = pair
                val tv = TextView(this).apply {
                    text = label
                    gravity = Gravity.CENTER
                    textSize = 12f
                    typeface = monoBold
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    setOnClickListener {
                        set(v)
                        sync()
                        haptic(HapticKind.TICK)
                    }
                }
                pills.add(v to tv)
                row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < choices.lastIndex) rightMargin = dp(6)
                })
            }
            sync()
            tuningSyncs.add(::sync)
            card.addView(row)
        }

        addSection("Pointer & scrolling")
        addLiveSlider(
            "Pointer sensitivity",
            TouchpadMath.MIN_SENSITIVITY,
            TouchpadMath.MAX_SENSITIVITY,
            step = 5,
            get = { Prefs.touchpadSensitivity },
            set = { Prefs.touchpadSensitivity = it },
        ) { s, t -> ptrSeek = s; ptrVal = t }

        addLiveSlider(
            "Scroll speed",
            TouchpadMath.MIN_SCROLL_SPEED,
            TouchpadMath.MAX_SCROLL_SPEED,
            step = 5,
            get = { Prefs.touchpadScrollSpeed },
            set = { Prefs.touchpadScrollSpeed = it },
        ) { s, t -> scrSeek = s; scrVal = t }

        addChipGrid(listOf(
            Triple("Accel", { Prefs.touchpadAccel }, { v: Boolean -> Prefs.touchpadAccel = v }),
            Triple("Natural", { Prefs.touchpadNaturalScroll }, { v: Boolean -> Prefs.touchpadNaturalScroll = v }),
            Triple("Inertia", { Prefs.touchpadInertia }, { v: Boolean -> Prefs.touchpadInertia = v }),
        ))

        addSection("Gestures & feedback")
        addChipGrid(listOf(
            Triple("Tap Click", { Prefs.touchpadTapClick }, { v: Boolean -> Prefs.touchpadTapClick = v }),
            Triple("3-Finger Drag", { Prefs.touchpadThreeFingerDrag }, { v: Boolean -> Prefs.touchpadThreeFingerDrag = v }),
            Triple("Pinch Zoom", { Prefs.touchpadPinchZoom }, { v: Boolean -> Prefs.touchpadPinchZoom = v }),
            Triple("Edge Swipes", { Prefs.touchpadEdgeSwipes }, { v: Boolean -> Prefs.touchpadEdgeSwipes = v }),
            Triple("Haptics", { Prefs.touchpadHaptics }, { v: Boolean -> Prefs.touchpadHaptics = v }),
        ))

        addSection("OLED display & battery")
        addChoiceRow("Default mode on open", listOf(0 to "Normal", 1 to "Dim", 2 to "Blackout"), { Prefs.touchpadDefaultOled }) {
            Prefs.touchpadDefaultOled = it
        }
        addLiveSlider(
            "Dim brightness",
            1,
            50,
            step = 1,
            get = { Prefs.touchpadDimBrightness },
            set = { v ->
                Prefs.touchpadDimBrightness = v
                if (oledStage == 1) {
                    val lp = window.attributes
                    lp.screenBrightness = TouchpadMath.dimBrightness(v, currentSystemLinearBrightness())
                    window.attributes = lp
                }
            },
        ) { s, t -> dimSeek = s; dimVal = t }
        addChoiceRow("Idle OLED blackout", listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "60s"), { Prefs.touchpadIdleBlackout }) {
            Prefs.touchpadIdleBlackout = it
            resetIdleTimer()
        }
        addChipGrid(listOf(
            Triple("Pixel Dither", { Prefs.touchpadTouchGlow }, { v: Boolean ->
                Prefs.touchpadTouchGlow = v
                if (!v) padView.clearDither()
                padView.invalidate()
            }),
            Triple("Keep Awake", { Prefs.touchpadKeepAwake }, { v: Boolean -> Prefs.touchpadKeepAwake = v; applyKeepAwake() }),
        ))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        }
        val resetBtn = TextView(this).apply {
            text = "Reset defaults"
            gravity = Gravity.CENTER
            setTextColor(C.text.toArgb())
            textSize = 13f
            typeface = monoRegular
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = pillBg(C.field.toArgb(), radiusDp = 0)
            setOnClickListener {
                Prefs.touchpadSensitivity = 100
                Prefs.touchpadScrollSpeed = 100
                Prefs.touchpadAccel = true
                Prefs.touchpadNaturalScroll = true
                Prefs.touchpadInertia = true
                Prefs.touchpadTapClick = true
                Prefs.touchpadThreeFingerDrag = false
                Prefs.touchpadPinchZoom = true
                Prefs.touchpadEdgeSwipes = true
                Prefs.touchpadHaptics = true
                Prefs.touchpadDefaultOled = 1
                Prefs.touchpadDimBrightness = 3
                Prefs.touchpadIdleBlackout = 0
                Prefs.touchpadTouchGlow = true
                Prefs.touchpadKeepAwake = true
                applyKeepAwake()
                resetIdleTimer()
                if (oledStage == 1) setOledStage(1)
                syncTuningOverlay()
                haptic(HapticKind.SNAP)
            }
        }
        val doneBtn = TextView(this).apply {
            text = "Done"
            gravity = Gravity.CENTER
            setTextColor(C.onAccent.toArgb())
            textSize = 13f
            typeface = monoBold
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = pillBg(C.accent.toArgb(), radiusDp = 0, strokeColor = C.accent.toArgb())
            setOnClickListener { toggleTuningOverlay(false) }
        }
        actions.addView(resetBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        actions.addView(doneBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(actions)

        scroll.addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        scrim.addView(
            scroll,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                leftMargin = dp(18); rightMargin = dp(18); topMargin = dp(24); bottomMargin = dp(24)
            },
        )
        return scrim
    }

    private fun syncTuningOverlay() {
        ptrSeek?.progress = (Prefs.touchpadSensitivity - TouchpadMath.MIN_SENSITIVITY).coerceAtLeast(0)
        ptrVal?.text = "${Prefs.touchpadSensitivity}%"
        scrSeek?.progress = (Prefs.touchpadScrollSpeed - TouchpadMath.MIN_SCROLL_SPEED).coerceAtLeast(0)
        scrVal?.text = "${Prefs.touchpadScrollSpeed}%"
        dimSeek?.progress = (Prefs.touchpadDimBrightness - 1).coerceAtLeast(0)
        dimVal?.text = "${Prefs.touchpadDimBrightness}%"
        tuningSyncs.forEach { it() }
    }

    private fun toggleTuningOverlay(force: Boolean? = null) {
        val show = force ?: (tuningOverlay.visibility != View.VISIBLE)
        if (show) {
            syncTuningOverlay()
            tuningOverlay.visibility = View.VISIBLE
        } else {
            tuningOverlay.visibility = View.GONE
            resetIdleTimer()
        }
    }

    // ---- Navigation / Mode / OLED Management ------------------------------------------------------

    private fun rebuildWorkspaces() {
        val count = (desk()?.wsCount ?: Prefs.wsCount).coerceIn(1, 9)
        val active = desk()?.workspace ?: 1
        if (wsButtons.size != count) {
            wsRow.removeAllViews()
            wsButtons.clear()
            for (i in 1..count) {
                val pill = TextView(this).apply {
                    text = "$i"
                    gravity = Gravity.CENTER
                    textSize = 12f
                    typeface = monoBold
                    setOnClickListener {
                        haptic(HapticKind.TICK)
                        desk()?.switchWorkspace(i)
                        rebuildWorkspaces()
                        flashHud("Workspace $i")
                    }
                }
                wsButtons.add(pill)
                val sizePx = dp(if (isLandscape) 28 else 30)
                val gapPx = dp(if (isLandscape) 2 else 4)
                wsRow.addView(pill, LinearLayout.LayoutParams(sizePx, sizePx).apply { rightMargin = gapPx })
            }
        }
        wsButtons.forEachIndexed { idx, btn ->
            val on = (idx + 1) == active
            btn.setTextColor(if (on) C.onAccent.toArgb() else C.text.toArgb())
            btn.background = pillBg(
                if (on) C.accent.toArgb() else C.field.toArgb(),
                radiusDp = 0,
                strokeColor = if (on) C.accent.toArgb() else C.stroke.toArgb(),
            )
        }
    }

    private fun switchDeck(mode: DeckMode) {
        deckMode = mode
        if (isLandscape) {
            leftDeck?.visibility = if (mode == DeckMode.PAD) View.GONE else View.VISIBLE
            landscapeKeyboard?.visibility = if (mode == DeckMode.KB) View.VISIBLE else View.GONE
            (padContainer.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                val margin = if (mode == DeckMode.PAD) 0 else dp(8)
                if (lp.leftMargin != margin) {
                    lp.leftMargin = margin
                    padContainer.layoutParams = lp
                }
            }
        } else {
            padContainer.visibility = if (mode == DeckMode.PAD) View.VISIBLE else View.GONE
        }
        keysDeck?.visibility = if (mode == DeckMode.KEYS) View.VISIBLE else View.GONE
        mediaDeck?.visibility = if (mode == DeckMode.MEDIA) View.VISIBLE else View.GONE
        numpadDeck?.visibility = if (mode == DeckMode.NUMPAD) View.VISIBLE else View.GONE
        if (mode == DeckMode.MEDIA) syncVolumeSlider()
        for ((m, tab) in modeButtons) {
            val on = m == mode
            tab.setTextColor(if (on) C.onAccent.toArgb() else C.text.toArgb())
            tab.background = pillBg(
                if (on) C.accent.toArgb() else C.field.toArgb(),
                radiusDp = 0,
                strokeColor = if (on) C.accent.toArgb() else C.stroke.toArgb(),
            )
        }
    }

    private fun currentSystemLinearBrightness(): Float? {
        val raw = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        } catch (_: Exception) {
            -1
        }
        if (raw <= 0) return null
        val norm = (if (raw > 255) raw / 4095f else raw / 255f).coerceIn(0.01f, 1f)
        return Math.pow(norm.toDouble(), 1.5).toFloat().coerceIn(0.002f, 1f)
    }

    private fun setOledStage(stage: Int) {
        oledStage = stage.coerceIn(0, 2)
        if (oledStage != 2) lastLitStage = oledStage
        if (oledStage == 2 && deckMode != DeckMode.PAD) {
            if (isLandscape) preBlackoutDeck = deckMode
            switchDeck(DeckMode.PAD)
        } else if (oledStage != 2 && isLandscape) {
            preBlackoutDeck?.let {
                preBlackoutDeck = null
                switchDeck(it)
            }
        }
        val lp = window.attributes
        lp.screenBrightness = when (oledStage) {
            0 -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            1 -> TouchpadMath.dimBrightness(Prefs.touchpadDimBrightness, currentSystemLinearBrightness())
            else -> 0.001f
        }
        window.attributes = lp
        val black = oledStage == 2
        outerFrame.setBackgroundColor(if (black) Color.BLACK else C.bg.toArgb())
        rootLayout.setBackgroundColor(if (black) Color.BLACK else C.bg.toArgb())
        if (black) {
            padView.clearDither()
            rootLayout.setPadding(0, 0, 0, 0)
            topBar.visibility = View.GONE
            bottomBar?.visibility = View.GONE
        } else {
            if (isLandscape) rootLayout.setPadding(dp(6), dp(6), dp(6), dp(6))
            else rootLayout.setPadding(dp(10), dp(8), dp(10), dp(10))
            topBar.visibility = View.VISIBLE
            bottomBar?.visibility = View.VISIBLE
            for (v in hideOnBlackout) v.visibility = View.VISIBLE
        }
        statusView?.visibility = if (black) View.GONE else View.VISIBLE
        if (black) hudView?.alpha = 0f
        val dimmed = oledStage == 1
        if (!black) {
            dimBtn?.apply {
                setTextColor(if (dimmed) C.onAccent.toArgb() else C.text.toArgb())
                background = pillBg(
                    if (dimmed) C.accent.toArgb() else C.surface.toArgb(),
                    radiusDp = 0,
                    strokeColor = if (dimmed) C.accent.toArgb() else C.stroke.toArgb(),
                )
            }
        }
        syncSystemBars(black)
        padView.invalidate()
        resetIdleTimer()
        if (oledStage == 0) flashHud("Normal brightness")
        else if (oledStage == 1) flashHud("Dim (${Prefs.touchpadDimBrightness}%)")
    }

    override fun onResume() {
        super.onResume()
        C.apply(this)
        if (appliedTheme != null && appliedTheme != C.theme) {
            recreate()
            return
        }
        resumed = true
        applyKeepAwake()
        rebuildWorkspaces()
        syncTuningOverlay()
        syncVolumeSlider()
        resetIdleTimer()
        if (wantKeyboard) {
            wantKeyboard = false
            setKeyboard(true)
        }
        val d = desk()
        when {
            d == null -> statusView?.text = "Connect a monitor to use the phone as a touchpad."
            !ShellClient.connected -> statusView?.text = "The window helper is not running. Start it in HyperDesk settings."
            else -> {
                statusView?.text =
                    "Precision OLED Trackpad\n\nTap: click · Double-tap & drag (260ms re-catch)\n" +
                    "2 fingers: inertial scroll, tap right-click, pinch zoom\n" +
                    "3 fingers: workspaces / Overview / Apps (or drag)\n" +
                    "4 fingers: move window / Max / Full · Edge swipe: Back / Quick"
                ShellClient.request("pointer_start", d.id) { r ->
                    if (r == null) statusView?.text = "Could not create the virtual mouse."
                }
            }
        }
    }

    // ---- Precision OLED Trackpad View -------------------------------------------------------------

    private inner class PadView(ctx: Context) : View(ctx) {
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = C.stroke.toArgb()
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
        }
        private val activeOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = C.accent.toArgb()
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.code.toArgb() }
        private val blackFill = Paint().apply { color = Color.BLACK }
        private val ditherHiPaint = Paint().apply {
            color = C.accent.toArgb()
            alpha = 215
        }
        private val ditherLoPaint = Paint().apply {
            color = C.accent.toArgb()
            alpha = 120
        }
        private val bayer4 = floatArrayOf(
            0f / 16f, 8f / 16f, 2f / 16f, 10f / 16f,
            12f / 16f, 4f / 16f, 14f / 16f, 6f / 16f,
            3f / 16f, 11f / 16f, 1f / 16f, 9f / 16f,
            15f / 16f, 7f / 16f, 13f / 16f, 5f / 16f,
        )
        private val maxTrail = 24
        private val trailMs = 260L
        private val trailX = FloatArray(maxTrail)
        private val trailY = FloatArray(maxTrail)
        private val trailR = FloatArray(maxTrail)
        private val trailT = LongArray(maxTrail)
        private var trailHead = 0
        private val drawStampX = FloatArray(maxTrail)
        private val drawStampY = FloatArray(maxTrail)
        private val drawStampR = FloatArray(maxTrail)
        private val drawStampDecay = FloatArray(maxTrail)
        private val lastTrailX = FloatArray(5)
        private val lastTrailY = FloatArray(5)
        private val padRect = RectF()
        private val touchXs = FloatArray(5)
        private val touchYs = FloatArray(5)
        private var touchCount = 0
        private var prevTouchCount = 0
        private var padTouching = false
        private var ditherAnimating = false

        private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        private var lastX = 0f
        private var lastY = 0f
        private var downX = 0f
        private var downY = 0f
        private var downTime = 0L
        private var moved = false
        private var maxFingers = 0
        private var lastTapUp = 0L
        private var dragging = false
        private var threeFingerDragging = false
        private var palmIgnored = false
        private var edgeSide = 0 // -1 left, +1 right, 0 center

        private var remX = 0f
        private var remY = 0f
        private var scrollX = 0f
        private var scrollY = 0f
        private var gestureX = 0f
        private var gestureY = 0f

        // 2-finger pinch vs scroll arbitration & 4-finger spread/pinch
        private var startSpan2 = 0f
        private var lastPinchSpan = 0f
        private var panDist2 = 0f
        private var mode2F = 0 // 0 = undecided, 1 = scroll, 2 = pinch
        private var startSpan4 = 0f
        private var endSpan4 = 0f

        // Inertial scrolling
        private var velTracker: VelocityTracker? = null
        private var inertiaVx = 0f
        private var inertiaVy = 0f
        private var inertiaLastMs = 0L
        private var inertiaRunning = false

        private val endDragLock = Runnable {
            if (dragging || threeFingerDragging) {
                dragging = false
                threeFingerDragging = false
                ShellClient.pointer(Pointer.BUTTON, BTN_LEFT, 0)
            }
        }

        private val inertiaFrame = object : Runnable {
            override fun run() {
                if (!inertiaRunning) return
                val now = SystemClock.uptimeMillis()
                val dt = ((now - inertiaLastMs).coerceIn(1L, 50L)) / 1000f
                inertiaLastMs = now
                val mult = TouchpadMath.scrollMultiplier(Prefs.touchpadScrollSpeed, Prefs.touchpadNaturalScroll)
                scrollX += inertiaVx * dt * mult
                scrollY += inertiaVy * dt * mult
                emitScrollSteps()
                inertiaVx = TouchpadMath.inertiaStep(inertiaVx, dt)
                inertiaVy = TouchpadMath.inertiaStep(inertiaVy, dt)
                if (inertiaVx != 0f || inertiaVy != 0f) {
                    postOnAnimation(this)
                } else {
                    inertiaRunning = false
                }
            }
        }

        private fun pushTrail(x: Float, y: Float, radiusPx: Float, now: Long) {
            trailX[trailHead] = x
            trailY[trailHead] = y
            trailR[trailHead] = radiusPx
            trailT[trailHead] = now
            trailHead = (trailHead + 1) % maxTrail
        }

        private fun hasActiveDither(now: Long): Boolean {
            if (!Prefs.touchpadTouchGlow || oledStage == 2) return false
            if (touchCount > 0) return true
            for (i in 0 until maxTrail) {
                val t = trailT[i]
                if (t != 0L && (now - t) in 0L until trailMs) return true
            }
            return false
        }

        private val ditherFrame = object : Runnable {
            override fun run() {
                val now = SystemClock.uptimeMillis()
                if (!hasActiveDither(now)) {
                    ditherAnimating = false
                    invalidate()
                    return
                }
                invalidate()
                postOnAnimation(this)
            }
        }

        private fun ensureDitherLoop() {
            if (!ditherAnimating && Prefs.touchpadTouchGlow && oledStage != 2) {
                ditherAnimating = true
                postOnAnimation(ditherFrame)
            }
        }

        fun clearDither() {
            touchCount = 0
            prevTouchCount = 0
            trailT.fill(0L)
            if (ditherAnimating) {
                ditherAnimating = false
                removeCallbacks(ditherFrame)
            }
        }

        private fun stopInertia() {
            if (!inertiaRunning) return
            inertiaRunning = false
            removeCallbacks(inertiaFrame)
            inertiaVx = 0f
            inertiaVy = 0f
        }

        fun cancelTransientState() {
            stopInertia()
            removeCallbacks(endDragLock)
            if (dragging || threeFingerDragging) {
                dragging = false
                threeFingerDragging = false
                ShellClient.pointer(Pointer.BUTTON, BTN_LEFT, 0)
            }
            velTracker?.recycle()
            velTracker = null
            clearDither()
            padTouching = false
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            if (oledStage == 2) {
                c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), blackFill)
                return
            }
            padRect.set(0f, 0f, width.toFloat(), height.toFloat())
            c.drawRect(padRect, fill)
            padRect.inset(dp(1).toFloat(), dp(1).toFloat())
            val active = padTouching || dragging || threeFingerDragging
            c.drawRect(padRect, if (active) activeOutline else outline)
            if (!Prefs.touchpadTouchGlow) return

            val now = SystemClock.uptimeMillis()
            val activeRad = dp(68).toFloat()
            val activeRadSq = activeRad * activeRad
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE

            for (i in 0 until touchCount) {
                val tx = touchXs[i]
                val ty = touchYs[i]
                if (tx - activeRad < minX) minX = tx - activeRad
                if (ty - activeRad < minY) minY = ty - activeRad
                if (tx + activeRad > maxX) maxX = tx + activeRad
                if (ty + activeRad > maxY) maxY = ty + activeRad
            }

            var stampCount = 0
            for (i in 0 until maxTrail) {
                val t = trailT[i]
                if (t == 0L) continue
                val age = now - t
                if (age < 0L || age >= trailMs) {
                    trailT[i] = 0L
                    continue
                }
                val decay = 1f - age.toFloat() / trailMs.toFloat()
                val sx = trailX[i]
                val sy = trailY[i]
                val sr = trailR[i] * (0.75f + 0.35f * (1f - decay))
                drawStampX[stampCount] = sx
                drawStampY[stampCount] = sy
                drawStampR[stampCount] = sr
                drawStampDecay[stampCount] = decay
                stampCount++
                if (sx - sr < minX) minX = sx - sr
                if (sy - sr < minY) minY = sy - sr
                if (sx + sr > maxX) maxX = sx + sr
                if (sy + sr > maxY) maxY = sy + sr
            }

            if (touchCount == 0 && stampCount == 0) return

            val cell = dp(4).toFloat()
            val density = resources.displayMetrics.density
            val gap = (0.75f * density).coerceAtLeast(1f)
            val cols = (width / cell).toInt()
            val rows = (height / cell).toInt()
            if (cols < 3 || rows < 3) return

            val gx0 = (minX / cell).toInt().coerceIn(1, cols - 2)
            val gx1 = (maxX / cell).toInt().coerceIn(1, cols - 2)
            val gy0 = (minY / cell).toInt().coerceIn(1, rows - 2)
            val gy1 = (maxY / cell).toInt().coerceIn(1, rows - 2)
            if (gx0 > gx1 || gy0 > gy1) return

            val waveLen = dp(14).toFloat()
            val phase = (now % 10_000L) * 0.011f

            for (gy in gy0..gy1) {
                val py = gy * cell
                val cy = py + cell * 0.5f
                val pyBottom = py + cell - gap
                val bRow = (gy and 3) shl 2
                for (gx in gx0..gx1) {
                    val px = gx * cell
                    val cx = px + cell * 0.5f
                    var v = 0f

                    for (i in 0 until touchCount) {
                        val dx = cx - touchXs[i]
                        val dy = cy - touchYs[i]
                        val d2 = dx * dx + dy * dy
                        if (d2 < activeRadSq) {
                            val dist = sqrt(d2)
                            var lv = 1f - dist / activeRad
                            lv += 0.06f * sin(dist / waveLen - phase)
                            if (lv > v) v = lv
                        }
                    }

                    for (s in 0 until stampCount) {
                        val sr = drawStampR[s]
                        val dx = cx - drawStampX[s]
                        val dy = cy - drawStampY[s]
                        val d2 = dx * dx + dy * dy
                        if (d2 < sr * sr) {
                            val dist = sqrt(d2)
                            val lv = (1f - dist / sr) * drawStampDecay[s] * 0.85f
                            if (lv > v) v = lv
                        }
                    }

                    if (v <= 0.04f) continue
                    val t = bayer4[bRow or (gx and 3)]
                    if (v > t + 0.04f) {
                        c.drawRect(
                            px,
                            py,
                            px + cell - gap,
                            pyBottom,
                            if (v > t + 0.36f) ditherHiPaint else ditherLoPaint,
                        )
                    }
                }
            }
        }

        private fun centroid(e: MotionEvent, skip: Int = -1): Pair<Float, Float> {
            var x = 0f; var y = 0f; var n = 0
            for (i in 0 until e.pointerCount) {
                if (i == skip) continue
                x += e.getX(i); y += e.getY(i); n++
            }
            return if (n > 0) (x / n to y / n) else (lastX to lastY)
        }

        private fun span2(e: MotionEvent): Float =
            if (e.pointerCount >= 2) hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)) else 0f

        private fun spanAll(e: MotionEvent): Float {
            val (cx, cy) = centroid(e)
            var sum = 0f
            for (i in 0 until e.pointerCount) sum += hypot(e.getX(i) - cx, e.getY(i) - cy)
            return if (e.pointerCount > 0) sum / e.pointerCount else 0f
        }

        private fun emitScrollSteps() {
            val step = dp(14).toFloat()
            val v = (scrollY / step).toInt()
            val h = (scrollX / step).toInt()
            if (v != 0 || h != 0) {
                ShellClient.pointer(Pointer.SCROLL, v, -h)
                scrollY -= v * step
                scrollX -= h * step
            }
        }

        private fun movePointer(dx: Float, dy: Float) {
            val speedDp = hypot(dx, dy) / resources.displayMetrics.density
            val gain = TouchpadMath.pointerGain(speedDp, Prefs.touchpadSensitivity, Prefs.touchpadAccel)
            remX += dx * gain
            remY += dy * gain
            val ix = remX.toInt()
            val iy = remY.toInt()
            if (ix != 0 || iy != 0) {
                ShellClient.pointer(Pointer.MOVE, ix, iy)
                remX -= ix
                remY -= iy
            }
        }

        private fun runMultiGesture(fingers: Int) {
            val d = desk() ?: return
            val dist = hypot(gestureX, gestureY)
            if (fingers >= 4 && startSpan4 > 0f && endSpan4 > 0f) {
                val spanDiff = endSpan4 - startSpan4
                if (abs(spanDiff) > dp(28) && abs(spanDiff) > dist * 0.6f) {
                    if (spanDiff < 0f) {
                        d.toggleApps()
                        flashHud("Launchpad / Apps")
                    } else {
                        d.focusedTask()?.let { d.minimize(it) }
                        flashHud("Minimize")
                    }
                    haptic(HapticKind.SNAP)
                    return
                }
            }
            if (dist < dp(64)) return
            val horizontal = abs(gestureX) > abs(gestureY)
            val wsSwipe = (fingers == 3 && !Prefs.touchpadThreeFingerDrag)
            val moveWinSwipe = (fingers == 4)
            when {
                wsSwipe && horizontal -> {
                    val next = if (gestureX < 0) {
                        if (d.workspace <= 1) d.wsCount else d.workspace - 1
                    } else {
                        if (d.workspace >= d.wsCount) 1 else d.workspace + 1
                    }
                    d.switchWorkspace(next)
                    rebuildWorkspaces()
                    flashHud("Workspace $next")
                    haptic(HapticKind.SNAP)
                }
                wsSwipe && gestureY < 0 -> {
                    d.toggleOverview()
                    flashHud("Overview")
                    haptic(HapticKind.SNAP)
                }
                wsSwipe && gestureY > 0 -> {
                    d.toggleApps()
                    flashHud("Apps")
                    haptic(HapticKind.SNAP)
                }
                moveWinSwipe && horizontal -> {
                    val next = if (gestureX > 0) {
                        if (d.workspace >= d.wsCount) 1 else d.workspace + 1
                    } else {
                        if (d.workspace <= 1) d.wsCount else d.workspace - 1
                    }
                    d.moveToWorkspace(next, follow = true)
                    rebuildWorkspaces()
                    flashHud("Moved → WS $next")
                    haptic(HapticKind.SNAP)
                }
                moveWinSwipe && gestureY < 0 -> {
                    d.focusedTask()?.let { d.toggleMaximize(it) }
                    flashHud("Maximize")
                    haptic(HapticKind.SNAP)
                }
                moveWinSwipe && gestureY > 0 -> {
                    d.focusedTask()?.let { d.toggleFullscreen(it) }
                    flashHud("Fullscreen")
                    haptic(HapticKind.SNAP)
                }
            }
        }

        private fun isBlackoutWakeCorner(x: Float, y: Float): Boolean {
            val zone = dp(72).toFloat()
            return if (isLandscape) x >= width - zone && y <= zone
            else x >= width - zone && y >= height - zone
        }

        private fun syncHalos(e: MotionEvent, now: Long) {
            val action = e.actionMasked
            val down = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL
            val borderChanged = padTouching != down
            padTouching = down
            if (oledStage == 2) {
                clearDither()
                return
            }
            if (!Prefs.touchpadTouchGlow) {
                val hadGlow = touchCount > 0
                touchCount = 0
                prevTouchCount = 0
                if (borderChanged || hadGlow) invalidate()
                return
            }
            if (down) {
                var count = 0
                val skipIdx = if (action == MotionEvent.ACTION_POINTER_UP) e.actionIndex else -1
                val stepThreshold = dp(6).toFloat()
                for (i in 0 until e.pointerCount) {
                    if (i == skipIdx || count >= touchXs.size) continue
                    val tx = e.getX(i)
                    val ty = e.getY(i)
                    touchXs[count] = tx
                    touchYs[count] = ty
                    if (action == MotionEvent.ACTION_DOWN || (action == MotionEvent.ACTION_POINTER_DOWN && i == e.actionIndex)) {
                        pushTrail(tx, ty, dp(76).toFloat(), now)
                        lastTrailX[count] = tx
                        lastTrailY[count] = ty
                    } else if (count >= prevTouchCount || hypot(tx - lastTrailX[count], ty - lastTrailY[count]) >= stepThreshold) {
                        pushTrail(tx, ty, dp(54).toFloat(), now)
                        lastTrailX[count] = tx
                        lastTrailY[count] = ty
                    }
                    count++
                }
                touchCount = count
                prevTouchCount = count
                ensureDitherLoop()
                invalidate()
            } else {
                touchCount = 0
                prevTouchCount = 0
                if (hasActiveDither(now)) ensureDitherLoop()
                if (borderChanged) invalidate()
            }
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val now = SystemClock.uptimeMillis()
            resetIdleTimer()
            syncHalos(e, now)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopInertia()
                    palmIgnored = !(oledStage == 2 && isBlackoutWakeCorner(e.x, e.y)) &&
                        TouchpadMath.isEdgePalm(e.x, width.toFloat(), 0f, e.touchMajor, dp(46).toFloat())
                    val edgeMargin = dp(18).toFloat()
                    edgeSide = if (Prefs.touchpadEdgeSwipes) {
                        when {
                            e.x <= edgeMargin -> -1
                            e.x >= width - edgeMargin -> 1
                            else -> 0
                        }
                    } else 0
                    downX = e.x; downY = e.y
                    lastX = e.x; lastY = e.y
                    downTime = now
                    moved = false
                    maxFingers = 1
                    remX = 0f; remY = 0f
                    scrollX = 0f; scrollY = 0f
                    gestureX = 0f; gestureY = 0f
                    mode2F = 0
                    startSpan4 = 0f; endSpan4 = 0f
                    velTracker?.recycle()
                    velTracker = VelocityTracker.obtain().apply { addMovement(e) }

                    // Re-catch a drag within 280ms, or start a double-tap drag.
                    if (dragging || threeFingerDragging) {
                        removeCallbacks(endDragLock)
                    } else if (now - lastTapUp < 280) {
                        dragging = true
                        ShellClient.pointer(Pointer.BUTTON, BTN_LEFT, 1)
                        haptic(HapticKind.CLICK)
                    }
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    palmIgnored = false
                    edgeSide = 0
                    maxFingers = maxOf(maxFingers, e.pointerCount)
                    val (cx, cy) = centroid(e)
                    lastX = cx; lastY = cy
                    scrollX = 0f; scrollY = 0f
                    gestureX = 0f; gestureY = 0f
                    if (e.pointerCount == 2) {
                        startSpan2 = span2(e)
                        lastPinchSpan = startSpan2
                        panDist2 = 0f
                        mode2F = 0
                    } else if (e.pointerCount == 4) {
                        startSpan4 = spanAll(e)
                        endSpan4 = startSpan4
                    }
                    velTracker?.clear()
                    velTracker?.addMovement(e)
                }

                MotionEvent.ACTION_POINTER_UP -> {
                    val (cx, cy) = centroid(e, skip = e.actionIndex)
                    lastX = cx; lastY = cy
                    scrollX = 0f; scrollY = 0f
                    if (mode2F == 1 && Prefs.touchpadInertia && e.pointerCount == 2) {
                        velTracker?.computeCurrentVelocity(1000, dp(4500).toFloat())
                        inertiaVx = velTracker?.xVelocity ?: 0f
                        inertiaVy = velTracker?.yVelocity ?: 0f
                        if (hypot(inertiaVx, inertiaVy) > dp(180)) {
                            inertiaLastMs = SystemClock.uptimeMillis()
                            inertiaRunning = true
                            postOnAnimation(inertiaFrame)
                        }
                    }
                }

                MotionEvent.ACTION_MOVE -> {
                    if (palmIgnored) return true
                    velTracker?.addMovement(e)
                    val (x, y) = centroid(e)
                    val dx = x - lastX
                    val dy = y - lastY
                    if (!moved && hypot(x - downX, y - downY) < slop && hypot(dx, dy) < slop) return true
                    moved = true
                    lastX = x; lastY = y

                    if (threeFingerDragging) {
                        movePointer(dx, dy)
                        return true
                    }

                    if (e.pointerCount >= 4) {
                        gestureX += dx; gestureY += dy
                        endSpan4 = spanAll(e)
                        return true
                    }

                    if (e.pointerCount == 3) {
                        if (Prefs.touchpadThreeFingerDrag) {
                            threeFingerDragging = true
                            removeCallbacks(endDragLock)
                            ShellClient.pointer(Pointer.BUTTON, BTN_LEFT, 1)
                            haptic(HapticKind.CLICK)
                            flashHud("3-finger drag")
                            movePointer(dx, dy)
                        } else {
                            gestureX += dx; gestureY += dy
                        }
                        return true
                    }

                    if (e.pointerCount == 2) {
                        val sp = span2(e)
                        panDist2 += hypot(dx, dy)
                        if (mode2F == 0) {
                            val spanDelta = abs(sp - startSpan2)
                            when {
                                Prefs.touchpadPinchZoom && spanDelta > dp(24) && spanDelta > panDist2 * 1.35f -> {
                                    mode2F = 2
                                    lastPinchSpan = sp
                                }
                                panDist2 > dp(10) -> mode2F = 1
                            }
                        }
                        if (mode2F == 2) {
                            val stepPx = dp(28).toFloat()
                            val diff = sp - lastPinchSpan
                            if (abs(diff) >= stepPx) {
                                val zoomIn = diff > 0
                                desk()?.sendKey(
                                    if (zoomIn) KeyEvent.KEYCODE_EQUALS else KeyEvent.KEYCODE_MINUS,
                                    KeyEvent.META_CTRL_ON,
                                )
                                lastPinchSpan = sp
                                haptic(HapticKind.TICK)
                                flashHud(if (zoomIn) "Zoom +" else "Zoom −")
                            }
                        } else {
                            val mult = TouchpadMath.scrollMultiplier(Prefs.touchpadScrollSpeed, Prefs.touchpadNaturalScroll)
                            scrollX += dx * mult
                            scrollY += dy * mult
                            emitScrollSteps()
                        }
                        return true
                    }

                    // Single finger move
                    if (edgeSide != 0 && abs(x - downX) > dp(24)) {
                        // Inward edge swipe preview: don't jitter cursor while swiping from bezel.
                        val inward = (edgeSide < 0 && x - downX > dp(24)) || (edgeSide > 0 && downX - x > dp(24))
                        if (inward && abs(x - downX) > abs(y - downY) * 1.8f) return true
                        edgeSide = 0
                    }
                    movePointer(dx, dy)
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (palmIgnored) {
                        palmIgnored = false
                        return true
                    }
                    val totalDx = e.x - downX
                    val totalDy = e.y - downY

                    // Check edge swipes first
                    if (edgeSide != 0 && maxFingers == 1 && abs(totalDx) > dp(64) && abs(totalDx) > abs(totalDy) * 2f) {
                        if (edgeSide < 0 && totalDx > 0) {
                            desk()?.sendKey(KeyEvent.KEYCODE_BACK)
                            flashHud("Back")
                            haptic(HapticKind.SNAP)
                        } else if (edgeSide > 0 && totalDx < 0) {
                            desk()?.toggleQuick()
                            flashHud("Quick settings")
                            haptic(HapticKind.SNAP)
                        }
                        velTracker?.recycle(); velTracker = null
                        touchCount = 0; padTouching = false
                        if (oledStage != 2) invalidate()
                        return true
                    }

                    if (oledStage == 2 && !moved && maxFingers == 1 && now - downTime < 350 &&
                        isBlackoutWakeCorner(downX, downY) && isBlackoutWakeCorner(e.x, e.y)
                    ) {
                        velTracker?.recycle()
                        velTracker = null
                        touchCount = 0
                        padTouching = false
                        haptic(HapticKind.SNAP)
                        setOledStage(0)
                        return true
                    }

                    if (threeFingerDragging) {
                        // Brief grace period so you can re-place 3 fingers for long drags across big screens.
                        if (!moved && now - downTime < 220) endDragLock.run() else postDelayed(endDragLock, 280)
                    } else if (dragging) {
                        if (!moved && now - downTime < 220) {
                            // Crisp double-click release.
                            endDragLock.run()
                            lastTapUp = 0
                        } else {
                            // Drag-lock grace period so lifting to reposition keeps the drag alive.
                            postDelayed(endDragLock, 260)
                            lastTapUp = now
                        }
                    } else if (maxFingers >= 3 && moved) {
                        runMultiGesture(maxFingers)
                    } else if (!moved && now - downTime < 260 && e.actionMasked == MotionEvent.ACTION_UP) {
                        when (maxFingers) {
                            4 -> {
                                desk()?.toggleMenu()
                                flashHud("Menu")
                                haptic(HapticKind.CLICK)
                            }
                            3 -> {
                                ShellClient.pointer(Pointer.BUTTON, BTN_MIDDLE, 1)
                                ShellClient.pointer(Pointer.BUTTON, BTN_MIDDLE, 0)
                                flashHud("Middle click")
                                haptic(HapticKind.CLICK)
                            }
                            2 -> {
                                ShellClient.pointer(Pointer.BUTTON, BTN_RIGHT, 1)
                                ShellClient.pointer(Pointer.BUTTON, BTN_RIGHT, 0)
                                haptic(HapticKind.CLICK)
                            }
                            else -> if (Prefs.touchpadTapClick) {
                                ShellClient.pointer(Pointer.BUTTON, BTN_LEFT, 1)
                                ShellClient.pointer(Pointer.BUTTON, BTN_LEFT, 0)
                                haptic(HapticKind.CLICK)
                                lastTapUp = now
                            }
                        }
                    } else if (mode2F == 1 && Prefs.touchpadInertia && !inertiaRunning && maxFingers == 2) {
                        velTracker?.computeCurrentVelocity(1000, dp(4500).toFloat())
                        inertiaVx = velTracker?.xVelocity ?: 0f
                        inertiaVy = velTracker?.yVelocity ?: 0f
                        if (hypot(inertiaVx, inertiaVy) > dp(180)) {
                            inertiaLastMs = SystemClock.uptimeMillis()
                            inertiaRunning = true
                            postOnAnimation(inertiaFrame)
                        }
                    }

                    velTracker?.recycle()
                    velTracker = null
                    touchCount = 0
                    padTouching = false
                    if (oledStage != 2) invalidate()
                }
            }
            return true
        }
    }
}
