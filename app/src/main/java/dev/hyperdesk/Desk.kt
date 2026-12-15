package dev.hyperdesk

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import dev.hyperdesk.shell.DisplayEntry
import dev.hyperdesk.shell.ShellClient
import dev.hyperdesk.shell.Task
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.view.Gravity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import kotlin.math.roundToInt

/** Everything that lives on one external display: taskbar, start menu, window bookkeeping. */
/** [captureId] is the display screenshots are taken of: the monitor itself, which with a bridge is not [display]. */
class Desk(val svc: DeskService, val display: Display, val captureId: Int = display.displayId) {
    val ctx: Context = svc.createDisplayContext(display)
        .createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
        .also { it.setTheme(android.R.style.Theme_DeviceDefault) }
    val wm: WindowManager = ctx.getSystemService(WindowManager::class.java)
    val id get() = display.displayId

    private val density get() = ctx.resources.displayMetrics.density
    fun dp(v: Int) = (v * density + 0.5f).toInt()
    val barH get() = dp(26)

    var barEdge by mutableStateOf(Prefs.barEdge)
        private set
    val barTop get() = barEdge == BarEdge.TOP

    /** Widget order per section; [BarLayout] repairs whatever an old save holds. */
    var barOrder by mutableStateOf(BarLayout.parse(Prefs.barOrder))
        private set

    val screen: Rect get() = wm.maximumWindowMetrics.bounds
    /** Everything outside the bar (full screen when the bar is hidden). */
    val deskArea: Rect get() = screen.let {
        if (barHidden) Rect(0, 0, it.width(), it.height())
        else if (barTop) Rect(0, barH, it.width(), it.height())
        else Rect(0, 0, it.width(), it.height() - barH)
    }
    /** Where an app's own rectangle may go: the desk minus room for the title bar drawn above it. */
    val workArea: Rect get() = deskArea.also { it.top += decor.barH }

    /** Gravity for something that hangs off the bar: below a top bar, above a bottom one. */
    fun barGravity(horizontal: Int) = (if (barTop) Gravity.TOP else Gravity.BOTTOM) or horizontal

    /** Y offset just inside the monitor from a top bar, and none when the bar is at the bottom. */
    fun topInset(extra: Int) = if (barTop) barH + extra else extra

    /** Windows on this display, in the order they were first seen. */
    var tasks: List<Task> = emptyList()
        private set
    var helper by mutableStateOf(false)
        private set
    var entries by mutableStateOf(listOf<BarEntry>())
        private set
    var menuOpen by mutableStateOf(false)
        private set
    var appsOpen by mutableStateOf(false)
        private set
    var panelOff by mutableStateOf(false)
        private set

    // Exclusive full screen: one window covers the whole monitor, with no title bar and no taskbar.
    var fullscreenId = -1
        private set
    /** Maximized (full-width) window in tiling mode: keeps the top bar, covers deskArea. */
    private var maximizedId = -1
    private var fullscreenSince = 0L
    private val fsEdge = OverlayWindow(this, focusable = false) { FullscreenEdge(this) }
    private val fsPill = OverlayWindow(this, focusable = false) { FullscreenPill(this) }
    private val hideFsPill = Runnable { fsPill.hide() }

    /** See HelperProvider: lets a developer exercise keyboard- and mouse-only features over adb. */
    fun debug(command: String) {
        val a = command.split(' ')
        fun task() = tasks.firstOrNull { it.pkg == a.getOrNull(1) } ?: focusedTask()
        when (a[0]) {
            "fullscreen" -> task()?.let(::toggleFullscreen)
            "exitfs" -> exitFullscreen()
            "menu" -> toggleMenu()
            "launcher" -> toggleApps()
            "quick" -> toggleQuick()
            "overview" -> toggleOverview()
            "help" -> toggleHelp()
            "themepicker" -> toggleThemePicker()
            "togglebar" -> toggleBar()
            "fsdesk" -> toggleFullscreenDesk()
            "switch" -> switchNext(false)
            "commit" -> switchCommit()
            "winmenu" -> task()?.let { showWindowMenu(it.bounds.left + dp(40), it.bounds.top, it) }
            "maximize" -> task()?.let(::toggleMaximize)
            "minimize" -> task()?.let(::minimize)
            "apps" -> android.util.Log.i("HyperDesk", "apps=${Apps.all.size} has(${a.getOrNull(1)})=${Apps.all.any { it.pkg == a.getOrNull(1) }}")
            "scale" -> { Prefs.scale = a.getOrNull(1)?.toIntOrNull() ?: 100; applyScale() }
            "ws" -> switchWorkspace(a.getOrNull(1)?.toIntOrNull() ?: 1)
            "wsmove" -> moveToWorkspace(a.getOrNull(1)?.toIntOrNull() ?: 1, follow = a.getOrNull(2) != "0")
            "cyclelayout" -> cycleLayout(a.getOrNull(1) == "back")
            "float" -> toggleFloating()
            "sticky" -> toggleSticky()
            "scratchpad" -> toggleScratchpad()
            "scratchsend" -> sendToScratchpad()
            "group" -> focusedTask()?.let { toggleGroup(it) }
            "ungroup" -> focusedTask()?.let { ungroup(it) }
            "tab" -> cycleGroupTab(if (a.getOrNull(1) == "back") -1 else 1)
            "tabn" -> a.getOrNull(1)?.toIntOrNull()?.let(::jumpGroupTab)
            "tiling" -> setTiling(a.getOrNull(1) != "0")
            "open" -> a.getOrNull(1)?.let(::launch)
            "ratio" -> adjustRatio(a.getOrNull(1)?.toIntOrNull() ?: 100)
            "theme" -> { C.applyTo(a.getOrNull(1) ?: Themes.DEFAULT, svc); decor.reloadWallpaper() }
            "dock" -> a.getOrNull(1)?.toIntOrNull()?.let(::applyDockMode) ?: cycleDock()
            "bar" -> when (val v = a.getOrNull(1)) {
                null -> showOsd("Bar: ${barEdgeLabel()}", icon = Icon.Dock)
                "reset" -> resetBarOrder()
                else -> BarEdge.entries.firstOrNull { it.name.equals(v, true) }?.let(::applyBarEdge)
            }
            "nightlight" -> if (a.getOrNull(1) == null) toggleNightLight() else { Prefs.nightLight = a[1] == "1"; applyNightLight() }
            "quake" -> toggleQuake()
            "clipboard" -> toggleClipboard()
            "clip" -> captureClipboard()
            "record" -> toggleRecording()
            "focus" -> focusDir(a.getOrNull(1)?.toIntOrNull() ?: 0, a.getOrNull(2)?.toIntOrNull() ?: 0)
            "swap" -> swapDir(a.getOrNull(1)?.toIntOrNull() ?: 0, a.getOrNull(2)?.toIntOrNull() ?: 0)
            "displays" -> refreshDisplays { list ->
                val text = list?.joinToString("; ") { d ->
                    buildString {
                        append("${d.id} '${d.name}' ${d.width}x${d.height}@${d.density} ${d.stateName} own=${d.ownContent}")
                        if (d.id == id) append(" desk")
                        if (bridged && d.id == captureId) append(" mirrored")
                    }
                }
                android.util.Log.i("HyperDesk", "displays: ${text ?: "helper offline"} bridged=$bridged")
            }
            "display" -> moveToDisplay(a.getOrNull(1)?.toIntOrNull())
            "state" -> android.util.Log.i(
                "HyperDesk",
                "ws=$workspace/$wsCount tiling=$tilingEnabled order=${wsOrder.mapValues { it.value }} " +
                    "wsOf=$wsOf min=${minimized.keys} wsParked=$wsParked float=$floating scratch=$scratchpadId " +
                    "focus=${focusedTask()?.id} groups=${groupMembers.mapValues { it.value }} gactive=$groupActive ghidden=$groupHidden " +
                    "letterbox=$letterbox refused=${refused.keys} tasks=${tasks.map { it.id to it.pkg }} top=$topId",
            )
        }
    }

    /**
     * The system's own navigation buttons sit on top of apps at the bottom of the monitor (our taskbar normally
     * covers them). The only way to remove them is the phone-wide switch to gesture navigation with the gesture
     * line hidden, so full screen flips that on and puts the previous values back afterwards.
     */
    private fun hideSystemNav(hide: Boolean) {
        if (hide) {
            if (Prefs.navSaved.isNotEmpty()) return
            ShellClient.request("sh", "settings get global force_fsg_nav_bar; settings get global hide_gesture_line") { r ->
                val v = r?.lines()?.map { it.trim().let { x -> if (x == "1") "1" else "0" } } ?: return@request
                if (fullscreenId == -1) return@request
                Prefs.navSaved = v.getOrElse(0) { "0" } + "," + v.getOrElse(1) { "0" }
                ShellClient.request("sh", "settings put global force_fsg_nav_bar 1; settings put global hide_gesture_line 1")
            }
        } else {
            val saved = Prefs.navSaved.split(',')
            if (saved.size != 2) return
            Prefs.navSaved = ""
            ShellClient.request("sh", "settings put global force_fsg_nav_bar ${saved[0]}; settings put global hide_gesture_line ${saved[1]}")
        }
    }

    fun isFullscreen(taskId: Int) = taskId == fullscreenId

    fun toggleFullscreen(t: Task) = if (fullscreenId == t.id) exitFullscreen() else enterFullscreen(t)

    private fun showTaskbar() = taskbar.show(
        WindowManager.LayoutParams.MATCH_PARENT, barH,
        if (barTop) Gravity.TOP else Gravity.BOTTOM, 0, 0, keepScreenOn = true,
    )

    private fun enterFullscreen(t: Task) {
        exitFullscreen()
        if (!helper) return
        rememberNormal(t, t.bounds)
        fullscreenId = t.id
        fullscreenSince = android.os.SystemClock.uptimeMillis()
        dismissPopup(); hideMenu(); hideQuick(); hideTip()
        taskbar.hide()
        minimized.remove(t.id)
        val s = screen
        ShellClient.request("resize", t.id, 0, 0, s.width(), s.height())
        ShellClient.request("focus", t.id)
        // A hair-thin strip along the top edge: pushing the pointer against it offers the way out.
        fsEdge.show(WindowManager.LayoutParams.MATCH_PARENT, dp(2), Gravity.TOP, 0, 0)
        updateDock()
        hideSystemNav(true)
        toast("Full screen · Meta+F, F11 or the top edge to leave")
        svc.scheduleRefresh(60)
    }

    fun exitFullscreen() {
        val id = fullscreenId
        if (id == -1) return
        fullscreenId = -1
        hideSystemNav(false)
        fsEdge.hide()
        ui.removeCallbacks(hideFsPill)
        fsPill.hide()
        if (!barHidden) showTaskbar()
        updateDock()
        tasks.firstOrNull { it.id == id }?.let { t ->
            if (tilingEnabled && t.id !in floating) {
                restore.remove(id)
                layoutNow()
            } else {
                applyBounds(t, restore.remove(id) ?: fit(Prefs.bounds(t.pkg) ?: defaultBounds()))
            }
        }
        svc.scheduleRefresh(60)
    }

    fun offerFullscreenExit() {
        if (fullscreenId == -1) return
        fsPill.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, dp(10))
        ui.removeCallbacks(hideFsPill)
        ui.postDelayed(hideFsPill, 2800)
    }
    private companion object {
        const val MODE_WINDOW = 6
        const val OSD_MS = 1200L
        const val OSD_ACTION_MS = 6000L
        const val QUAKE_MAX_LINES = 500
        const val QUAKE_MAX_LINE = 2000
        const val QUAKE_HISTORY = 50
        const val MAX_CLIP = 20
    }
    private val order = ArrayList<Int>()

    // ---- workspaces and tiling ----
    //
    // Every window belongs to one workspace. Only the active workspace's windows are on screen;
    // the others are parked below the display (the same mechanism minimize uses) and laid out
    // again when their workspace comes back. Tiling is the layout engine in LayoutEngine.kt.

    var tilingEnabled by mutableStateOf(Prefs.tiling)
        private set
    var workspace by mutableStateOf(Prefs.activeWorkspace.coerceIn(1, Prefs.wsCount))
        private set
    val wsCount get() = Prefs.wsCount

    /** task id → workspace. */
    private val wsOf = HashMap<Int, Int>()
    /** workspace → task ids in tile order (masters first). */
    private val wsOrder = HashMap<Int, MutableList<Int>>()
    /** workspace → the window to focus when coming back. */
    private val wsFocus = HashMap<Int, Int>()
    /** Windows the user took out of the layout (Super+T). */
    private val floating = HashSet<Int>()
    /** Popped-out windows (Super+O): floating and visible on every workspace. */
    private val sticky = HashSet<Int>()
    /**
     * The scratchpad's one window (Super+S shows/hides it, Super+Alt+S sends the focused window here).
     * Kept apart from [sticky] on purpose: Super+O is the user's own pin toggle, and the scratchpad must
     * neither be unpinned by it nor leave a window pinned forever when another window takes its place.
     * It reuses [floating] for the layout and [minimized] for show/hide, so the overview and the dock
     * see it like any other window.
     */
    private var scratchpadId = -1
    private val savedFloat = HashMap<Int, Rect>()
    /** Windows hidden because they belong to another workspace, with the rectangle to restore. */
    private val wsParked = HashSet<Int>()
    private val savedWs = HashMap<Int, Rect>()
    /** Master split per workspace, persisted so a layout survives a restart. */
    private val wsRatio = HashMap<Int, Float>()
    /** Windows the user explicitly tiled even though the app says it cannot resize. */
    private val forceTiled = HashSet<Int>()
    /** Apps already shown a resize hint, so it stays one per app per session. */
    private val warnedFit = HashSet<String>()
    /** Tiled windows the app letterboxes inside their tile: id → the content rectangle it wants. */
    private val letterbox = HashMap<Int, Rect>()
    /** Consecutive refreshes a tiled window reported bounds other than its tile. */
    private val offTile = HashMap<Int, Int>()
    /** Windows the platform will not shrink to their tile (id → that tile): left alone, never asked again. */
    private val refused = HashMap<Int, Rect>()
    /** When a window was last restored from another workspace, to ignore its stale off-screen bounds. */
    private val unparkedAt = HashMap<Int, Long>()
    private var layoutPending = false
    private var knownWs: Set<Int> = emptySet()

    // ---- window groups (tabs) ----
    //
    // A group is a set of windows on one workspace that share one tile: the active member is on
    // screen and focused, the others are parked off screen exactly like a window on another
    // workspace. Groups are session-only: their members are task ids, which do not survive a restart.

    private val groupOf = HashMap<Int, Int>()
    private val groupMembers = HashMap<Int, MutableList<Int>>()
    private val groupActive = HashMap<Int, Int>()
    private val groupHidden = HashSet<Int>()
    private var nextGroup = 1

    fun isGrouped(id: Int) = id in groupOf

    fun workspaceOf(t: Task): Int = wsOf[t.id] ?: 1

    fun workspaceHasWindows(ws: Int): Boolean =
        (wsOrder[ws] ?: emptyList()).any { id -> tasks.any { it.id == id } }

    fun switchWorkspace(n: Int) {
        val target = n.coerceIn(1, wsCount)
        if (target == workspace) return
        if (fullscreenId != -1) exitFullscreen()
        focusedTask()?.let { wsFocus[workspace] = it.id }
        hideMenu(); hideQuick(); dismissPopup(); hideTip()
        for (t in tasks) if (workspaceOf(t) == workspace) parkWs(t)
        workspace = target
        Prefs.activeWorkspace = target
        // A group restores as one tile: only its active tab comes back, the rest stay parked.
        for (t in tasks) if (workspaceOf(t) == target && t.id !in groupHidden) unparkWs(t)
        layoutNow()
        val wanted = wsFocus[target]?.let { id -> tasks.firstOrNull { it.id == id } }
            ?: tasks.firstOrNull { workspaceOf(it) == target && it.id !in minimized && it.id !in groupHidden }
        if (wanted != null) ShellClient.request("focus", wanted.id)
        updateDock()
        updateDesktop()
        showOsd("Workspace", badge = "$target")
        svc.scheduleRefresh(80)
        if (overviewOpen) refreshOverview()
    }

    /** Keep windows on their workspace: hide the others, show this workspace's (unless the user minimized them). */
    private fun settleWorkspaces() {
        for (t in tasks) {
            val here = workspaceOf(t) == workspace
            if (!here && t.id !in wsParked && t.id !in minimized) parkWs(t)
            else if (here && t.id in wsParked && t.id !in groupHidden) unparkWs(t)
        }
    }

    fun moveToWorkspace(n: Int, follow: Boolean, task: Task? = null) {
        val t = task ?: focusedTask() ?: return
        val target = n.coerceIn(1, wsCount)
        val from = workspaceOf(t)
        if (target == from) return
        if (t.id == fullscreenId) exitFullscreen()
        if (t.id == maximizedId) maximizedId = -1
        forgetGroupMember(t.id)
        wsOrder[from]?.remove(t.id)
        wsOf[t.id] = target
        wsOrder.getOrPut(target) { ArrayList() }.add(t.id)
        Prefs.setWorkspace(t.pkg, target)
        if (follow) {
            switchWorkspace(target)
        } else {
            parkWs(t)
            layoutNow()
            val nextFocus = tasks.firstOrNull {
                it.id != t.id && workspaceOf(it) == from && it.id !in minimized && it.id !in wsParked && it.id !in groupHidden
            }
            if (nextFocus != null) ShellClient.request("focus", nextFocus.id)
            updateDock()
            updateDesktop()
            showOsd("Moved to workspace $target", badge = "$target")
            svc.scheduleRefresh(60)
        }
    }

    fun cycleLayout(back: Boolean = false) {
        val next = LayoutKind.next(LayoutKind.of(Prefs.wsLayout(workspace)), back)
        Prefs.setWsLayout(workspace, next.ordinal)
        layoutNow()
        showOsd("Layout: ${next.label}", icon = Icon.Layout)
    }

    /** Super+-/= in a tiled workspace moves the master split instead of resizing one window. */
    fun adjustRatio(delta: Int) {
        val cur = wsRatio[workspace] ?: Prefs.wsRatio(workspace)
        val next = (cur + delta / 1000f).coerceIn(0.25f, 0.75f)
        wsRatio[workspace] = next
        Prefs.setWsRatio(workspace, next)
        layoutNow()
    }

    /** Omarchy's Super+O: pop a window out, floating and following every workspace. */
    fun toggleSticky(t: Task? = null) {
        val w = t ?: focusedTask() ?: return
        if (w.id in groupOf) forgetGroupMember(w.id)
        if (w.id in sticky) {
            sticky.remove(w.id)
            toast("Unpinned")
        } else {
            sticky.add(w.id)
            if (w.id in wsParked) unparkWs(w)
            if (w.id !in floating) {
                floating.add(w.id)
                forceTiled.remove(w.id)
                place(w, fit(Rect(w.bounds)))
            }
            toast("Pinned to every workspace")
        }
    }

    fun toggleFloating(t: Task? = null) {
        val w = t ?: focusedTask() ?: return
        if (w.id == scratchpadId) { toast("The scratchpad window stays floating"); return }
        if (w.id in groupOf) forgetGroupMember(w.id)
        if (w.id in floating) {
            floating.remove(w.id)
            forceTiled.add(w.id)
            savedFloat[w.id] = Rect(w.bounds)
            layoutNow()
        } else {
            floating.add(w.id)
            forceTiled.remove(w.id)
            place(w, fit(Prefs.bounds(w.pkg) ?: defaultBounds()))
        }
        toast(if (w.id in floating) "Floating window" else "Tiled window")
    }

    // ---- scratchpad ----
    //
    // Omarchy's special workspace: one floating window that follows every workspace, hidden and shown
    // as a whole through the same minimize/restore path as any other window.

    /** 60% of the desk, centred: where a window lands when it is sent to the scratchpad. */
    private fun scratchpadRect(): Rect {
        val wa = workArea
        val w = (wa.width() * 0.6f).toInt()
        val h = (wa.height() * 0.6f).toInt()
        val l = wa.left + (wa.width() - w) / 2
        val t = wa.top + (wa.height() - h) / 2
        return Rect(l, t, l + w, t + h)
    }

    fun toggleScratchpad() {
        val t = tasks.firstOrNull { it.id == scratchpadId }
        if (t == null) {
            // No placeholder window: an empty scratchpad is just a toast telling how to fill it.
            scratchpadId = -1
            toast("Scratchpad is empty. Send a window here with Super+Alt+S")
            return
        }
        if (t.id in minimized) showScratchpad(t, minimized[t.id] ?: Rect(t.bounds)) else minimize(t)
    }

    fun sendToScratchpad(t: Task? = null) {
        val w = t ?: focusedTask() ?: return
        if (fullscreenId == w.id) exitFullscreen()
        scratchpadId = w.id
        floating.add(w.id)
        forceTiled.remove(w.id)
        showScratchpad(w, scratchpadRect())
        requestLayout()
        toast("Sent to the scratchpad")
    }

    /** Put [t] on screen at [r] with a raw resize (like park/unpark), so the app keeps its remembered size. */
    private fun showScratchpad(t: Task, r: Rect) {
        minimized.remove(t.id)
        wsParked.remove(t.id)
        savedWs.remove(t.id)
        // The resize is asynchronous: do not let refresh() take the old off-screen bounds for a minimize.
        unparkedAt[t.id] = android.os.SystemClock.uptimeMillis()
        ShellClient.request("resize", t.id, *rectArgs(fit(r)))
        ShellClient.request("focus", t.id)
        svc.scheduleRefresh(60)
    }

    fun focusDir(dx: Int, dy: Int) {
        val cur = focusedTask() ?: return
        val next = neighbour(cur, dx, dy) ?: return
        ShellClient.request("focus", next.id)
        svc.scheduleRefresh(60)
    }

    fun swapDir(dx: Int, dy: Int) {
        val cur = focusedTask() ?: return
        val other = neighbour(cur, dx, dy) ?: return
        val ids = wsOrder[workspace] ?: return
        // Groups occupy the slot of their first window in the order: swap those, not one tab.
        val i = ids.indexOf(groupAnchor(cur.id))
        val j = ids.indexOf(groupAnchor(other.id))
        if (i < 0 || j < 0) return
        val tmp = ids[i]
        ids[i] = ids[j]
        ids[j] = tmp
        layoutNow()
    }

    private fun groupAnchor(id: Int): Int {
        val g = groupOf[id] ?: return id
        val ids = wsOrder[workspace] ?: return id
        return groupMembers[g].orEmpty().firstOrNull { it in ids } ?: id
    }

    /** The closest window in a direction, measured from window centres. */
    private fun neighbour(from: Task, dx: Int, dy: Int): Task? {
        val cx = from.bounds.centerX().toLong()
        val cy = from.bounds.centerY().toLong()
        return tasks.asSequence()
            .filter { it.id != from.id && it.visible && it.id !in minimized && it.id !in groupHidden && workspaceOf(it) == workspace }
            .map { t ->
                val x = t.bounds.centerX().toLong() - cx
                val y = t.bounds.centerY().toLong() - cy
                Triple(t, if (dx != 0) x * dx else y * dy, if (dx != 0) kotlin.math.abs(y) else kotlin.math.abs(x))
            }
            .filter { it.second > 0 }
            .minWithOrNull(compareBy({ it.second + it.third / 2 }, { it.third }))
            ?.first
    }

    fun setTiling(on: Boolean) {
        tilingEnabled = on
        Prefs.tiling = on
        if (on) { floating.clear(); requestLayout() }
    }

    /** Adopt new windows into workspaces and forget the dead ones. Called from [refresh]. */
    private fun syncWorkspaces() {
        val ids = tasks.map { it.id }.toSet()
        wsOrder.values.forEach { it.retainAll(ids) }
        wsOf.keys.retainAll(ids)
        floating.retainAll(ids)
        savedFloat.keys.retainAll(ids)
        sticky.retainAll(ids)
        if (scratchpadId != -1 && scratchpadId !in ids) scratchpadId = -1
        wsParked.retainAll(ids)
        savedWs.keys.retainAll(ids)
        unparkedAt.keys.retainAll(ids)
        for (t in tasks) {
            if (t.id in wsOf) continue
            val rule = Rules.resolve(t.pkg, Prefs.rules)
            val remembered = Prefs.workspaceOf(t.pkg).takeIf { it in 1..wsCount }
            val ruled = rule?.workspace?.takeIf { it in 1..wsCount }
            val ws = ruled ?: if (t.id in minimized && remembered != null) remembered else workspace
            wsOf[t.id] = ws
            wsOrder.getOrPut(ws) { ArrayList() }.add(t.id)
            if (rule?.float == FloatMode.Always) floating.add(t.id)
        }
        // Parked windows found after a restart belong to their workspace, not to "minimized by the user".
        // The scratchpad is the exception: its hidden state is a minimize and must survive a workspace switch.
        for (t in tasks) {
            if (workspaceOf(t) != workspace && t.id != scratchpadId && t.id in minimized && t.id !in wsParked) {
                savedWs[t.id] = minimized.remove(t.id) ?: Rect(t.bounds)
                wsParked.add(t.id)
            }
        }
        val added = ids - knownWs
        val removed = knownWs - ids
        knownWs = ids
        if (added.isNotEmpty() || removed.isNotEmpty()) requestLayout()
    }

    /** Coalesce layout requests: one pass after a burst of window changes, and one late pass that
     *  re-asserts the layout after a freshly adopted window's window-mode change has landed. */
    private fun requestLayout() {
        if (!tilingEnabled || layoutPending) return
        layoutPending = true
        ui.postDelayed({ layoutPending = false; layoutNow() }, 80)
        ui.postDelayed({ layoutNow() }, 600)
    }

    private fun layoutNow() {
        if (!tilingEnabled) return
        autoFloat()
        val frames = layoutFrames()
        if (frames.isEmpty()) return
        for ((t, body) in frames) {
            // A window the platform refuses to shrink keeps its own size: asking again every pass would fight it,
            // unless the tile itself changed, which is a new question.
            if (t.id in refused && refused[t.id] == body) continue
            refused.remove(t.id)
            if (t.bounds != body) ShellClient.request("resize", t.id, *rectArgs(body))
        }
        svc.scheduleRefresh(120)
    }

    /** The windows of the active workspace with the rectangle each should occupy (title bar included). */
    private fun layoutFrames(): List<Pair<Task, Rect>> {
        val kind = LayoutKind.of(Prefs.wsLayout(workspace))
        if (kind == LayoutKind.Floating) return emptyList()
        val ids = wsOrder[workspace] ?: return emptyList()
        // One tile per group, in the slot of its first window: only the active tab takes part,
        // the other tabs are parked. The rest of the order is the plain window order.
        val list = ArrayList<Task>()
        val groups = HashSet<Int>()
        for (id in ids) {
            val t = tasks.firstOrNull { it.id == id } ?: continue
            val g = groupOf[t.id]
            if (g != null) {
                if (!groups.add(g)) continue
                val active = groupActive[g]?.let { mid -> tasks.firstOrNull { it.id == mid } } ?: continue
                if (active.id in minimized || active.id in floating || !active.visible || active.id == fullscreenId || active.id == maximizedId || active.id == scratchpadId) continue
                list.add(active)
            } else if (t.id !in minimized && t.id !in floating && t.visible && t.id != fullscreenId && t.id != maximizedId && t.id != scratchpadId) {
                list.add(t)
            }
        }
        if (list.isEmpty()) return emptyList()
        val frames = LayoutEngine.layout(
            kind, Box(deskArea.left, deskArea.top, deskArea.right, deskArea.bottom),
            list.size, ratio = wsRatio[workspace] ?: Prefs.wsRatio(workspace), masterCount = 1,
            gap = if (gapsEnabled) dp(5) else 0, outerGap = if (gapsEnabled) dp(6) else 0,
            maxWidths = list.map { maxWidthPx(it.pkg) },
        )
        return list.mapIndexedNotNull { i, t ->
            frames.getOrNull(i)?.let { f ->
                // Tiled windows have no title bar (Decor knows), so the app gets the whole tile.
                // A group's tab strip lives in that title bar: the app starts below it.
                val top = if (isGrouped(t.id)) f.top + decor.barH else f.top
                t to clampMaxWidth(Rect(f.left, top, f.right, f.bottom), t.pkg)
            }
        }
    }

    /** Apps that cannot be resized keep their own size as floating windows instead of being crushed into a tile. */
    private fun autoFloat() {
        val ids = wsOrder[workspace] ?: return
        for (id in ids) {
            val t = tasks.firstOrNull { it.id == id } ?: continue
            if (t.resizeable || id in floating || id in forceTiled || id in groupOf || id in minimized || id in wsParked) continue
            val rule = Rules.resolve(t.pkg, Prefs.rules)
            if (rule?.float == FloatMode.Never) continue
            floating.add(id)
            savedFloat[id] = Rect(t.bounds)
            if (rule?.float != FloatMode.Always) resizeHint(t, "can't be resized")
        }
    }

    /**
     * The resize policy for a window whose app wants more than its tile.
     *
     * The tile is handed to the task as-is even when it is below the app's declared minimum: the task
     * keeps that rectangle and the platform fits the app inside it (normally by letterboxing the
     * content at its minimum). Because the task still covers the whole tile, a click in the empty
     * margin lands on the window like any other (focus included), and the overflow outline is drawn
     * on the click-through stage, which takes no input.
     *
     * Not every app or windowing stack accepts a task below its minimum: if the reported bounds keep
     * coming back off the tile, the platform has clamped the window to its own minimum instead.
     * Android cannot clip one app's window to another's rectangle, so there is nothing to letterbox
     * with - the window is floated at the size it insists on. A "never float" rule (or an explicit
     * tile request) wins: the window is then left where it is and no longer resized.
     */
    private fun checkSizes() {
        if (!tilingEnabled) {
            letterbox.clear(); offTile.clear(); refused.clear()
            return
        }
        val frames = layoutFrames()
        val live = frames.map { it.first.id }.toSet()
        letterbox.keys.retainAll(live)
        offTile.keys.retainAll(live)
        refused.keys.retainAll(live)
        val now = android.os.SystemClock.uptimeMillis()
        val slop = dp(4)
        for ((t, tile) in frames) {
            if (t.minW <= tile.width() && t.minH <= tile.height()) {
                letterbox.remove(t.id); offTile.remove(t.id); refused.remove(t.id)
                continue
            }
            // A window mid-transition is not evidence of anything yet.
            if (t.id in wsParked || decor.owns(t.id) || !onScreen(t.bounds)) {
                letterbox.remove(t.id); offTile.remove(t.id)
                continue
            }
            if (near(t.bounds, tile, slop)) {
                // Centred at the minimum, clipped to the tile: the margin is what the outline marks.
                val content = LayoutEngine.letterbox(Box(tile.left, tile.top, tile.right, tile.bottom), t.minW, t.minH)
                letterbox[t.id] = Rect(content.left, content.top, content.right, content.bottom)
                offTile.remove(t.id)
                refused.remove(t.id)
                continue
            }
            letterbox.remove(t.id)
            if (refused[t.id] == tile) continue
            // Let a fresh window finish launching and the resize round trip land before judging it.
            if (now - (firstSeen[t.id] ?: now) < 2000) continue
            val n = (offTile[t.id] ?: 0) + 1
            if (n < 3) { offTile[t.id] = n; continue }
            offTile.remove(t.id)
            if (Rules.resolve(t.pkg, Prefs.rules)?.float == FloatMode.Never || t.id in forceTiled || t.id in groupOf) {
                refused[t.id] = tile
                continue
            }
            floating.add(t.id)
            savedFloat[t.id] = Rect(t.bounds)
            resizeHint(t, "doesn't fit this tile")
        }
    }

    /** True when two rectangles agree within [slop] pixels on every edge. */
    private fun near(a: Rect, b: Rect, slop: Int) =
        kotlin.math.abs(a.left - b.left) <= slop && kotlin.math.abs(a.top - b.top) <= slop &&
            kotlin.math.abs(a.right - b.right) <= slop && kotlin.math.abs(a.bottom - b.bottom) <= slop

    /** The app's wanted content rectangle when its tile is too small, for the stage's overflow outline. */
    fun letterboxOf(id: Int): Rect? = letterbox[id]

    /** One OSD per app when a window cannot fit, offering the float rule that would settle it. */
    private fun resizeHint(t: Task, why: String) {
        if (!warnedFit.add(t.pkg)) return
        val app = Apps.get(ctx, t.pkg)?.label ?: t.pkg
        showOsd("$app $why", action = "Float") {
            Prefs.setRule(Rules.of(Prefs.rules, t.pkg).copy(float = FloatMode.Always))
            if (t.id !in floating) {
                floating.add(t.id)
                savedFloat[t.id] = Rect(t.bounds)
            }
            layoutNow()
            svc.scheduleRefresh(60)
            toast("$app always floats")
        }
    }

    /** Where a window belongs in the tiling, if it is part of it. */
    private fun tileFor(t: Task): Rect? = layoutFrames().firstOrNull { it.first.id == t.id }?.second

    /** True when the layout owns this window's rectangle, so Decor draws no title bar for it. */
    fun isTiled(id: Int): Boolean =
        tilingEnabled && id != scratchpadId && id !in floating && id !in groupOf && id !in minimized && id !in wsParked &&
            LayoutKind.of(Prefs.wsLayout(workspace)) != LayoutKind.Floating &&
            wsOrder[workspace]?.contains(id) == true

    /** True when a group's tile is owned by the layout, so its tab strip is not a drag handle. */
    fun groupInLayout(id: Int): Boolean =
        id in groupOf && tilingEnabled && LayoutKind.of(Prefs.wsLayout(workspace)) != LayoutKind.Floating

    private fun parkWs(t: Task) {
        // The scratchpad window is at home on every workspace.
        if (t.id in wsParked || t.id in sticky || t.id == scratchpadId) return
        wsParked.add(t.id)
        savedWs[t.id] = Rect(t.bounds)
        val y = screen.height() + dp(200)
        ShellClient.request("resize", t.id, t.bounds.left, y, t.bounds.right, y + t.bounds.height())
    }

    private fun unparkWs(t: Task) {
        val r = savedWs.remove(t.id) ?: return
        wsParked.remove(t.id)
        // The resize is asynchronous: don't mistake the window for "parked" again before it lands.
        unparkedAt[t.id] = android.os.SystemClock.uptimeMillis()
        if (t.id in minimized) return
        ShellClient.request("resize", t.id, *rectArgs(if (t.id in floating) fit(r) else r))
    }

    // ---- groups: the tab strip's model ----

    /** The tabs of [id]'s group for its title bar, in tab order; empty when it is not grouped. */
    fun groupTabs(id: Int): List<GroupTab> {
        val g = groupOf[id] ?: return emptyList()
        val active = groupActive[g] ?: return emptyList()
        return groupMembers[g].orEmpty().mapNotNull { mid ->
            val t = tasks.firstOrNull { it.id == mid } ?: return@mapNotNull null
            val app = Apps.get(ctx, t.pkg)
            GroupTab(mid, app?.label ?: t.pkg, app?.icon?.asAndroidBitmap(), mid == active)
        }
    }

    /** Super+G: put the focused window in a group (joining one on this workspace), or toggle it out. */
    fun toggleGroup(t: Task? = null) {
        val w = t ?: focusedTask() ?: return
        if (w.id in sticky) { toast("Unpin the window first"); return }
        if (fullscreenId != -1) exitFullscreen()
        val g = groupOf[w.id]
        if (g != null) {
            if (groupMembers[g].orEmpty().size <= 1) {
                dissolveGroup(g)
                toast("Ungrouped")
            } else {
                forgetGroupMember(w.id)
                toast("Left the group")
            }
            return
        }
        // Join the first group in this workspace's tile order, whatever tab of it is showing.
        val host = wsOrder[workspaceOf(w)].orEmpty().asSequence()
            .filter { it != w.id }
            .mapNotNull { groupOf[it] }
            .firstOrNull()
        val key = host ?: nextGroup++
        groupMembers.getOrPut(key) { ArrayList() }.add(w.id)
        groupOf[w.id] = key
        floating.remove(w.id)
        forceTiled.add(w.id)
        groupActive[key] = w.id
        syncGroupVisibility(key)
        layoutNow()
        svc.scheduleRefresh(60)
        toast(if (host == null) "New group" else "Joined the group")
    }

    /** Super+Alt+G: take the focused window out of its group. */
    fun ungroup(t: Task? = null) {
        val w = t ?: focusedTask() ?: return
        if (groupOf[w.id] == null) return
        forgetGroupMember(w.id)
        toast("Moved out of the group")
    }

    /** Super+Alt+Tab: the next tab of the focused window's group. */
    fun cycleGroupTab(dir: Int = 1, t: Task? = null) {
        val w = t ?: focusedTask() ?: return
        val g = groupOf[w.id] ?: return
        val members = groupMembers[g].orEmpty()
        if (members.size <= 1) return
        val i = members.indexOf(groupActive[g]).let { if (it < 0) 0 else it }
        setGroupActive(g, members[(i + dir).mod(members.size)])
    }

    /** Super+Alt+1…5: the nth tab of the focused window's group. */
    fun jumpGroupTab(n: Int) {
        val w = focusedTask() ?: return
        val g = groupOf[w.id] ?: return
        groupMembers[g]?.getOrNull(n - 1)?.let { setGroupActive(g, it) }
    }

    /** A tab was clicked: show and focus that member. */
    fun activateTab(id: Int) {
        groupOf[id]?.let { setGroupActive(it, id) }
    }

    private fun setGroupActive(g: Int, id: Int) {
        groupActive[g] = id
        syncGroupVisibility(g)
        val t = tasks.firstOrNull { it.id == id } ?: return
        if (workspaceOf(t) == workspace && id !in minimized) ShellClient.request("focus", id)
        layoutNow()
        svc.scheduleRefresh(60)
    }

    /** Show the active tab of [g] and park the rest; only for a group on the current workspace. */
    private fun syncGroupVisibility(g: Int) {
        val active = groupActive[g] ?: return
        val at = tasks.firstOrNull { it.id == active } ?: return
        if (workspaceOf(at) != workspace) return
        for (mid in groupMembers[g].orEmpty()) {
            val m = tasks.firstOrNull { it.id == mid } ?: continue
            if (mid == active) showInGroup(m) else hideInGroup(m)
        }
    }

    /** Hide a tab behind the active one, the same way a workspace parks its windows. */
    private fun hideInGroup(t: Task) {
        if (!groupHidden.add(t.id)) return
        // A minimized tab is already off screen: parking it would save its off-screen bounds.
        if (t.id !in minimized && t.id !in wsParked) parkWs(t)
    }

    private fun showInGroup(t: Task) {
        if (!groupHidden.remove(t.id)) return
        if (t.id !in minimized && t.id in wsParked) unparkWs(t)
    }

    /** Drop [id] from its group; the next tab takes over when it was the shown one. */
    private fun forgetGroupMember(id: Int) {
        val g = groupOf.remove(id) ?: return
        groupHidden.remove(id)
        val members = groupMembers[g] ?: return
        members.remove(id)
        if (members.isEmpty()) {
            groupMembers.remove(g)
            groupActive.remove(g)
            return
        }
        if (groupActive[g] == id) {
            groupActive[g] = members.first()
            syncGroupVisibility(g)
        }
        if (members.size == 1) dissolveGroup(g) else layoutNow()
        svc.scheduleRefresh(60)
    }

    /** A group of one is no group: show the remaining window and forget it. */
    private fun dissolveGroup(g: Int) {
        val members = groupMembers.remove(g) ?: return
        groupActive.remove(g)
        for (mid in members) {
            groupOf.remove(mid)
            tasks.firstOrNull { it.id == mid }?.let(::showInGroup)
        }
        layoutNow()
        svc.scheduleRefresh(60)
    }

    /** Forget tabs whose windows are gone, and keep every group's active tab valid. */
    private fun syncGroups() {
        val ids = tasks.map { it.id }.toSet()
        groupHidden.retainAll(ids)
        groupOf.keys.retainAll(ids)
        val it = groupMembers.entries.iterator()
        while (it.hasNext()) {
            val (g, members) = it.next()
            members.retainAll(ids)
            if (members.isEmpty()) {
                it.remove()
                groupActive.remove(g)
            } else if (groupActive[g] !in members) {
                groupActive[g] = members.first()
            }
        }
    }

    /** Minimized windows are parked below the screen edge; this remembers where they came from. */
    private val minimized = HashMap<Int, Rect>()
    private val normalized = HashSet<Int>()
    private val firstSeen = HashMap<Int, Long>()
    private val attempts = HashMap<Int, Int>()
    private var topId = -1
    private var zOrder: List<Int> = emptyList()
    val decor = Decor(this)
    private val restore = HashMap<Int, Rect>()
    private var fallbackPkgs: List<String> = emptyList()
    private var launches = 0

    // The taskbar also hears every click elsewhere on the monitor, which is our cue that focus may have changed.
    private val taskbar = OverlayWindow(this, focusable = false, onOutside = { svc.burstRefresh() }) { TaskbarContent(this) }

    // The desktop layer: pinned-app icons and the wallpaper's right-click menu. It is shown before the
    // bar and the dock, so those (and every menu) stay stacked above it.
    private val desktopWin = OverlayWindow(this, focusable = false) { DesktopContent(this) }

    // The dock: Omarchy's separate launcher bar at the bottom, with the apps button, pinned and running apps.
    var dockMode by mutableStateOf(Prefs.dockMode)
        private set
    var dockVisible by mutableStateOf(false)
        private set
    private var dockRevealed = false
    private val dockWin = OverlayWindow(this, focusable = false) { DockContent(this) }
    private val dockEdge = OverlayWindow(this, focusable = false) { DockEdge(this) }
    private val hideDock = Runnable { revealDock(false) }
    val dockEnabled get() = dockMode != Prefs.DOCK_OFF
    private val menuWin = OverlayWindow(this, focusable = true, onOutside = { hideMenu() }) { MenuContent(this) }
    private val appsWin = OverlayWindow(this, focusable = true, onOutside = { hideMenu() }) { AppLauncherContent(this) }
    private val quakeWin = OverlayWindow(this, focusable = true, onOutside = { hideQuake() }) { QuakeConsoleContent(this) }
    private var popup: OverlayWindow? = null

    // Alt+Tab switcher
    var switcher by mutableStateOf(listOf<Task>())
        private set
    var switcherIndex by mutableStateOf(0)
        private set
    val switcherOpen get() = switcher.isNotEmpty()
    private val switcherWin = OverlayWindow(this, focusable = false, touchable = false) { SwitcherContent(this) }

    // Quick settings, toast, tooltip
    var quickOpen by mutableStateOf(false)
        private set

    // Night light: a warm wash over the monitor only, drawn by a non-touchable overlay. Android's own
    // night display is a phone-wide setting (ColorDisplayManager has no per-display API) that also
    // tints the phone panel and outlives the desk, so the monitor gets its own tint instead.
    var nightLight by mutableStateOf(Prefs.nightLight)
        private set
    private val nightWin = OverlayWindow(this, focusable = false, touchable = false) { NightLightTint() }

    private val quickWin = OverlayWindow(this, focusable = false, onOutside = { hideQuick() }) { QuickPanelContent(this) }
    var toastText by mutableStateOf("")
        private set
    private val toastWin = OverlayWindow(this, focusable = false, touchable = false) { ToastContent(toastText) }
    // On-screen display for state changes (workspace, layout, dock, theme, size, night light, recording).
    // One window: newer content replaces the pill instead of stacking, and the timer restarts. It is
    // rebuilt when an action needs it to take clicks (a plain OSD stays click-through).
    var osd by mutableStateOf<Osd?>(null)
        private set
    private var osdWin: OverlayWindow? = null
    private var osdTouchable = false
    private var osdAction: (() -> Unit)? = null
    private val hideOsd = Runnable { osdWin?.hide(); osd = null; osdAction = null }
    var tipText by mutableStateOf("")
        private set
    private var tipWin: OverlayWindow? = null
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())

    // Clipboard history. Android 10+ only hands the clipboard to the app that has focus (or the default
    // IME), and accessibility services are not reliably exempt. While the panel is open it is read two
    // ways: through the helper, which as the shell user may call the internal clipboard service directly,
    // and from the focused overlay itself as a fallback. Nothing is captured in the background.
    private val clipboard get() = svc.getSystemService(android.content.ClipboardManager::class.java)
    private val clipboardWin = OverlayWindow(this, focusable = true, onOutside = { hideClipboard() }) { ClipboardPanelContent(this) }
    var clipboardOpen by mutableStateOf(false)
        private set
    var clipHistory by mutableStateOf(emptyList<String>())
        private set
    var clipIndex by mutableStateOf(0)
        private set
    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }

    // Screen recording of the monitor: the helper runs screenrecord, the app only tracks the file.
    var recordingPath by mutableStateOf<String?>(null)
        private set
    private val recordCheck = Runnable { refreshRecording() }
    private var recordGen = 0
    private var recordStopping = false

    // Notification toast (top right) and window previews
    var toastNotif by mutableStateOf<Notif?>(null)
        private set
    private val notifWin = OverlayWindow(this, focusable = false) { NotifToastContent(this) }
    private val hideNotif = Runnable { notifWin.hide(); toastNotif = null }
    var previews by mutableStateOf(mapOf<Int, androidx.compose.ui.graphics.ImageBitmap>())
        private set
    var tipTask by mutableStateOf(-1)
        private set
    private val onTop = HashSet<Int>()
    private val dpiApplied = HashSet<Int>()
    /** Windows that appeared after we started: they open behind our always-on-top windows and must be raised once. */
    private val fresh = HashSet<Int>()
    private var known: Set<Int>? = null
    private val raiseAgain = HashSet<Int>()
    /** New windows still owed a re-layout nudge: id → how many have been done. */
    private val kicks = HashMap<Int, Int>()

    fun start() {
        setXiaomiDots(false)
        decor.start()
        // 1×1 off screen until refresh() knows what the workspace holds: a full-screen touchable
        // overlay would swallow the first click meant for a window.
        desktopWin.show(1, 1, Gravity.TOP or Gravity.LEFT, -2, deskArea.top)
        showTaskbar()
        updateDock()
        bindMice(offerTouchpad = true)
        if (Prefs.panelOff) setPanel(false)
        ShellClient.request("fixnav")
        ensureNotificationAccess()
        applyScale()
        setMonitorIme(true)
        setDockDnd(true)
        applyNightLight()
        refreshDisplays()
        refresh()
    }

    private var touchpadOffered = false

    /** Bind attached mice to this display; with none attached, open the phone touchpad once. */
    private fun bindMice(offerTouchpad: Boolean) {
        if (!Prefs.autoMouse) return
        ShellClient.request("mouse", id) { n ->
            if (offerTouchpad && n == "0" && Prefs.autoTouchpad && !touchpadOffered) {
                touchpadOffered = true
                TouchpadActivity.open(svc)
            }
        }
    }

    private var keyboardFor = 0L

    /**
     * A view on the monitor was focused or clicked. An editable one calls up the phone's keyboard (unless a real
     * keyboard is attached); a click on anything else puts it away again.
     */
    fun onFieldFocus(editable: Boolean, clicked: Boolean) {
        if (!Prefs.autoKeyboard || !helper) return
        val now = android.os.SystemClock.uptimeMillis()
        if (editable) {
            if (svc.hasHardwareKeyboard()) return
            keyboardFor = now
            TouchpadActivity.showKeyboard(svc)
        } else if (clicked && now - keyboardFor > 600) {
            TouchpadActivity.hideKeyboard()
        }
    }

    private fun setDockDnd(docked: Boolean) {
        if (docked) {
            if (Prefs.dockDnd && !Prefs.dndManaged) {
                ShellClient.request("sh", "cmd notification set_dnd priority") { r -> if (r != null) Prefs.dndManaged = true }
            }
        } else if (Prefs.dndManaged) {
            ShellClient.request("sh", "cmd notification set_dnd off")
            Prefs.dndManaged = false
        }
    }

    fun applyDockDnd() = setDockDnd(Prefs.dockDnd).also { if (!Prefs.dockDnd) setDockDnd(false) }

    /** The system's own on-screen keyboard would open on the monitor itself; keep it off there while docked. */
    private fun setMonitorIme(hidden: Boolean) = ShellClient.request("imepolicy", id, if (hidden) 2 else 0)

    /** Type text into whatever has keyboard focus on the monitor: as key presses if possible, otherwise by pasting. */
    fun typeText(text: String) {
        ShellClient.request("text", id, text) { r -> if (r != "ok") svc.pasteOn(id, text) }
    }

    fun sendKey(code: Int, meta: Int = 0) = ShellClient.request("key", id, code, meta)

    /**
     * Dispatch a keystroke originating from the on-phone touchpad/keyboard: honors modal overlays,
     * Quake console lock, Alt+Tab, Alt+F4, and user-configured [Keymap] chords before falling back
     * to injecting [code]+[meta] onto the monitor.
     */
    fun dispatchVirtualKey(code: Int, meta: Int = 0) {
        val shift = (meta and KeyEvent.META_SHIFT_ON) != 0
        val ctrl = (meta and KeyEvent.META_CTRL_ON) != 0
        val alt = (meta and KeyEvent.META_ALT_ON) != 0
        val sup = (meta and KeyEvent.META_META_ON) != 0
        val chord = Chord(code, meta = sup, shift = shift, ctrl = ctrl, alt = alt)

        if (quakeOpen) {
            if (code == KeyEvent.KEYCODE_ESCAPE) { hideQuake(); return }
            val b = Keymap.effective().firstOrNull { it.chord() == chord }
            if (b?.action == Keymap.QUAKE) { toggleQuake(); return }
            when (code) {
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { quakeSubmit(); return }
                KeyEvent.KEYCODE_DPAD_UP -> { quakeHistory(-1); return }
                KeyEvent.KEYCODE_DPAD_DOWN -> { quakeHistory(1); return }
            }
            if (code == KeyEvent.KEYCODE_L && ctrl) { quakeClear(); return }
            if (b != null) return
            sendKey(code, meta)
            return
        }

        if (code == KeyEvent.KEYCODE_TAB && alt && !sup && !ctrl) {
            switchNextAutoCommit(shift)
            return
        }
        if (switcherOpen) {
            when (code) {
                KeyEvent.KEYCODE_ESCAPE -> { switchCancel(); return }
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { switchCommit(); return }
            }
        }
        if (alt && code == KeyEvent.KEYCODE_F4) {
            focusedTask()?.let { close(it) }
            return
        }

        if (overviewOpen && !sup && !alt && !ctrl) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { overviewMove(-1, 0); return }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { overviewMove(1, 0); return }
                KeyEvent.KEYCODE_DPAD_UP -> { overviewMove(0, -1); return }
                KeyEvent.KEYCODE_DPAD_DOWN -> { overviewMove(0, 1); return }
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { overviewFocusSelected(); return }
                KeyEvent.KEYCODE_X -> { overviewCloseSelected(); return }
                KeyEvent.KEYCODE_ESCAPE -> { hideOverview(); return }
            }
        }
        if (menuOpen && !sup && !alt) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { menuMove(1); return }
                KeyEvent.KEYCODE_DPAD_UP -> { menuMove(-1); return }
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { menuRun(); return }
                KeyEvent.KEYCODE_DEL -> if (menuQuery.isEmpty() && menuBack()) return
            }
        }
        if (appsOpen && !sup && !alt) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { appsMove(1); return }
                KeyEvent.KEYCODE_DPAD_UP -> { appsMove(-1); return }
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { appsRun(); return }
            }
        }
        if (clipboardOpen && !sup && !alt) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { clipMove(1); return }
                KeyEvent.KEYCODE_DPAD_UP -> { clipMove(-1); return }
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { clipPaste(); return }
                KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> { clipDelete(); return }
            }
        }
        if (code == KeyEvent.KEYCODE_ESCAPE && !sup && !alt) {
            when {
                pickerOpen -> { closePicker(); return }
                regionOpen -> { closeRegion(); return }
                overviewOpen -> { hideOverview(); return }
                helpOpen -> { hideHelp(); return }
                menuOpen -> { if (!menuBack()) hideMenu(); return }
                appsOpen -> { hideMenu(); return }
                quickOpen -> { hideQuick(); return }
                themeOpen -> { hideThemePicker(); return }
                clipboardOpen -> { hideClipboard(); return }
            }
        }

        val b = Keymap.effective().firstOrNull { it.chord() == chord }
        if (b != null) {
            runAction(b)
            return
        }
        sendKey(code, meta)
    }

    fun stop() {
        stopped = true
        captureBusy = false
        closeRegion()
        closePicker()
        dismissPopup()
        hideMenu()
        hideQuick()
        hideClipboard()
        hideTip()
        hideOverview()
        hideQuake()
        switchCancel()
        toastWin.hide()
        osdWin?.hide()
        notifWin.hide()
        callWin.hide()
        callNotif = null
        fsEdge.hide()
        fsPill.hide()
        fullscreenId = -1
        hideSystemNav(false)
        ui.removeCallbacksAndMessages(null)
        decor.stop()
        taskbar.hide()
        desktopWin.hide()
        dockWin.hide()
        dockEdge.hide()
        nightWin.hide()
        setXiaomiDots(true)
        ShellClient.request("mouse", -1)
        ShellClient.request("pointer_stop")
        setMonitorIme(false)
        setDockDnd(false)
        if (panelOff) setPanel(true)
    }

    /**
     * Xiaomi draws three dots at the top of every window and reserves a strip for them, which leaves a gap under
     * our title bar. Its own secure setting turns that off; we hold it off only while the monitor is in use.
     */
    private fun setXiaomiDots(on: Boolean) {
        try {
            val cr = svc.contentResolver
            if (!on) {
                if (android.provider.Settings.Secure.getInt(cr, "disable_decoration_dot", 0) == 0) {
                    android.provider.Settings.Secure.putInt(cr, "disable_decoration_dot", 1)
                    Prefs.dotsManaged = true
                }
            } else if (Prefs.dotsManaged) {
                android.provider.Settings.Secure.putInt(cr, "disable_decoration_dot", 0)
                Prefs.dotsManaged = false
            }
        } catch (e: SecurityException) {
            android.util.Log.w("HyperDesk", "cannot change disable_decoration_dot (grant WRITE_SECURE_SETTINGS)")
        }
    }

    fun onHelperConnected() {
        if (fullscreenId == -1) hideSystemNav(false)
        ShellClient.request("fixnav")
        ensureNotificationAccess()
        applyScale()
        setMonitorIme(true)
        bindMice(offerTouchpad = true)
        if (Prefs.panelOff) setPanel(false)
        refreshDisplays()
        refresh()
    }

    fun toggleMenu() = if (menuOpen) hideMenu() else showMenu()

    fun toggleApps() = if (appsOpen) hideMenu() else showApps()

    fun showMenu() {
        dismissPopup(); hideQuick(); hideHelp(); hideMenu(); hideQuake(); hideClipboard()
        menuCategory = null
        menuQuery = ""
        menuIndex = menuSelectable().firstOrNull() ?: 0
        menuWin.show(dp(380), WindowManager.LayoutParams.WRAP_CONTENT, Gravity.CENTER, 0, 0)
        menuOpen = true
    }

    fun showApps() {
        // Cheap safety net in case an install was missed (the list updates in place when the list arrives).
        Apps.load(svc)
        dismissPopup(); hideQuick(); hideHelp(); hideMenu(); hideQuake(); hideClipboard()
        appsQuery = ""
        appsIndex = 0
        appsWin.show(dp(460), minOf(dp(540), deskArea.height() - dp(48)), Gravity.CENTER, 0, 0)
        appsOpen = true
    }

    fun hideMenu() {
        menuWin.hide()
        appsWin.hide()
        menuOpen = false
        appsOpen = false
        menuCategory = null
        phonePicker = false
        phoneTasks = emptyList()
    }

    // Menu and launcher state live here, not in the Compose overlay: keys can arrive on another display,
    // where only this service's filter sees them.
    var menuIndex by mutableStateOf(0)
        private set
    var menuQuery by mutableStateOf("")
        private set
    var menuCategory by mutableStateOf<String?>(null)
        private set

    var appsIndex by mutableStateOf(0)
        private set
    var appsQuery by mutableStateOf("")
        private set

    fun filteredApps(): List<AppEntry> {
        val q = appsQuery.trim()
        return if (q.isEmpty()) Apps.all else Apps.all.filter { it.label.contains(q, ignoreCase = true) }
    }

    fun launcherExtras(): List<Search.Result> = Search.results(appsQuery)

    fun appsMove(dir: Int) {
        val total = filteredApps().size + launcherExtras().size
        if (total == 0) return
        appsIndex = (appsIndex + dir).mod(total)
    }

    fun appsRun() {
        val apps = filteredApps()
        val extras = launcherExtras()
        val i = appsIndex
        if (i in apps.indices) {
            launch(apps[i].pkg)
        } else {
            val ei = i - apps.size
            extras.getOrNull(ei)?.let { r -> hideMenu(); r.action(this) }
        }
    }

    fun updateAppsQuery(q: String) {
        appsQuery = q
        appsIndex = 0
    }

    fun openMenuCategory(name: String) {
        menuCategory = name
        menuQuery = ""
        menuIndex = menuSelectable().firstOrNull() ?: 0
    }

    fun menuBack(): Boolean {
        if (phonePicker) {
            phonePicker = false
            phoneTasks = emptyList()
            menuIndex = menuSelectable().firstOrNull() ?: 0
            return true
        }
        if (menuCategory != null) {
            menuCategory = null
            menuQuery = ""
            menuIndex = menuSelectable().firstOrNull() ?: 0
            return true
        }
        return false
    }

    fun menuRows(): List<MenuRow> {
        if (phonePicker) return phoneRows()
        val q = menuQuery.trim()
        if (q.isNotEmpty()) {
            return allMenuLeafRows().filter { it.label.contains(q, ignoreCase = true) }
        }
        return when (menuCategory) {
            "Style" -> styleMenuRows()
            "Capture" -> captureMenuRows()
            "Windows" -> windowsMenuRows()
            "Setup" -> setupMenuRows()
            "System" -> systemMenuRows()
            else -> rootMenuRows()
        }
    }

    private fun menuSelectable(): List<Int> = menuRows().indices.filter { !menuRows()[it].header }

    fun menuMove(dir: Int) {
        val sel = menuSelectable()
        if (sel.isEmpty()) return
        val at = sel.indexOf(menuIndex).let { if (it < 0) 0 else it }
        menuIndex = sel[(at + dir).mod(sel.size)]
    }

    fun menuRun() {
        val row = menuRows().getOrNull(menuIndex) ?: return
        if (row.header) return
        if (row.submenu) {
            row.action?.invoke()
        } else {
            hideMenu()
            row.action?.invoke()
        }
    }

    fun updateMenuQuery(q: String) {
        menuQuery = q
        menuIndex = menuSelectable().firstOrNull() ?: 0
    }

    /** The Omarchy hierarchical menu: clean top-level categories, zero shortcut clutter. */
    private fun rootMenuRows(): List<MenuRow> = listOf(
        MenuRow("Apps", submenu = false) { toggleApps() },
        MenuRow("Style", submenu = true) { openMenuCategory("Style") },
        MenuRow("Capture", submenu = true) { openMenuCategory("Capture") },
        MenuRow("Windows", submenu = true) { openMenuCategory("Windows") },
        MenuRow("Setup", submenu = true) { openMenuCategory("Setup") },
        MenuRow("System", submenu = true) { openMenuCategory("System") },
    )

    private fun styleMenuRows(): List<MenuRow> = listOf(
        MenuRow("Theme: ${C.theme.name}") { showThemePicker() },
        MenuRow("Wallpaper") { cycleWallpaper() },
        MenuRow("Bar background") { cycleBarBackground() },
        MenuRow("Bar position: ${barEdgeLabel()}") { cycleBarEdge() },
        MenuRow(if (barHidden) "Show the bar" else "Hide the bar") { toggleBar() },
        MenuRow("Dock: ${dockLabel()}") { cycleDock() },
        MenuRow(if (gapsEnabled) "Turn window gaps off" else "Turn window gaps on") { toggleGaps() },
        MenuRow(if (nightLight) "Turn night light off" else "Turn night light on") { toggleNightLight() },
        MenuRow("Interface size up") { stepScale(1) },
        MenuRow("Interface size down") { stepScale(-1) },
        MenuRow(if (fullscreenDesk) "Leave full screen desktop" else "Full screen desktop") { toggleFullscreenDesk() },
    )

    private fun captureMenuRows(): List<MenuRow> = listOf(
        MenuRow("Screenshot") { screenshot() },
        MenuRow("Region screenshot") { regionScreenshot() },
        MenuRow("Colour picker") { colourPicker() },
        MenuRow(if (recordingPath != null) "Stop recording" else "Record screen") { toggleRecording() },
    )

    private fun windowsMenuRows(): List<MenuRow> = listOf(
        MenuRow("Overview") { toggleOverview() },
        MenuRow("Next layout") { cycleLayout() },
        MenuRow("Previous layout") { cycleLayout(back = true) },
        MenuRow("Float / tile") { toggleFloating() },
        MenuRow("Pop out (all workspaces)") { toggleSticky() },
        MenuRow("Group / ungroup") { toggleGroup() },
        MenuRow("Move out of group") { ungroup() },
        MenuRow("Scratchpad") { toggleScratchpad() },
        MenuRow("Send to scratchpad") { sendToScratchpad() },
        MenuRow("Full screen") { if (fullscreenId != -1) exitFullscreen() else focusedTask()?.let { toggleFullscreen(it) } },
        MenuRow("Send window to phone") { focusedTask()?.let(::moveToPhone) },
        MenuRow("Bring window from phone", submenu = true) { openPhonePicker() },
        MenuRow("Move window to next display") { moveToNextDisplay() },
        MenuRow("Close window") { focusedTask()?.let { close(it) } },
    )

    private fun setupMenuRows(): List<MenuRow> = listOf(
        MenuRow("HyperDesk settings") { openSettings() },
        MenuRow("Keyboard shortcuts") { toggleHelp() },
        MenuRow("Reset bar layout") { resetBarOrder() },
        MenuRow("Setup guide") {
            svc.startActivity(Intent(svc, MainActivity::class.java).putExtra("guide", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
    )

    private fun systemMenuRows(): List<MenuRow> = listOf(
        MenuRow("Quick settings") { toggleQuick() },
        MenuRow("Clipboard history") { toggleClipboard() },
        MenuRow("Console") { toggleQuake() },
        MenuRow("Lock screen") { svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) },
        MenuRow("Power menu") { svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) },
    )

    private fun allMenuLeafRows(): List<MenuRow> =
        listOf(MenuRow("All apps") { toggleApps() }) +
            styleMenuRows() + captureMenuRows() + windowsMenuRows() + setupMenuRows() + systemMenuRows()

    fun showPopup(anchorX: Int, items: List<MenuItem>, fromBottom: Boolean = false) {
        dismissPopup()
        hideTip()
        val w = OverlayWindow(this, focusable = false, onOutside = { dismissPopup() }) {
            PopupContent(items) { dismissPopup() }
        }
        val x = anchorX.coerceIn(dp(8), maxOf(dp(8), screen.width() - dp(260)))
        // A dock menu opens above the dock; bar menus open just past the bar's edge.
        val y = if (fromBottom) {
            (screen.height() - dp(66) - dp(42) * items.size - dp(12) - if (barTop) 0 else barH).coerceAtLeast(dp(8))
        } else {
            barH + dp(8)
        }
        val gravity = if (fromBottom) Gravity.TOP or Gravity.LEFT else barGravity(Gravity.LEFT)
        w.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, gravity, x, y)
        popup = w
    }

    fun dismissPopup() {
        popup?.hide()
        popup = null
    }

    // ---- Alt+Tab ----

    private val autoCommitSwitch = Runnable { if (switcherOpen) switchCommit() }

    /** Step Alt+Tab switcher and auto-commit after brief pause (for phone-triggered taps). */
    fun switchNextAutoCommit(reverse: Boolean = false) {
        switchNext(reverse)
        ui.removeCallbacks(autoCommitSwitch)
        if (switcherOpen) ui.postDelayed(autoCommitSwitch, 1100L)
    }

    fun switchNext(reverse: Boolean) {
        if (switcher.isEmpty()) {
            val list = tasks.filter { it.id !in groupHidden }.sortedBy { zOrder.indexOf(it.id) }
            if (list.isEmpty()) return
            switcher = list
            loadPreviews(list)
            switcherIndex = if (reverse) list.size - 1 else minOf(1, list.size - 1)
            switcherWin.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.CENTER, 0, 0)
        } else {
            val n = switcher.size
            switcherIndex = (switcherIndex + (if (reverse) -1 else 1) + n) % n
        }
    }

    fun switchCommit() {
        val t = switcher.getOrNull(switcherIndex)
        switchCancel()
        if (t != null) activate(t)
    }

    fun switchCancel() {
        ui.removeCallbacks(autoCommitSwitch)
        switcherWin.hide()
        switcher = emptyList()
    }

    // ---- overview ----

    var overviewOpen by mutableStateOf(false)
        private set
    var overviewItems by mutableStateOf(listOf<OverviewItem>())
        private set
    var overviewIndex by mutableStateOf(0)
        private set
    var overviewDrag by mutableStateOf<OverviewItem?>(null)
        private set
    var overviewDragAt by mutableStateOf(Offset.Zero)
        private set
    var overviewDropWs by mutableStateOf(0)
        private set
    private val overviewWin = OverlayWindow(this, focusable = true) { OverviewContent(this) }
    private val captureOverview = Runnable { if (overviewOpen) captureOverviewShots() }
    private var overviewBatches = 0
    private val overviewBatchCap = 3

    fun toggleOverview() = if (overviewOpen) hideOverview() else showOverview()

    fun showOverview() {
        if (overviewOpen) return
        dismissPopup(); hideMenu(); hideQuick(); hideHelp(); hideClipboard(); hideTip(); switchCancel()
        overviewWin.show(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.LEFT, 0, 0,
        )
        overviewOpen = true
        overviewBatches = 0
        refreshOverview()
    }

    fun hideOverview() {
        if (!overviewOpen) return
        ui.removeCallbacks(captureOverview)
        overviewDragCancel()
        overviewWin.hide()
        overviewOpen = false
        overviewItems = emptyList()
    }

    /** Rebuild the grid for the current workspace: after a switch the old cards and shots are stale. */
    private fun refreshOverview() {
        overviewDragCancel()
        val list = overviewTasks()
        overviewItems = list.map { OverviewItem(it) }
        overviewIndex = list.indexOfFirst { it.id == topId }.coerceAtLeast(0)
        scheduleOverviewCapture()
    }

    /**
     * Thumbnails come in batches of at most 12 (the [captureOverviewShots] budget), captured on a delay
     * so the surfaces have settled. One batch per open plus one per workspace switch, capped at
     * [overviewBatchCap]: a wheel through many workspaces stays cheap, and past the cap the cells keep
     * their app icon and title.
     */
    private fun scheduleOverviewCapture() {
        ui.removeCallbacks(captureOverview)
        ui.postDelayed(captureOverview, 180)
    }

    /** Wheel or Super+Tab in the overview: step workspaces, wrapping, and stay open. */
    fun overviewWorkspaceStep(dir: Int) {
        if (wsCount < 2) return
        switchWorkspace((workspace - 1 + dir).mod(wsCount) + 1)
    }

    /** The windows the overview offers: this workspace's, sticky ones and the scratchpad included, in tile order. */
    private fun overviewTasks(): List<Task> {
        val order = wsOrder[workspace] ?: emptyList()
        return tasks.filter { (workspaceOf(it) == workspace || it.id in sticky || it.id == scratchpadId) && it.id !in groupHidden }
            .sortedBy { order.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    private fun captureOverviewShots() {
        if (!helper || overviewBatches >= overviewBatchCap || overviewItems.isEmpty()) return
        overviewBatches++
        // The thumbnail budget: past this the cells keep the icon and title.
        for (item in overviewItems.take(12)) {
            // Decor owns a window while it moves it: its snapshot would be half a frame.
            if (decor.owns(item.task.id)) continue
            ShellClient.snapshot(item.task.id) { bmp ->
                if (!overviewOpen || bmp == null) return@snapshot
                val shot = downscale(bmp).asImageBitmap()
                overviewItems = overviewItems.map { if (it.task.id == item.task.id) it.copy(shot = shot) else it }
            }
        }
    }

    /**
     * A smaller copy for the grid. The helper hands back hardware bitmaps, which cannot be drawn on a
     * software canvas, so the rescale is best effort: the cell scales whatever comes back anyway.
     */
    private fun downscale(b: android.graphics.Bitmap): android.graphics.Bitmap {
        val max = dp(320)
        if (b.width <= max) return b
        val h = (b.height.toLong() * max / b.width).toInt().coerceAtLeast(1)
        return try {
            android.graphics.Bitmap.createScaledBitmap(b, max, h, true)
        } catch (_: Exception) {
            b
        }
    }

    fun overviewCols(): Int = when {
        overviewItems.size <= 1 -> 1
        overviewItems.size <= 4 -> 2
        overviewItems.size <= 9 -> 3
        else -> 4
    }

    fun overviewMove(dx: Int, dy: Int) {
        if (overviewItems.isEmpty()) return
        val step = if (dx != 0) dx else dy * overviewCols()
        overviewIndex = (overviewIndex + step).coerceIn(0, overviewItems.size - 1)
    }

    fun overviewFocusSelected() {
        overviewItems.getOrNull(overviewIndex)?.let { overviewActivate(it.task) }
    }

    fun overviewCloseSelected() {
        overviewItems.getOrNull(overviewIndex)?.let { overviewClose(it.task) }
    }

    fun overviewActivate(t: Task) {
        if (tasks.none { it.id == t.id }) { removeOverview(t.id); return }
        hideOverview()
        activate(t)
    }

    fun overviewClose(t: Task) {
        removeOverview(t.id)
        close(t)
    }

    private fun removeOverview(id: Int) {
        overviewItems = overviewItems.filterNot { it.task.id == id }
        overviewIndex = overviewIndex.coerceIn(0, maxOf(0, overviewItems.size - 1))
    }

    /**
     * A strip click switches in place: [switchWorkspace] rebuilds the grid for the new workspace, so
     * the overview stays up like it does for a wheel step.
     */
    fun overviewToWorkspace(n: Int) = switchWorkspace(n)

    fun overviewDragStart(item: OverviewItem) {
        overviewDrag = item
        overviewDropWs = 0
    }

    fun overviewDragTo(at: Offset, target: Int) {
        overviewDragAt = at
        overviewDropWs = target
    }

    /** A drop keeps the overview open: the card leaves the grid, so no new thumbnail batch is needed. */
    fun overviewDrop() {
        val item = overviewDrag
        val target = overviewDropWs
        overviewDragCancel()
        if (item == null || target == 0 || target == workspace || tasks.none { it.id == item.task.id }) return
        // Sticky and scratchpad windows follow every workspace: moving them would only change their home.
        if (item.task.id in sticky || item.task.id == scratchpadId) return
        moveToWorkspace(target, follow = false, task = item.task)
        removeOverview(item.task.id)
    }

    fun overviewDragCancel() {
        overviewDrag = null
        overviewDropWs = 0
    }

    // ---- Quake console ----

    var quakeOpen by mutableStateOf(false)
        private set
    var quakeLines by mutableStateOf(listOf<QuakeLine>())
        private set
    var quakeInput by mutableStateOf("")
        private set
    var quakeRunning by mutableStateOf(false)
        private set
    private var quakeHistoryIndex = -1

    fun toggleQuake() = if (quakeOpen) hideQuake() else showQuake()

    fun showQuake() {
        dismissPopup(); hideMenu(); hideQuick(); hideHelp(); hideThemePicker(); hideOverview(); hideClipboard(); switchCancel()
        val topY = if (barTop && !barHidden) barH else 0
        quakeWin.show(
            WindowManager.LayoutParams.MATCH_PARENT, (screen.height() * 0.45f).toInt(),
            Gravity.TOP, 0, topY,
        )
        quakeOpen = true
    }

    fun hideQuake() {
        quakeWin.hide()
        quakeOpen = false
    }

    fun updateQuakeInput(s: String) {
        quakeInput = s
        quakeHistoryIndex = -1
    }

    /** Up (-1) and down (1) through the persisted commands; past the newest is an empty line. */
    fun quakeHistory(dir: Int) {
        val h = Prefs.shellHistory
        if (h.isEmpty()) return
        val i = if (quakeHistoryIndex < 0) {
            if (dir > 0) return
            h.size - 1
        } else {
            (quakeHistoryIndex + dir).let { if (it >= h.size) -1 else it.coerceAtLeast(-1) }
        }
        quakeHistoryIndex = i
        quakeInput = if (i < 0) "" else h[i]
    }

    fun quakeClear() {
        quakeLines = emptyList()
    }

    /** Runs the typed command through the helper as the shell user; nothing runs on its own. */
    fun quakeSubmit() {
        if (quakeRunning) return
        val cmd = quakeInput.replace('\n', ' ').trim()
        if (cmd.isEmpty()) return
        quakeInput = ""
        quakeHistoryIndex = -1
        val h = Prefs.shellHistory
        if (h.lastOrNull() != cmd) Prefs.shellHistory = (h + cmd).takeLast(QUAKE_HISTORY)
        if (cmd == "clear") { quakeClear(); return }
        quakeAppend(listOf(QuakeLine("$ $cmd", QuakeKind.Input)))
        if (!ShellClient.connected) {
            quakeAppend(listOf(QuakeLine("helper offline: no shell is connected", QuakeKind.Error)))
            return
        }
        quakeRunning = true
        ShellClient.request("sh", cmd) { out ->
            if (stopped) return@request
            quakeRunning = false
            if (out == null) quakeAppend(listOf(QuakeLine("error: the helper did not answer", QuakeKind.Error)))
            else if (out.isNotEmpty()) quakeAppend(out.split('\n').map { QuakeLine(it.take(QUAKE_MAX_LINE), QuakeKind.Output) })
        }
    }

    /** Keep only the tail: a chatty command must not grow the console's memory without bound. */
    private fun quakeAppend(lines: List<QuakeLine>) {
        quakeLines = (quakeLines + lines).takeLast(QUAKE_MAX_LINES)
    }

    // ---- keymap actions ----

    // The help overlay: the whole Omarchy-style map, on screen.
    private val helpWin = OverlayWindow(this, focusable = true, onOutside = { hideHelp() }) { HelpContent { hideHelp() } }
    var helpOpen by mutableStateOf(false)
        private set

    fun toggleHelp() = if (helpOpen) hideHelp() else showHelp()

    fun showHelp() {
        hideMenu(); hideQuick(); hideClipboard(); dismissPopup()
        helpWin.show(dp(640), minOf(dp(780), deskArea.height() - dp(40)), Gravity.CENTER, 0, 0)
        helpOpen = true
    }

    fun hideHelp() {
        helpWin.hide()
        helpOpen = false
    }

    private var barHidden = false
    private val themeWin = OverlayWindow(this, focusable = true, onOutside = { hideThemePicker() }) { ThemePickerContent(this) }
    var themeOpen by mutableStateOf(false)
        private set

    fun toggleThemePicker() = if (themeOpen) hideThemePicker() else showThemePicker()

    fun showThemePicker() {
        dismissPopup(); hideQuick(); hideHelp(); hideMenu(); hideClipboard()
        themeWin.show(dp(640), minOf(dp(760), deskArea.height() - dp(40)), Gravity.CENTER, 0, 0)
        themeOpen = true
    }

    fun hideThemePicker() {
        themeWin.hide()
        themeOpen = false
    }
    private var fullscreenDesk = false

    // Bar and gap appearance, toggled from the menu (Omarchy's Appearance entries).
    var barBackground by mutableStateOf(Prefs.barBackground)
        private set
    var gapsEnabled by mutableStateOf(Prefs.gaps)
        private set

    fun cycleBarBackground() {
        barBackground = (barBackground + 1) % 3
        Prefs.barBackground = barBackground
    }

    fun barEdgeLabel() = if (barTop) "top" else "bottom"

    /** Move the bar to [edge]: the taskbar, the desk area and everything anchored to the bar follow. */
    fun applyBarEdge(edge: BarEdge) {
        if (barEdge != edge) {
            barEdge = edge
            Prefs.barEdge = edge
            if (!barHidden) { taskbar.hide(); showTaskbar() }
            hideQuick(); dismissPopup(); hideTip()
            // The dock and its reveal edge hang off the bar, so they move with it.
            if (dockVisible) { dockWin.hide(); dockVisible = false }
            if (dockEdge.showing) dockEdge.hide()
        }
        updateDesktop()
        updateDock()
    }

    fun cycleBarEdge() {
        applyBarEdge(if (barTop) BarEdge.BOTTOM else BarEdge.TOP)
        showOsd("Bar: ${barEdgeLabel()}", icon = Icon.Dock)
    }

    fun barWidgets(section: BarSection): List<BarWidget> = barOrder[section] ?: BarLayout.defaultOrder(section)

    fun moveBarWidget(section: BarSection, from: Int, to: Int) {
        val next = BarLayout.move(barOrder, section, from, to)
        if (next == barOrder) return
        barOrder = next
        Prefs.barOrder = BarLayout.encode(next)
    }

    fun resetBarOrder() {
        barOrder = BarLayout.defaults()
        Prefs.barOrder = ""
        toast("Bar layout reset")
    }
    fun toggleGaps() {
        gapsEnabled = !gapsEnabled
        Prefs.gaps = gapsEnabled
        layoutNow()
    }

    /** Omarchy's "full screen desktop": hide the bar and drop the window gaps (and back). */
    fun toggleFullscreenDesk() {
        fullscreenDesk = !fullscreenDesk
        if (barHidden != fullscreenDesk) toggleBar()
        if (gapsEnabled == fullscreenDesk) toggleGaps()
        updateDock()
    }

    fun toggleBar() {
        barHidden = !barHidden
        if (barHidden) taskbar.hide() else showTaskbar()
        requestLayout()
        updateDock()
        updateDesktop()
    }

    // ---- dock ----

    fun dockLabel() = when (dockMode) {
        Prefs.DOCK_ALWAYS -> "always visible"
        Prefs.DOCK_OFF -> "off"
        else -> "auto-hide"
    }

    fun cycleDock() {
        applyDockMode((dockMode + 1) % 3)
        showOsd("Dock: ${dockLabel()}", icon = Icon.Dock)
    }

    fun applyDockMode(mode: Int) {
        dockMode = mode.coerceIn(Prefs.DOCK_AUTO, Prefs.DOCK_OFF)
        Prefs.dockMode = dockMode
        dockRevealed = false
        updateDock()
    }

    /** Re-read the settings an imported configuration changed (Settings → Configuration), without a restart. */
    fun applyConfig() {
        C.applyTo(Prefs.themeName, svc)
        decor.reloadWallpaper()
        barBackground = Prefs.barBackground
        barOrder = BarLayout.parse(Prefs.barOrder)
        applyBarEdge(Prefs.barEdge)
        if (gapsEnabled != Prefs.gaps) toggleGaps()
        if (nightLight != Prefs.nightLight) applyNightLight()
        if (workspace > Prefs.wsCount) switchWorkspace(Prefs.wsCount)
        applyDockMode(Prefs.dockMode)
        setTiling(Prefs.tiling)
        applyScale()
    }

    /** The bottom edge was reached (hover, or a tap on a touch screen): bring the dock in. */
    fun revealDock(on: Boolean) {
        ui.removeCallbacks(hideDock)
        if (on) {
            dockRevealed = true
            updateDock()
            // A tap, or a pointer that never sends a hover exit, must not pin it forever.
            ui.postDelayed(hideDock, 4000)
        } else {
            if (!dockRevealed) return
            dockRevealed = false
            updateDock()
        }
    }

    /** A hovered dock keeps itself out while the pointer rests on it, even without new motion events. */
    fun keepDock() {
        if (!dockRevealed) return
        ui.removeCallbacks(hideDock)
        ui.postDelayed(hideDock, 4000)
    }

    /**
     * Auto-hide: the dock is out of the way as soon as the workspace has a window, and the bottom edge
     * brings it back. With an empty workspace (or "always") it stays. Full screen has no dock at all.
     */
    private fun updateDock() {
        val blocked = fullscreenId != -1 || fullscreenDesk
        val want = !blocked && when (dockMode) {
            Prefs.DOCK_ALWAYS -> true
            Prefs.DOCK_OFF -> false
            else -> dockRevealed || !workspaceHasWindows(workspace)
        }
        if (want != dockVisible) {
            dockVisible = want
            if (want) {
                dockWin.show(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, if (barTop) 0 else barH,
                )
            } else {
                hideTip()
                dockWin.hide()
            }
        }
        val edge = dockMode == Prefs.DOCK_AUTO && !want && !blocked
        if (edge && !dockEdge.showing) {
            dockEdge.show(WindowManager.LayoutParams.MATCH_PARENT, dp(3), Gravity.BOTTOM, 0, if (barTop) 0 else barH)
        } else if (!edge && dockEdge.showing) {
            dockEdge.hide()
        }
    }

    // ---- desktop menu ----
    //
    // The desktop layer is an accessibility overlay, so the system stacks it above every app window:
    // a full-screen touchable layer would swallow each click meant for a window. It therefore covers
    // the desk only while the workspace is empty, and moves off screen as soon as any window is open.
    // Super+Alt+D opens the desktop menu from anywhere.

    private fun updateDesktop() {
        if (!desktopWin.showing) return
        val rects = windowRects()
        val clear = fullscreenId == -1 && rects.isEmpty()
        val area = deskArea
        if (clear) {
            desktopWin.layout(area.width(), area.height(), Gravity.TOP or Gravity.LEFT, area.left, area.top)
        } else {
            desktopWin.layout(1, 1, Gravity.TOP or Gravity.LEFT, -2, area.top)
        }
    }

    /** The rectangles of windows really on this monitor: from the helper, or from accessibility when it is offline. */
    private fun windowRects(): List<Rect> {
        if (helper) {
            return tasks.filter { it.visible && it.id !in minimized && it.bounds.top < screen.height() }.map { Rect(it.bounds) }
        }
        return try {
            svc.windowsOnAllDisplays.get(id).orEmpty().mapNotNull { w ->
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@mapNotNull null
                val pkg = w.root?.packageName?.toString()
                // A window whose owner cannot be read counts as occupied: never risk a click.
                if (pkg != null && (pkg == ctx.packageName || isHome(pkg))) null else Rect().also { w.getBoundsInScreen(it) }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun toggleDesktopMenu() {
        if (popup != null) dismissPopup() else showDesktopMenu(dp(16), deskArea.top + dp(8))
    }

    /** Right-click on the wallpaper: the desktop menu, every entry an action the desk already has. */
    fun showDesktopMenu(x: Int, y: Int) {
        hideQuick()
        hideHelp()
        hideMenu()
        popupAt(x, y, listOf(
            MenuItem("Menu") { toggleMenu() },
            MenuItem("All apps") { toggleApps() },
            MenuItem("Theme: ${C.theme.name}") { cycleTheme() },
            MenuItem("Wallpaper") { cycleWallpaper() },
            MenuItem(if (gapsEnabled) "Turn window gaps off" else "Turn window gaps on") { toggleGaps() },
            MenuItem("Dock: ${dockLabel()}") { cycleDock() },
            MenuItem(if (tilingEnabled) "Turn tiling off" else "Turn tiling on") {
                setTiling(!tilingEnabled)
                toast(if (tilingEnabled) "Tiling on" else "Tiling off")
            },
            MenuItem("HyperDesk settings") { openSettings() },
            MenuItem("Bring a window from the phone") { openPhonePicker() },
        ))
    }

    /** HyperDesk's own settings, on the phone: MainActivity is the phone's screen, not a desk window. */
    fun openSettings() {
        try {
            svc.startActivity(Intent(svc, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("Could not open settings")
        }
    }

    fun appInfo(pkg: String) {
        try {
            val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg"))
            svc.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("No app info for that app")
        }
    }

    /** A context menu at a point on the desk, shared by the desktop, icon and window menus. */
    private fun popupAt(x: Int, y: Int, items: List<MenuItem>) {
        dismissPopup()
        hideTip()
        val w = OverlayWindow(this, focusable = false, onOutside = { dismissPopup() }) { PopupContent(items) { dismissPopup() } }
        val px = x.coerceIn(dp(8), maxOf(dp(8), screen.width() - dp(260)))
        val py = y.coerceIn(dp(8), maxOf(dp(8), deskArea.bottom - dp(44) * items.size - dp(24)))
        w.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.LEFT, px, py)
        popup = w
    }

    fun cycleTheme() {
        val ids = Themes.all.map { it.id } + Themes.DYNAMIC
        applyTheme(ids[(ids.indexOf(C.theme.id) + 1).mod(ids.size)])
    }

    /** Switch the theme from anywhere on the desk (the cycle key, the theme picker) with one OSD. */
    fun applyTheme(id: String) {
        C.applyTo(id, svc)
        decor.reloadWallpaper()
        showOsd("Theme: ${C.theme.name}")
    }

    fun cycleWallpaper() {
        if (!Wallpaper.photo.exists()) { toast("Pick a photo in Settings"); return }
        Prefs.wallpaper = if (Prefs.wallpaper == -1) 0 else -1
        decor.reloadWallpaper()
        toast(if (Prefs.wallpaper == -1) "Wallpaper: your photo" else "Wallpaper: the theme")
    }

    fun stepScale(dir: Int) {
        val steps = listOf(85, 100, 115, 130, 150)
        val i = steps.indexOf(Prefs.scale).let { if (it < 0) 1 else it }
        val next = steps[(i + dir).coerceIn(0, steps.size - 1)]
        if (next == Prefs.scale) return
        Prefs.scale = next
        showOsd("Interface size: $next%", level = (next - 70) / 130f)
        applyScale()
    }

    fun resizeFocused(dx: Int, dy: Int) {
        val t = focusedTask() ?: return
        if (t.id == fullscreenId || t.id == maximizedId) return
        val b = t.bounds
        val area = workArea
        val minW = dp(220)
        val minH = dp(160)
        val left = b.left.coerceIn(area.left, (area.right - minW).coerceAtLeast(area.left))
        val top = b.top.coerceIn(area.top, (area.bottom - minH).coerceAtLeast(area.top))
        val right = (b.right + dx).coerceIn(left + minW, area.right)
        val bottom = (b.bottom + dy).coerceIn(top + minH, area.bottom)
        val r = clampMaxWidth(Rect(left, top, right, bottom), t.pkg)
        ShellClient.request("resize", t.id, *rectArgs(r))
        svc.scheduleRefresh(40)
    }

    /** Runs one keymap binding. Every action here is also reachable with a mouse. */
    fun runAction(b: KeyBinding) {
        val t = focusedTask()
        when (b.action) {
            Keymap.MENU -> toggleMenu()
            Keymap.DESKTOP -> toggleDesktopMenu()
            Keymap.APPS -> toggleApps()
            Keymap.SYSTEM_MENU -> svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            Keymap.LOCK -> svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            Keymap.HELP -> toggleHelp()
            Keymap.CLOSE -> t?.let { close(it) }
            Keymap.BACK -> navigateBack()
            Keymap.HOME -> showDesktop()
            Keymap.MINIMIZE -> t?.let { minimize(it) }
            Keymap.MAXIMIZE -> t?.let { toggleMaximize(it) }
            Keymap.FULLSCREEN -> if (fullscreenId != -1) exitFullscreen() else t?.let { toggleFullscreen(it) }
            Keymap.TOGGLE_BAR -> toggleBar()
            Keymap.DOCK -> cycleDock()
            Keymap.NIGHT_LIGHT -> toggleNightLight()
            Keymap.NOTIFICATIONS -> toggleQuick()
            Keymap.CLEAR_NOTIFICATIONS -> Notifs.clear()
            Keymap.DISMISS_NOTIFICATION -> Notifs.list.firstOrNull()?.let { Notifs.dismiss(it) }
            Keymap.THEME -> toggleThemePicker()
            Keymap.WALLPAPER -> cycleWallpaper()
            Keymap.SCALE_UP -> stepScale(1)
            Keymap.SCALE_DOWN -> stepScale(-1)
            Keymap.RESIZE -> {
                val kind = LayoutKind.of(Prefs.wsLayout(workspace))
                val isTiledWin = tilingEnabled && t != null && t.id !in floating &&
                    t.id != fullscreenId && t.id != maximizedId && kind != LayoutKind.Floating
                if (isTiledWin) {
                    if (kind == LayoutKind.Dwindle || kind == LayoutKind.MasterStack) {
                        adjustRatio(if (b.dx != 0) b.dx else b.dy)
                    }
                } else {
                    resizeFocused(b.dx, b.dy)
                }
            }
            Keymap.SCREENSHOT -> screenshot()
            Keymap.REGION_SCREENSHOT -> regionScreenshot()
            Keymap.COLOUR_PICKER -> colourPicker()
            Keymap.RECORD -> toggleRecording()
            Keymap.OVERVIEW -> toggleOverview()
            Keymap.QUAKE -> toggleQuake()
            Keymap.VOICE -> try {
                svc.startActivity(android.content.Intent(android.content.Intent.ACTION_VOICE_COMMAND).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) { toast("No voice assistant on this phone") }
            Keymap.QUICK -> toggleQuick()
            Keymap.SELECT_ALL -> ctrlKey(KeyEvent.KEYCODE_A)
            Keymap.COPY -> ctrlKey(KeyEvent.KEYCODE_C)
            Keymap.CUT -> ctrlKey(KeyEvent.KEYCODE_X)
            Keymap.PASTE -> if (clipboardOpen) clipPaste() else ctrlKey(KeyEvent.KEYCODE_V)
            Keymap.CLIPBOARD -> toggleClipboard()
            Keymap.FOCUS_LEFT -> focusDir(-1, 0)
            Keymap.FOCUS_RIGHT -> focusDir(1, 0)
            Keymap.FOCUS_UP -> focusDir(0, -1)
            Keymap.FOCUS_DOWN -> focusDir(0, 1)
            Keymap.MOVE_LEFT -> swapDir(-1, 0)
            Keymap.MOVE_RIGHT -> swapDir(1, 0)
            Keymap.MOVE_UP -> swapDir(0, -1)
            Keymap.MOVE_DOWN -> swapDir(0, 1)
            Keymap.WORKSPACE -> switchWorkspace(b.arg)
            Keymap.MOVE_WORKSPACE -> moveToWorkspace(b.arg, follow = true)
            Keymap.MOVE_WORKSPACE_SILENT -> moveToWorkspace(b.arg, follow = false)
            Keymap.WORKSPACE_NEXT -> switchWorkspace(if (workspace >= wsCount) 1 else workspace + 1)
            Keymap.WORKSPACE_PREV -> switchWorkspace(if (workspace <= 1) wsCount else workspace - 1)
            Keymap.LAYOUT -> cycleLayout()
            Keymap.LAYOUT_BACK -> cycleLayout(back = true)
            Keymap.FLOAT -> toggleFloating()
            Keymap.STICKY -> toggleSticky()
            Keymap.SCRATCHPAD -> toggleScratchpad()
            Keymap.SCRATCHPAD_SEND -> sendToScratchpad()
            Keymap.GROUP -> toggleGroup(t)
            Keymap.GROUP_OUT -> ungroup(t)
            // Super+Alt+Tab is both the group cycle and the overview: the group wins when one is focused.
            Keymap.GROUP_CYCLE -> if (t != null && isGrouped(t.id)) cycleGroupTab(t = t) else toggleOverview()
            Keymap.GROUP_TAB -> jumpGroupTab(b.arg)
            Keymap.PHONE_SEND -> t?.let(::moveToPhone)
            Keymap.PHONE_PULL -> openPhonePicker()
            Keymap.DISPLAY_NEXT, Keymap.DISPLAY_CYCLE -> moveToNextDisplay(1)
            Keymap.DISPLAY_PREV -> moveToNextDisplay(-1)
            Keymap.TOGGLE_GAPS -> toggleGaps()
            Keymap.FULLSCREEN_DESK -> toggleFullscreenDesk()
        }
    }

    // ---- quick settings, toast, tooltip ----

    // ---- notifications ----

    // An incoming call: a banner at the top of the monitor until its notification goes away.
    var callNotif by mutableStateOf<Notif?>(null)
        private set
    private val callWin = OverlayWindow(this, focusable = false) { CallBannerContent(this) }

    fun showCall(n: Notif) {
        if (!Prefs.notifications) return
        ui.post {
            callNotif = n
            callWin.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, topInset(dp(12)))
        }
    }

    /** Takes the banner down, unless [key] names a different call than the one on screen (the newest wins). */
    fun hideCall(key: String? = null) {
        if (key != null && callNotif?.key != key) return
        ui.post {
            if (key != null && callNotif?.key != key) return@post
            callWin.hide()
            callNotif = null
        }
    }

    fun callAction(a: Notif.Action) {
        if (!Notifs.send(svc, a.intent, id)) toast("The call app did not answer")
    }

    /** A banner without actions opens the call app itself, without cancelling the call notification. */
    fun openCall(n: Notif) {
        hideCall(n.key)
        if (!Notifs.open(svc, n, id)) launch(n.pkg)
        svc.scheduleRefresh(200)
    }

    fun showNotification(n: Notif) {
        if (!Prefs.notifications) return
        ui.post {
            toastNotif = n
            notifWin.show(dp(380), WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT, dp(16), topInset(dp(16)))
            ui.removeCallbacks(hideNotif)
            ui.postDelayed(hideNotif, 5500)
        }
    }

    fun dismissNotifToast() {
        ui.removeCallbacks(hideNotif)
        hideNotif.run()
    }

    fun openNotification(n: Notif) {
        dismissNotifToast()
        hideQuick()
        if (!Notifs.open(svc, n, id)) launch(n.pkg)
        Notifs.dismiss(n)
        svc.scheduleRefresh(200)
    }

    private fun ensureNotificationAccess() {
        if (Prefs.notifications && !Notifs.allowed(svc)) {
            ShellClient.request("sh", "cmd notification allow_listener ${svc.packageName}/${NotifService::class.java.name}")
        }
    }

    // ---- interface size ----

    /**
     * Apply the chosen interface size as a density override on this display. Our own overlays are built for the
     * density they were created at, so the desk is rebuilt once when it actually changes.
     */
    fun applyScale() {
        if (scaleBusy) return
        scaleBusy = true
        ShellClient.request("density", id) { out ->
            val v = out?.split(' ')?.mapNotNull { it.toIntOrNull() }
            if (v == null || v.size != 2) { scaleBusy = false; return@request }
            val (native, current) = v
            val want = (native * Prefs.scale.coerceIn(70, 200) / 100).coerceIn(96, 640)
            if (kotlin.math.abs(current - want) <= 1) { scaleBusy = false; return@request }
            ShellClient.request("density", id, if (want == native) 0 else want) { r ->
                // Rebuild only if the change really happened; otherwise we would loop.
                val now = r?.split(' ')?.getOrNull(1)?.toIntOrNull()
                if (now != null && kotlin.math.abs(now - want) <= 1) ui.postDelayed({ svc.restartDesk() }, 700) else scaleBusy = false
            }
        }
    }

    private var scaleBusy = false

    // ---- window previews ----

    /** Fetch fresh pictures of the given windows for the switcher and taskbar hover cards. */
    private fun loadPreviews(list: List<Task>) {
        for (t in list) ShellClient.snapshot(t.id) { bmp ->
            if (bmp != null) previews = previews + (t.id to bmp.asImageBitmap())
        }
    }

    fun toggleNightLight() {
        Prefs.nightLight = !nightLight
        applyNightLight()
        showOsd(if (nightLight) "Night light on" else "Night light off", icon = Icon.Moon)
    }

    /** Show or drop the monitor's warm tint. The overlay is built on this desk's display context, never the phone. */
    private fun applyNightLight() {
        nightLight = Prefs.nightLight
        if (nightLight) {
            nightWin.show(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                Gravity.TOP or Gravity.LEFT, 0, 0,
            )
        } else {
            nightWin.hide()
        }
    }

    fun toggleQuick() = if (quickOpen) hideQuick() else {
        dismissPopup(); hideMenu(); hideHelp(); hideClipboard()
        quickWin.show(dp(340), WindowManager.LayoutParams.WRAP_CONTENT, barGravity(Gravity.RIGHT), dp(12), barH + dp(12))
        quickOpen = true
    }

    fun hideQuick() {
        quickWin.hide()
        quickOpen = false
    }

    // ---- clipboard ----

    fun toggleClipboard() = if (clipboardOpen) hideClipboard() else showClipboard()

    fun showClipboard() {
        dismissPopup(); hideQuick(); hideHelp(); hideMenu(); hideQuake(); hideThemePicker(); hideOverview(); switchCancel()
        clipIndex = 0
        clipboardWin.show(dp(480), minOf(dp(560), deskArea.height() - dp(40)), Gravity.CENTER, 0, 0)
        clipboardOpen = true
        try { clipboard.addPrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
        // The window takes focus a moment after it is added, and Android shares the clipboard with the
        // focused app only.
        ui.postDelayed({ if (clipboardOpen) captureClipboard() }, 150)
        ui.post(clipPoll)
    }

    fun hideClipboard() {
        if (!clipboardOpen) return
        ui.removeCallbacks(clipPoll)
        clipboardWin.hide()
        clipboardOpen = false
        try { clipboard.removePrimaryClipChangedListener(clipListener) } catch (_: Exception) {}
    }

    /** Remember text from either source, newest first; an unchanged clipboard leaves the list (and the selection) alone. */
    private fun rememberClip(text: String) {
        if (text.isEmpty() || clipHistory.firstOrNull() == text) return
        clipHistory = (listOf(text) + clipHistory.filter { it != text }).take(MAX_CLIP)
        clipIndex = 0
    }

    /**
     * While the panel is open, ask the helper for the clipboard every couple of seconds: as the shell user
     * it is exempt from the focused-app rule, so this is the reliable source when the helper is connected.
     */
    private val clipPoll = object : Runnable {
        override fun run() {
            if (!clipboardOpen) return
            if (helper) ShellClient.request("clip", "get") { r -> if (clipboardOpen && !r.isNullOrEmpty()) rememberClip(r) }
            ui.postDelayed(this, 2000)
        }
    }

    /** The clipboard's text, or null when Android does not hand it over (no focus, or no text item). */
    private fun readClipboard(): String? {
        return try {
            val clip = clipboard.primaryClip ?: return null
            (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).text?.toString() }
                .joinToString("\n").ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    /** Remember the clipboard's text, newest first. In memory only: clipboard text can be passwords. */
    fun captureClipboard() {
        val text = readClipboard()
        // Android 10+ hides the clipboard from apps without focus: "unavailable" is the expected answer
        // whenever no HyperDesk overlay has it, and what a device check should look for.
        android.util.Log.i("HyperDesk", "clipboard capture: ${text?.let { "${it.length} chars" } ?: "unavailable"}")
        if (text != null) rememberClip(text)
    }

    fun clipMove(dir: Int) {
        if (clipHistory.isEmpty()) return
        clipIndex = (clipIndex + dir).mod(clipHistory.size)
    }

    fun clipDelete(index: Int = clipIndex) {
        if (index !in clipHistory.indices) return
        clipHistory = clipHistory.filterIndexed { i, _ -> i != index }
        clipIndex = clipIndex.coerceAtMost(clipHistory.size - 1).coerceAtLeast(0)
    }

    fun clipClear() {
        clipHistory = emptyList()
        clipIndex = 0
    }

    /** Paste an entry: it becomes the clipboard, then the app gets Ctrl+V (an accessibility paste without the helper). */
    fun clipPaste(index: Int = clipIndex) {
        val text = clipHistory.getOrNull(index) ?: return
        hideClipboard()
        try { clipboard.setPrimaryClip(android.content.ClipData.newPlainText("HyperDesk", text)) } catch (_: Exception) {}
        if (helper) sendKey(KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON) else svc.pasteOn(id, text)
    }

    /** Send a Ctrl shortcut to the focused app; an open clipboard panel would take the keys itself. */
    private fun ctrlKey(code: Int) {
        hideClipboard()
        sendKey(code, KeyEvent.META_CTRL_ON)
    }

    fun toast(text: String) {
        toastText = text
        toastWin.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, topInset(dp(12)))
        ui.removeCallbacks(hideToast)
        ui.postDelayed(hideToast, 2200)
    }

    private val hideToast = Runnable { toastWin.hide() }

    /**
     * Flash a state change in the OSD. A second call replaces the pill and restarts its timer, so a burst
     * of changes (Super+3, Super+L) never leaves stale content behind. An [action] makes the pill
     * clickable and keeps it up longer: it is the one-time hint's way to offer a rule.
     */
    fun showOsd(
        text: String, icon: Icon? = null, badge: String? = null, level: Float? = null, tint: Color = C.accent,
        action: String? = null, onAction: (() -> Unit)? = null,
    ) {
        osd = Osd(text, icon, badge, level, tint, action)
        osdAction = onAction
        val touchable = action != null
        if (osdWin == null || osdTouchable != touchable) {
            osdWin?.hide()
            osdWin = OverlayWindow(this, focusable = false, touchable = touchable) { OsdContent(osd) { runOsdAction() } }
            osdTouchable = touchable
        }
        // Bottom centre, clear of the dock and of a bottom bar: the top of the monitor belongs to the
        // bar, toasts and notification banners, and the bottom is where a media/volume-style OSD is expected.
        osdWin?.show(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, dp(72) + if (barTop) 0 else barH,
        )
        ui.removeCallbacks(hideOsd)
        ui.postDelayed(hideOsd, if (action != null) OSD_ACTION_MS else OSD_MS)
    }

    private fun runOsdAction() {
        val action = osdAction ?: return
        ui.removeCallbacks(hideOsd)
        hideOsd.run()
        action()
    }

    fun showTip(anchorX: Int, text: String, pkg: String? = null, fromBottom: Boolean = false) {
        hideTip()
        if (popup != null || menuOpen || appsOpen) return
        tipText = text
        val t = pkg?.let { p -> tasks.filter { it.pkg == p }.minByOrNull { zOrder.indexOf(it.id) } }
        tipTask = t?.id ?: -1
        if (t != null) loadPreviews(listOf(t))
        val w = OverlayWindow(this, focusable = false, touchable = false) { TipContent(tipText, previews[tipTask]) }
        if (fromBottom) {
            // Just above the dock, which sits above a bottom bar.
            w.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, dp(62) + if (barTop) 0 else barH)
        } else {
            w.show(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, barGravity(Gravity.LEFT), maxOf(dp(4), anchorX - dp(8)), barH + dp(6))
        }
        tipWin = w
    }

    fun hideTip() {
        tipWin?.hide()
        tipWin = null
    }

    fun screenshot() {
        hideQuick()
        // Let the panel disappear before the capture.
        ui.postDelayed({
            ShellClient.request("shot", captureId) { path -> toast(if (path != null) "Screenshot saved to Pictures/Screenshots" else "Screenshot failed") }
        }, 250)
    }

    // ---- screen recording ----

    /** The helper records the monitor; ask it for the state, and check back when its time limit runs out. */
    fun refreshRecording() {
        ui.removeCallbacks(recordCheck)
        if (!helper) { recordingPath = null; return }
        val gen = ++recordGen
        ShellClient.request("record", "status") { r ->
            if (gen != recordGen) return@request
            applyRecording(r)
        }
    }

    private fun applyRecording(r: String?) {
        val a = r?.split('\t')
        when (a?.getOrNull(0)) {
            "recording" -> {
                recordingPath = a.getOrNull(1)
                // Poll while it runs: an early failure (or the time limit) must flip the tile back.
                ui.removeCallbacks(recordCheck)
                ui.postDelayed(recordCheck, 5000L)
            }
            "saved" -> { recordingPath = null; toast("Recording saved: ${a.getOrNull(1)}") }
            else -> {
                // An explicit "idle" after we saw a recording means it died (a null reply is just the helper being away).
                if (r != null && recordingPath != null && !recordStopping) toast("Recording failed")
                recordingPath = null
            }
        }
    }

    fun toggleRecording() {
        if (!helper) { toast("Recording needs the helper"); return }
        recordGen++
        ui.removeCallbacks(recordCheck)
        if (recordingPath != null) {
            recordStopping = true
            showOsd("Stopping recording", icon = Icon.Record, tint = C.danger)
            // The helper waits for the MP4 to be finalized: that runs on its own thread, never here.
            ShellClient.requestSlow("record", "stop") { r ->
                recordStopping = false
                recordingPath = null
                val a = r?.split('\t')
                when (a?.getOrNull(0)) {
                    "saved" -> toast("Recording saved: ${a.getOrNull(1)}")
                    "failed" -> toast("Recording failed: ${a.getOrNull(1)}")
                    // The recording ended before the stop arrived: its saved path is still waiting in the helper.
                    "idle" -> refreshRecording()
                    else -> toast("Recording stop failed")
                }
            }
            return
        }
        hideQuick()
        // Let the panel disappear before the first frames.
        ui.postDelayed({
            ShellClient.request("record", "start", captureId) { r ->
                val a = r?.split('\t')
                if (a == null) { toast("Recording needs the helper"); return@request }
                if (a.getOrNull(0) != "started" && a.getOrNull(0) != "recording") { toast("Recording failed"); return@request }
                recordingPath = a.getOrNull(1)
                showOsd(
                    when {
                        a[0] == "recording" -> "Already recording"
                        a.getOrNull(3) == "phone" -> "Recording the phone screen"
                        else -> "Recording the monitor"
                    },
                    icon = Icon.Record, tint = C.danger,
                )
                ui.removeCallbacks(recordCheck)
                ui.postDelayed(recordCheck, 5000L)
            }
        }, 250)
    }

    // ---- region screenshot and colour picker ----
    //
    // The helper writes the capture into HyperDesk's own external files dir: under scoped storage the app
    // cannot read the helper's file in Pictures, but its own external files dir is readable. Both pickers
    // show the frozen image in a full-screen overlay and read it themselves.

    /** The region picker's frozen capture. */
    var regionImage by mutableStateOf<android.graphics.Bitmap?>(null)
        private set
    var regionOpen by mutableStateOf(false)
        private set
    private var regionWin: OverlayWindow? = null

    /** The colour picker's frozen capture. */
    var pickerImage by mutableStateOf<android.graphics.Bitmap?>(null)
        private set
    var pickerOpen by mutableStateOf(false)
        private set
    private var pickerWin: OverlayWindow? = null

    private var captureBusy = false
    private var stopped = false

    fun regionScreenshot() {
        if (regionOpen) { closeRegion(); return }
        if (pickerOpen) closePicker()
        captureMonitor("Region screenshot") { showRegion(it) }
    }

    fun colourPicker() {
        if (pickerOpen) { closePicker(); return }
        if (regionOpen) closeRegion()
        captureMonitor("Colour picker") { showPicker(it) }
    }

    /**
     * Freeze the monitor for one of the pickers: hide the panels, capture through the helper and decode
     * the PNG off the main thread. [what] names the feature in the error toasts; [onImage] runs on the
     * main thread.
     */
    private fun captureMonitor(what: String, onImage: (android.graphics.Bitmap) -> Unit) {
        if (captureBusy) return
        if (!helper) { toast("$what needs the helper"); return }
        hideQuick(); hideMenu(); hideHelp(); hideThemePicker(); hideClipboard(); dismissPopup()
        captureBusy = true
        // Let the panels disappear before the capture.
        ui.postDelayed({
            val dir = svc.getExternalFilesDir(null)
            if (dir == null) { captureBusy = false; toast("$what failed"); return@postDelayed }
            val tmp = java.io.File(dir, "capture.png")
            ShellClient.request("capture", captureId, tmp.absolutePath) { r ->
                if (stopped) { tmp.delete(); return@request }
                if (r == null) { captureBusy = false; toast("$what failed"); return@request }
                // A monitor-sized PNG is tens of megabytes once decoded: keep that off the main thread.
                Thread {
                    val bmp = softCopy(android.graphics.BitmapFactory.decodeFile(tmp.absolutePath))
                    tmp.delete()
                    ui.post {
                        if (stopped) { bmp?.recycle(); return@post }
                        captureBusy = false
                        if (bmp == null) toast("$what failed") else onImage(bmp)
                    }
                }.start()
            }
        }, 250)
    }

    /**
     * A readable copy of [b]. A hardware-backed bitmap cannot be read pixel by pixel (the colour picker
     * does) or drawn on a software canvas, so copy those into ARGB_8888 and drop the original.
     */
    private fun softCopy(b: android.graphics.Bitmap?): android.graphics.Bitmap? {
        if (b == null || b.config != android.graphics.Bitmap.Config.HARDWARE) return b
        val soft = try { b.copy(android.graphics.Bitmap.Config.ARGB_8888, false) } catch (_: Exception) { null } ?: return b
        b.recycle()
        return soft
    }

    /** A full-screen focusable overlay for a frozen capture; null if its window cannot be added. */
    private fun captureWindow(content: @Composable () -> Unit): OverlayWindow? {
        val w = OverlayWindow(this, focusable = true, content = content)
        w.show(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            Gravity.TOP or Gravity.LEFT, 0, 0,
        )
        return if (w.showing) w else null
    }

    private fun showRegion(bmp: android.graphics.Bitmap) {
        regionImage = bmp
        regionWin = captureWindow { RegionShotContent(this) }
        if (regionWin == null) { regionImage = null; toast("Region screenshot failed"); return }
        regionOpen = true
    }

    /** Esc, a right-click, a tiny selection or a display change: put the desktop back, with no dim left behind. */
    fun closeRegion() {
        regionWin?.hide()
        regionWin = null
        regionOpen = false
        regionImage = null
    }

    /** Crop [a]..[b] (overlay pixels) out of the frozen image and save it to Pictures/Screenshots. */
    fun finishRegion(a: Offset, b: Offset, viewW: Int, viewH: Int) {
        val bmp = regionImage ?: return
        if (viewW <= 0 || viewH <= 0) { closeRegion(); return }
        val l = minOf(a.x, b.x).coerceIn(0f, viewW.toFloat())
        val t = minOf(a.y, b.y).coerceIn(0f, viewH.toFloat())
        val r = maxOf(a.x, b.x).coerceIn(0f, viewW.toFloat())
        val bo = maxOf(a.y, b.y).coerceIn(0f, viewH.toFloat())
        if (r - l < dp(8) || bo - t < dp(8)) { closeRegion(); return }
        val x0 = (l / viewW * bmp.width).roundToInt().coerceIn(0, bmp.width - 1)
        val y0 = (t / viewH * bmp.height).roundToInt().coerceIn(0, bmp.height - 1)
        val x1 = (r / viewW * bmp.width).roundToInt().coerceIn(x0 + 1, bmp.width)
        val y1 = (bo / viewH * bmp.height).roundToInt().coerceIn(y0 + 1, bmp.height)
        closeRegion()
        Thread {
            val saved = try {
                savePng(android.graphics.Bitmap.createBitmap(bmp, x0, y0, x1 - x0, y1 - y0))
            } catch (e: Exception) { false }
            ui.post { if (!stopped) toast(if (saved) "Screenshot saved to Pictures/Screenshots" else "Screenshot failed") }
        }.start()
    }

    /**
     * Publish a PNG under Pictures/Screenshots through MediaStore. Inserting our own image needs no storage
     * permission on Android 13+, unlike writing to the helper's public folder.
     */
    private fun savePng(bmp: android.graphics.Bitmap): Boolean {
        val name = "HyperDesk_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".png"
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Screenshots")
            put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
        }
        val cr = svc.contentResolver
        val uri = cr.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            cr.openOutputStream(uri)?.use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                ?: throw java.io.IOException("no output stream")
            values.clear()
            values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
            cr.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            cr.delete(uri, null, null)
            false
        }
    }

    private fun showPicker(bmp: android.graphics.Bitmap) {
        pickerImage = bmp
        pickerWin = captureWindow { ColourPickerContent(this) }
        if (pickerWin == null) { pickerImage = null; toast("Colour picker failed"); return }
        pickerOpen = true
    }

    fun closePicker() {
        pickerWin?.hide()
        pickerWin = null
        pickerOpen = false
        pickerImage = null
    }

    /** A click in the colour picker: copy that capture pixel as #RRGGBB and close. */
    fun pickColour(x: Int, y: Int) {
        val bmp = pickerImage ?: return
        val c = try { bmp.getPixel(x.coerceIn(0, bmp.width - 1), y.coerceIn(0, bmp.height - 1)) } catch (_: Exception) { return }
        val hex = colourHex(c)
        // The overlay has focus, and Android shares the clipboard with the focused app only: copy before closing.
        try { clipboard.setPrimaryClip(android.content.ClipData.newPlainText("HyperDesk", hex)) } catch (_: Exception) {}
        closePicker()
        toast(hex)
    }

    /** Middle-click on a dock icon: close every window of that app. */
    fun closeApp(pkg: String) = tasks.filter { it.pkg == pkg }.forEach(::close)

    fun setPanel(on: Boolean) {
        ShellClient.request("panel", if (on) 2 else 0) { r -> if (r != null) panelOff = !on }
    }

    fun menuFor(e: BarEntry): List<MenuItem> {
        val t = tasks.firstOrNull { it.pkg == e.pkg }
        val items = ArrayList<MenuItem>()
        if (t != null && helper) {
            items += MenuItem(if (isMaximized(t.bounds)) "Restore size" else "Maximize") { toggleMaximize(t) }
            items += MenuItem(if (isMinimized(t)) "Show" else "Minimize") { if (isMinimized(t)) activate(t) else minimize(t) }
            items += MenuItem("New window") { newWindow(e.pkg) }
            items += MenuItem("Move to phone screen") { moveToPhone(t) }
            items += MenuItem("Bring from phone") { openPhonePicker() }
        } else if (t == null) {
            items += MenuItem("Open") { launch(e.pkg) }
        }
        items += MenuItem(if (e.pinned) "Unpin from dock" else "Pin to dock") { togglePin(e.pkg) }
        if (t != null && helper) items += MenuItem("Close", danger = true) { close(t) }
        return items
    }

    /** Right-click on a title bar: the window's own menu, with every snap layout. */
    fun showWindowMenu(x: Int, y: Int, t: Task) {
        val items = ArrayList<MenuItem>()
        items += MenuItem(if (isMaximized(t.bounds)) "Restore size" else "Maximize") { toggleMaximize(t) }
        items += MenuItem("Full screen") { toggleFullscreen(t) }
        items += MenuItem("Minimize") { minimize(t) }
        if (groupOf[t.id] != null) {
            items += MenuItem("Move out of group") { ungroup(t) }
            items += MenuItem("Next tab") { cycleGroupTab(t = t) }
        } else {
            items += MenuItem("Group with tabs") { toggleGroup(t) }
        }
        if (tilingEnabled) {
            items += MenuItem(if (t.id in floating) "Tile window" else "Float window") { toggleFloating(t) }
            items += MenuItem("Move to next workspace") {
                moveToWorkspace(if (workspaceOf(t) >= wsCount) 1 else workspaceOf(t) + 1, follow = false)
            }
        }
        // Rules only shape how the app's windows open next; the current window follows along.
        val rule = Rules.resolve(t.pkg, Prefs.rules)
        val app = Apps.get(ctx, t.pkg)?.label ?: t.pkg
        items += MenuItem(if (rule?.float == FloatMode.Always) "Always float this app ✓" else "Always float this app") {
            Prefs.setRule(Rules.of(Prefs.rules, t.pkg).copy(float = FloatMode.Always))
            if (t.id !in floating) toggleFloating(t)
            toast("$app always floats")
        }
        items += MenuItem(if (rule?.float == FloatMode.Never) "Never float this app ✓" else "Never float this app") {
            Prefs.setRule(Rules.of(Prefs.rules, t.pkg).copy(float = FloatMode.Never))
            if (t.id in floating) toggleFloating(t)
            toast("$app stays tiled")
        }
        val here = workspaceOf(t)
        items += MenuItem(if (rule?.workspace == here) "Open on workspace $here ✓" else "Open on workspace $here") {
            Prefs.setRule(Rules.of(Prefs.rules, t.pkg).copy(workspace = here))
            toast("$app opens on workspace $here")
        }
        val curMax = (rule?.maxWidth ?: 0).coerceAtLeast(0)
        val maxWLabel = when (curMax) {
            0 -> "Max width: Off"
            420 -> "Max width: Phone (420dp)"
            else -> "Max width: ${curMax}dp"
        }
        items += MenuItem(maxWLabel) {
            val steps = listOf(0, 420, 540, 640, 800, 1000)
            val i = steps.indexOf(curMax)
            val next = steps[(if (i < 0) 0 else i + 1) % steps.size]
            val stored = if (next == 0 && Rules.hasShippedMaxWidth(t.pkg)) -1 else next
            Prefs.setRule(Rules.of(Prefs.rules, t.pkg).copy(maxWidth = stored))
            if (isTiled(t.id)) layoutNow() else applyBounds(t, t.bounds)
            toast(if (next > 0) "$app max width ${next}dp" else "$app max width off")
        }
        val curDpi = rule?.dpi ?: 0
        val dpiLabel = when {
            curDpi < 0 -> "DPI: Phone"
            curDpi > 0 -> "DPI: $curDpi"
            else -> "DPI: Auto"
        }
        items += MenuItem(dpiLabel) {
            val steps = listOf(0, 160, 200, 240, 280, 320, 400, 480, -1)
            val i = steps.indexOf(curDpi)
            val next = steps[(if (i < 0) 0 else i + 1) % steps.size]
            Prefs.setRule(Rules.of(Prefs.rules, t.pkg).copy(dpi = next))
            if (next != 0) dpiApplied.add(t.id) else dpiApplied.remove(t.id)
            ShellClient.request("taskdpi", t.id, next)
            val desc = when {
                next < 0 -> "phone DPI"
                next > 0 -> "$next DPI"
                else -> "monitor DPI"
            }
            toast("$app uses $desc")
        }
        items += MenuItem("New window") { newWindow(t.pkg) }
        items += MenuItem("Move to phone screen") { moveToPhone(t) }
        items += MenuItem("Bring from phone") { openPhonePicker() }
        items += MenuItem("Close", danger = true) { close(t) }
        popupAt(x, y, items)
    }

    /** Ask the app for another window of itself. Apps that only allow one will just come to the front. */
    fun newWindow(pkg: String) {
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        startOnDesk(intent)
    }

    /** Start any intent as a window on this monitor. */
    fun startOnDesk(intent: Intent) {
        hideMenu()
        revealDock(false)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opts = ActivityOptions.makeBasic()
        opts.launchDisplayId = id
        val targetPkg = intent.`package` ?: intent.component?.packageName ?: ""
        opts.launchBounds = (if (tilingEnabled) nextTileBounds(targetPkg) else null) ?: defaultBounds()
        try {
            svc.startActivity(intent, opts.toBundle().apply { putInt("android.activity.windowingMode", MODE_WINDOW) })
        } catch (e: Exception) {
            toast("Nothing on the phone can open that")
        }
        svc.scheduleRefresh(150)
    }

    fun isMinimized(t: Task) = t.id in minimized

    // ---- state ----

    private var refreshInFlight = false
    private var refreshQueued = false

    fun refresh() {
        if (stopped) return
        if (refreshInFlight) {
            refreshQueued = true
            return
        }
        refreshInFlight = true
        ShellClient.tasks(id) { list ->
            try {
                if (stopped) return@tasks
                val hadWindows = workspaceHasWindows(workspace)
            helper = list != null
            if (list == null) {
                tasks = emptyList()
                fallbackPkgs = accessibilityPackages()
            } else {
                val mine = list.filter { it.pkg.isNotEmpty() && !isHome(it.pkg) && !transiting(it.id) }
                val ids = mine.map { it.id }.toSet()
                order.retainAll(ids)
                mine.forEach { if (it.id !in order) order.add(it.id) }
                minimized.keys.retainAll(ids)
                // Parked windows are recognised by position, so the state survives a service restart.
                mine.forEach {
                    val settling = android.os.SystemClock.uptimeMillis() - (unparkedAt[it.id] ?: 0) < 2500
                    if (it.bounds.top >= screen.height() && it.id !in minimized && it.id !in wsParked && !settling) {
                        minimized[it.id] = Prefs.bounds(it.pkg) ?: defaultBounds()
                    }
                }
                normalized.retainAll(ids)
                firstSeen.keys.retainAll(ids)
                kicks.keys.retainAll(ids)
                mine.forEach { firstSeen.putIfAbsent(it.id, android.os.SystemClock.uptimeMillis()) }
                attempts.keys.retainAll(ids)
                restore.keys.retainAll(ids)
                onTop.retainAll(ids)
                dpiApplied.retainAll(ids)
                raiseAgain.retainAll(ids)
                wsFocus.values.removeAll { it !in ids }
                known?.let { k -> fresh.addAll(ids - k) }
                fresh.retainAll(ids)
                known = ids
                // getTasks returns top-most first: the first visible, non-minimized, on-screen window is the active one.
                topId = mine.firstOrNull {
                    it.visible && it.id !in minimized && it.id !in wsParked && it.id !in groupHidden &&
                        it.bounds.left < screen.width() && it.bounds.top < screen.height()
                }?.id ?: topId.takeIf { id ->
                    id in ids && wsOf[id] == workspace && id !in minimized && id !in wsParked && id !in groupHidden
                } ?: -1
                zOrder = mine.map { it.id }
                if (maximizedId != -1 && maximizedId !in ids) maximizedId = -1
                if (fullscreenId != -1) {
                    val settled = android.os.SystemClock.uptimeMillis() - fullscreenSince > 1500
                    if (fullscreenId !in ids || (settled && topId != fullscreenId)) exitFullscreen()
                }
                tasks = mine.sortedBy { order.indexOf(it.id) }
                // Workspace membership first, so adoption can target the window's tile.
                syncWorkspaces()
                syncGroups()
                tasks.forEach(::adopt)
                settleWorkspaces()
                for (g in groupMembers.keys.toList()) syncGroupVisibility(g)
                checkSizes()
                if (pullTarget != -1) tasks.firstOrNull { it.id == pullTarget }?.let { t -> pullTarget = -1; activate(t) }
            }
            decor.update(
                tasks.filter { it.visible && it.id !in minimized && it.bounds.top < screen.height() }
                    .sortedBy { zOrder.indexOf(it.id) },
            )
            val nextEntries = computeEntries()
            if (nextEntries != entries) entries = nextEntries
            // When the first window opens on an empty workspace, drop any lingering dock reveal so it auto-hides.
            if (!hadWindows && workspaceHasWindows(workspace)) {
                dockRevealed = false
                ui.removeCallbacks(hideDock)
            }
            updateDock()
            updateDesktop()
            } finally {
                refreshInFlight = false
                if (refreshQueued && !stopped) {
                    refreshQueued = false
                    ui.post { refresh() }
                }
            }
        }
    }

    /**
     * Xiaomi's floating-window mode draws its own frame and scales content unpredictably, so every window
     * on the monitor is moved into plain multi-window mode, where it is exactly the rectangle we set.
     */
    private fun adopt(t: Task) {
        // Hidden tabs stay parked until they are the active one.
        if (t.id in minimized || t.id in groupHidden) return
        // First sighting (or not yet in window mode): window mode, a sane rectangle, and kept above the home screen.
        if (t.mode != MODE_WINDOW || t.id !in onTop) {
            normalized.remove(t.id)
            val n = (attempts[t.id] ?: 0) + 1
            attempts[t.id] = n
            if (n > 8) return
            val keep = t.mode == MODE_WINDOW && onScreen(t.bounds) && t.id !in fresh && t.id !in raiseAgain
            val rule = Rules.resolve(t.pkg, Prefs.rules)
            val byRule = rule?.takeIf { it.float == FloatMode.Always }
            val tile = if (tilingEnabled && t.id !in floating && t.id !in minimized && byRule == null) tileFor(t) else null
            val target = clampMaxWidth(
                when {
                    keep -> t.bounds
                    tile != null -> tile
                    rule?.maximize == true -> workArea
                    byRule != null -> ruleBounds(byRule)
                    Prefs.maximized(t.pkg) -> workArea
                    else -> fit(Prefs.bounds(t.pkg) ?: defaultBounds())
                },
                t.pkg,
            )
            val ruleDpi = rule?.dpi ?: 0
            if (ruleDpi != 0 && dpiApplied.add(t.id)) {
                ShellClient.request("wmode", t.id, MODE_WINDOW, *rectArgs(target), ruleDpi)
            } else {
                ShellClient.request("wmode", t.id, MODE_WINDOW, *rectArgs(target))
            }
            if (t.mode == MODE_WINDOW) onTop.add(t.id)
            if (t.id in fresh || t.id in raiseAgain) kicks.putIfAbsent(t.id, 0)
            if (fresh.remove(t.id) || t.id in raiseAgain) {
                // Raise it now, and once more after the mode switch has landed.
                ShellClient.request("focus", t.id)
                if (!raiseAgain.remove(t.id)) raiseAgain.add(t.id)
            }
            svc.scheduleRefresh(120)
            return
        }
        normalized.add(t.id)
        attempts.remove(t.id)
        kicks[t.id]?.let { done ->
            // A freshly launched/converted window on HyperOS keeps the surface crop and layout of its
            // initial launch size until its bounds really change after the launch animation settles.
            // Nudge it by two pixels and back: once early, once after the launch animation finishes.
            val age = android.os.SystemClock.uptimeMillis() - (firstSeen.getOrPut(t.id) { android.os.SystemClock.uptimeMillis() })
            val due = if (done == 0) 250 else 1100
            if (decor.owns(t.id) || !onScreen(t.bounds)) return@let
            if (age >= due) {
                val b = (if (tilingEnabled && t.id !in floating) tileFor(t) else null) ?: Rect(t.bounds)
                ShellClient.request("resize", t.id, b.left, b.top, b.right + 2, b.bottom)
                ui.postDelayed({
                    val live = tasks.firstOrNull { it.id == t.id } ?: return@postDelayed
                    if (live.id in minimized || live.id in wsParked || decor.owns(live.id)) return@postDelayed
                    val target = (if (tilingEnabled && live.id !in floating) tileFor(live) else null) ?: b
                    ShellClient.request("resize", live.id, target.left, target.top, target.right, target.bottom)
                }, 90)
                if (done >= 1) kicks.remove(t.id) else kicks[t.id] = done + 1
            }
            svc.scheduleRefresh(200)
        }
        if (t.bounds.left >= screen.width() && !decor.owns(t.id)) {
            // Left parked off-screen by an interrupted transition: bring it back.
            ShellClient.request("resize", t.id, *rectArgs(fit(Prefs.bounds(t.pkg) ?: defaultBounds())))
            svc.scheduleRefresh(120)
            return
        }
    }

    /** False for windows parked off-screen (minimized, or mid-transition). */
    private fun onScreen(b: Rect) = b.left < screen.width() && b.right > 0 && b.top < workArea.bottom

    /** The phone's home app: background, never a managed window. */
    private val homePkg: String? by lazy {
        ctx.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo?.packageName
    }

    private fun isHome(pkg: String) = pkg == "com.miui.home" || pkg == homePkg

    /** A sane opening rectangle: fully inside the work area, and never a stale near-full-screen one. */
    private fun fit(r: Rect): Rect {
        val wa = workArea
        if (r.width() >= wa.width() * 0.95f && r.height() >= wa.height() * 0.95f) return defaultBounds()
        val w = minOf(r.width(), wa.width())
        val h = minOf(r.height(), wa.height())
        val l = r.left.coerceIn(wa.left, wa.right - w)
        val t = r.top.coerceIn(wa.top, wa.bottom - h)
        return Rect(l, t, l + w, t + h)
    }

    private fun accessibilityPackages(): List<String> = try {
        val windows = svc.windowsOnAllDisplays.get(id) ?: emptyList()
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { it.root?.packageName?.toString() }
            .filter { it != "com.miui.home" && it != ctx.packageName }.distinct()
    } catch (e: Exception) { emptyList() }

    /** Taskbar entries: pinned apps first, then other running apps. */
    private fun computeEntries(): List<BarEntry> {
        val running = if (helper) tasks.map { it.pkg }.distinct() else fallbackPkgs
        val pinned = Prefs.pinned.filter { Apps.get(ctx, it) != null }
        return (pinned + running.filter { it !in pinned }).map { pkg ->
            val t = tasks.filter { it.pkg == pkg }
            BarEntry(pkg, pkg in running, t.any { it.id == topId }, pkg in pinned)
        }
    }

    // ---- geometry ----

    private fun rectArgs(r: Rect): Array<Any> = arrayOf(r.left, r.top, r.right, r.bottom)

    /** True for maximized rectangles, which are states rather than sizes worth remembering. */
    private fun isLayout(r: Rect) = isMaximized(r)

    private fun defaultBounds(): Rect {
        val wa = workArea
        val h = (wa.height() * 0.82f).toInt()
        val w = minOf((wa.width() * 0.62f).toInt(), (h * 1.6f).toInt())
        val step = dp(36) * (launches++ % 6)
        val l = (wa.width() - w) / 2 - dp(90) + step
        val t = maxOf(wa.top, wa.top + (wa.height() - h) / 2 - dp(40) + step)
        return Rect(l, t, l + w, t + h)
    }

    /** A centred window over the work area: the opening shape for apps a rule floats. */
    private fun centerBounds(frac: Float = 0.7f): Rect {
        val wa = workArea
        val w = (wa.width() * frac).toInt()
        val h = (wa.height() * frac).toInt()
        val l = wa.left + (wa.width() - w) / 2
        val t = wa.top + (wa.height() - h) / 2
        return Rect(l, t, l + w, t + h)
    }

    /** Where a rule-floated window opens: its remembered size, or centred. */
    private fun ruleBounds(rule: AppRule): Rect =
        fit((if (rule.remember) Prefs.bounds(rule.pkg) else null) ?: centerBounds())

    private fun maxWidthPx(pkg: String): Int {
        val maxDp = Rules.resolve(pkg, Prefs.rules)?.maxWidth ?: 0
        return if (maxDp > 0) dp(maxDp) else 0
    }

    /** Predict the tile rectangle a newly launched window will receive on the active workspace. */
    private fun nextTileBounds(pkg: String): Rect? {
        if (!tilingEnabled) return null
        val kind = LayoutKind.of(Prefs.wsLayout(workspace))
        if (kind == LayoutKind.Floating) return null
        val current = layoutFrames()
        val frames = LayoutEngine.layout(
            kind, Box(deskArea.left, deskArea.top, deskArea.right, deskArea.bottom),
            current.size + 1, ratio = wsRatio[workspace] ?: Prefs.wsRatio(workspace), masterCount = 1,
            gap = if (gapsEnabled) dp(5) else 0, outerGap = if (gapsEnabled) dp(6) else 0,
            maxWidths = current.map { maxWidthPx(it.first.pkg) } + maxWidthPx(pkg),
        )
        val f = frames.lastOrNull() ?: return null
        return Rect(f.left, f.top, f.right, f.bottom)
    }

    /** Center [r] horizontally within itself if [pkg] has a max-width rule narrower than [r]. */
    private fun clampMaxWidth(r: Rect, pkg: String): Rect {
        val maxPx = maxWidthPx(pkg)
        if (maxPx <= 0 || r.width() <= maxPx) return r
        val l = r.left + (r.width() - maxPx) / 2
        return Rect(l, r.top, l + maxPx, r.bottom)
    }

    /** Where a new window of [pkg] opens, before adoption refines it. */
    private fun initialBounds(pkg: String): Rect {
        val rule = Rules.resolve(pkg, Prefs.rules)
        val r = when {
            rule?.maximize == true -> workArea
            rule?.float == FloatMode.Always -> ruleBounds(rule)
            tilingEnabled -> nextTileBounds(pkg) ?: fit(Prefs.bounds(pkg) ?: defaultBounds())
            else -> fit(Prefs.bounds(pkg) ?: defaultBounds())
        }
        return clampMaxWidth(r, pkg)
    }

    // ---- actions ----

    /** Covers the whole work area (our maximize) or the whole display (Xiaomi's own fullscreen). */
    fun isMaximized(b: Rect) = workArea.let { b.left <= 0 && b.top <= it.top && b.right >= it.right && b.bottom >= it.bottom }

    fun focusedTask(): Task? = tasks.firstOrNull { it.id == topId }

    /** The size a maximized or snapped window returns to, if it is currently in one of those states. */
    fun normalSizeFor(t: Task): Rect? {
        val b = t.bounds
        if (!isLayout(b)) return null
        return restore[t.id] ?: Prefs.bounds(t.pkg) ?: defaultBounds()
    }

    fun rememberNormal(t: Task, r: Rect) {
        if (!isLayout(r)) restore[t.id] = Rect(r)
    }

    /** Put the window there now, with no transition (used by drags, which draw their own). */
    fun applyBounds(t: Task, r: Rect) {
        val target = if (t.id == fullscreenId) r else clampMaxWidth(r, t.pkg)
        minimized.remove(t.id)
        if (!isLayout(target) && onScreen(target) && target.top >= workArea.top) Prefs.saveBounds(t.pkg, target)
        Prefs.setMaximized(t.pkg, isMaximized(target))
        ShellClient.request("resize", t.id, *rectArgs(target))
        if (t.id != topId) ShellClient.request("focus", t.id)
        svc.scheduleRefresh(60)
    }

    fun launch(pkg: String) {
        hideMenu()
        revealDock(false)
        tasks.firstOrNull { it.pkg == pkg }?.let { activate(it); return }
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opts = ActivityOptions.makeBasic()
        opts.launchDisplayId = id
        opts.launchBounds = initialBounds(pkg)
        try {
            // Ask for multi-window mode up front so the window does not flash in Xiaomi's phone-shaped frame first.
            val bundle = opts.toBundle().apply { putInt("android.activity.windowingMode", MODE_WINDOW) }
            svc.startActivity(intent, bundle)
        } catch (e: Exception) {
            android.util.Log.w("HyperDesk", "launch $pkg failed", e)
        }
        svc.scheduleRefresh(150)
    }

    /** Taskbar click: open the app, bring it forward, step through its windows, or minimize it if it is already in front. */
    fun onBarClick(pkg: String) {
        val mine = tasks.filter { it.pkg == pkg }
        val top = mine.firstOrNull { it.id == topId }
        when {
            mine.isEmpty() -> launch(pkg)
            top == null -> activate(mine.minByOrNull { zOrder.indexOf(it.id) } ?: mine.first())
            mine.size > 1 -> activate(mine[(mine.indexOf(top) + 1) % mine.size])
            else -> minimize(top)
        }
    }

    fun activate(t: Task) {
        revealDock(false)
        if (workspaceOf(t) != workspace) switchWorkspace(workspaceOf(t))
        // A tab clicked in the taskbar, dock or overview becomes its group's shown tab.
        groupOf[t.id]?.let { g -> groupActive[g] = t.id; syncGroupVisibility(g) }
        wsParked.remove(t.id)
        savedWs.remove(t.id)
        minimized.remove(t.id)?.let { ShellClient.request("resize", t.id, *rectArgs(fit(it))) }
        ShellClient.request("focus", t.id)
        svc.scheduleRefresh(60)
        requestLayout()
    }

    fun minimize(t: Task) {
        if (t.id in minimized) return
        val b = t.bounds
        val toward = Rect(b.centerX() - dp(60), deskArea.bottom - dp(8), b.centerX() + dp(60), deskArea.bottom + dp(40))
        decor.vanish(t, toward) {
            minimized[t.id] = Rect(b)
            val y = screen.height() + dp(200)
            ShellClient.request("resize", t.id, b.left, y, b.right, y + b.height())
            tasks.firstOrNull { it.id != t.id && it.id !in minimized && it.id !in groupHidden && it.visible }?.let { ShellClient.request("focus", it.id) }
            svc.scheduleRefresh(60)
            requestLayout()
        }
    }

    fun close(t: Task) {
        decor.vanish(t, null) {
            ShellClient.request("close", t.id)
            forgetGroupMember(t.id)
            svc.scheduleRefresh(80)
        }
    }

    private fun place(t: Task, r: Rect) {
        val target = clampMaxWidth(r, t.pkg)
        if (t.id in minimized) applyBounds(t, target) else decor.animateTo(t, target)
    }

    fun toggleMaximize(t: Task) {
        if (tilingEnabled && t.id !in floating) {
            if (maximizedId == t.id) {
                maximizedId = -1
                layoutNow()
            } else {
                maximizedId = t.id
                place(t, deskArea)
            }
            return
        }
        if (isMaximized(t.bounds)) {
            place(t, restore.remove(t.id) ?: Prefs.bounds(t.pkg) ?: defaultBounds())
        } else {
            rememberNormal(t, t.bounds)
            place(t, workArea)
        }
    }

    fun restoreSize(t: Task) = place(t, restore.remove(t.id) ?: Prefs.bounds(t.pkg) ?: defaultBounds())

    // ---- the phone screen ----
    //
    // The phone's display is not a workspace: a window sent there leaves this desk's model, and one
    // pulled back is adopted like a new window. The picker is the menu itself, so it works from keys.

    /** Phone windows listed by the bring-back picker. */
    private var phoneTasks by mutableStateOf(listOf<Task>())
    private var phonePicker by mutableStateOf(false)
    /** A task just pulled back: focus it once it appears on this display. */
    private var pullTarget = -1
    /** Tasks on their way to the phone, hidden from the monitor's list until the helper settles. */
    private val inTransit = HashMap<Int, Long>()

    private fun transiting(id: Int): Boolean {
        val at = inTransit[id] ?: return false
        if (android.os.SystemClock.uptimeMillis() - at > 3000) { inTransit.remove(id); return false }
        return true
    }

    private fun phoneLabel(t: Task): String = Apps.get(ctx, t.pkg)?.label ?: t.pkg

    /** List the phone's app windows in the menu and bring the chosen one back. */
    fun openPhonePicker() {
        if (!helper) { toast("The window helper is offline"); return }
        ShellClient.tasks(Display.DEFAULT_DISPLAY) { list ->
            if (list == null) { toast("The window helper is offline"); return@tasks }
            val usable = list.filter { it.pkg.isNotEmpty() && !isHome(it.pkg) && it.pkg != ctx.packageName }
            if (usable.isEmpty()) { toast("No app windows on the phone"); return@tasks }
            // After showMenu(): it starts by hiding every menu, which clears the picker.
            showMenu()
            phoneTasks = usable
            phonePicker = true
            menuIndex = menuSelectable().firstOrNull() ?: 0
        }
    }

    private fun phoneRows(): List<MenuRow> {
        val counts = phoneTasks.groupingBy { it.pkg }.eachCount()
        val seen = HashMap<String, Int>()
        val rows = ArrayList<MenuRow>()
        rows += MenuRow("Phone windows", header = true)
        for (t in phoneTasks) {
            val app = phoneLabel(t)
            val n = (seen[t.pkg] ?: 0) + 1
            seen[t.pkg] = n
            rows += MenuRow("Bring ${if ((counts[t.pkg] ?: 1) > 1) "$app $n" else app} to the monitor") { bringToMonitor(t) }
        }
        return rows
    }

    fun bringToMonitor(t: Task) {
        hideMenu()
        if (!helper) { toast("The window helper is offline"); return }
        pullTarget = t.id
        ui.postDelayed({ if (pullTarget == t.id) pullTarget = -1 }, 6000)
        ShellClient.request("move", t.id, id) { r ->
            if (r == null) {
                pullTarget = -1
                toast("Could not bring the window back")
            } else {
                toast("${phoneLabel(t)} is back on the monitor")
                svc.scheduleRefresh(250)
            }
        }
    }

    /**
     * Take a window out of this desk's own model before the helper moves it to another display:
     * full screen and scratchpad are desk states, a group loses a member, and a parked window must
     * be put back on screen first or it lands off screen on the other display too.
     */
    private fun detachForMove(t: Task) {
        if (t.id == fullscreenId) exitFullscreen()
        if (t.id == maximizedId) maximizedId = -1
        if (t.id == scratchpadId) scratchpadId = -1
        forgetGroupMember(t.id)
        wsOf.remove(t.id)?.let { ws -> wsOrder[ws]?.remove(t.id) }
        floating.remove(t.id)
        savedFloat.remove(t.id)
        restore.remove(t.id)
        minimized.remove(t.id)?.let { r -> ShellClient.request("resize", t.id, *rectArgs(r)) }
        if (wsParked.remove(t.id)) savedWs.remove(t.id)?.let { r -> ShellClient.request("resize", t.id, *rectArgs(r)) }
    }

    fun moveToPhone(t: Task) {
        if (!helper) { toast("The window helper is offline"); return }
        detachForMove(t)
        inTransit[t.id] = android.os.SystemClock.uptimeMillis()
        layoutNow()
        updateDock()
        updateDesktop()
        ShellClient.request("move", t.id, Display.DEFAULT_DISPLAY) { r ->
            if (r == null) {
                inTransit.remove(t.id)
                toast("Could not move the window to the phone")
                svc.scheduleRefresh(80)
            } else {
                // The task leaves the monitor's list: keep it out of the model until the system settles.
                ui.postDelayed({ inTransit.remove(t.id) }, 3000)
                toast("Sent to the phone screen")
                svc.scheduleRefresh(150)
            }
        }
    }

    // ---- displays ----
    //
    // The helper reports every display the system knows; this desk manages exactly one of them.
    // Workspaces belong to the desk, not to a display (Prefs keys carry no display), so there is
    // no "move workspace to display" - docs/DESKTOP.md 11.4 describes it as a later phase.
    // Extended displays are the only move targets: a mirrored display shows the phone's content
    // and would swallow a window, and the phone is never a workspace.

    /** True when the desk runs on its own display while the monitor mirrors the phone (the Android 17 bridge). */
    val bridged get() = captureId != display.displayId

    /** The helper's display inventory from the last query, for the bar and the debug hook. */
    var displays by mutableStateOf(listOf<DisplayEntry>())
        private set

    /** Rotates across presses so [moveToNextDisplay] really cycles through the live targets. */
    private var displayCursor = 0

    fun refreshDisplays(cb: ((List<DisplayEntry>?) -> Unit)? = null) {
        ShellClient.displays { list ->
            if (list != null) displays = list
            cb?.invoke(list)
        }
    }

    /** External displays that can take a window: switched on, non-private, not this desk's. */
    private fun moveTargets(list: List<DisplayEntry>): List<DisplayEntry> = list
        .filter { it.id != Display.DEFAULT_DISPLAY && it.id != id && it.id != captureId }
        .filter { (it.flags and Display.FLAG_PRIVATE) == 0 && it.state == Display.STATE_ON }
        .sortedBy { it.id }

    private fun displayLabel(d: DisplayEntry) = d.name.ifEmpty { "display ${d.id}" }

    /**
     * Move the focused window to the next (or previous) external display, wrapping. The list is
     * asked again right before the move: a display unplugged since the last refresh is simply
     * absent, and one unplugged a moment later makes the helper's move fail into a toast.
     */
    fun moveToNextDisplay(step: Int = 1) {
        val t = focusedTask() ?: return
        if (!helper) { toast("The window helper is offline"); return }
        ShellClient.displays { list ->
            if (stopped) return@displays
            if (list == null) { toast("The window helper is offline"); return@displays }
            val targets = moveTargets(list)
            if (targets.isEmpty()) {
                val others = list.filter { it.id != Display.DEFAULT_DISPLAY && it.id != id }
                toast(if (others.isNotEmpty()) "No extended display to move to" else "Only one display")
                return@displays
            }
            val target = targets[displayCursor.mod(targets.size)]
            displayCursor = (displayCursor + step).mod(targets.size)
            sendToDisplay(t, target)
        }
    }

    /** Debug hook: move the focused window to one display id, checked against the live list. */
    private fun moveToDisplay(displayId: Int?) {
        if (displayId == null) { toast("display <id>"); return }
        val t = focusedTask() ?: return
        if (!helper) { toast("The window helper is offline"); return }
        ShellClient.displays { list ->
            if (stopped || list == null) return@displays
            val target = list.firstOrNull { it.id == displayId && it.id != Display.DEFAULT_DISPLAY && it.id != id }
            if (target == null) { toast("No display $displayId"); return@displays }
            sendToDisplay(t, target)
        }
    }

    /** Move [t] to [target], keeping it out of this desk's model until the system settles. */
    private fun sendToDisplay(t: Task, target: DisplayEntry) {
        val live = tasks.firstOrNull { it.id == t.id } ?: return
        detachForMove(live)
        inTransit[live.id] = android.os.SystemClock.uptimeMillis()
        layoutNow()
        updateDock()
        updateDesktop()
        ShellClient.request("move", live.id, target.id) { r ->
            if (r == null) {
                inTransit.remove(live.id)
                if (!stopped) toast("Could not move the window to ${displayLabel(target)}")
                svc.scheduleRefresh(80)
            } else {
                ui.postDelayed({ inTransit.remove(live.id) }, 3000)
                if (!stopped) toast("Sent to ${displayLabel(target)}")
                svc.scheduleRefresh(150)
            }
        }
    }

    fun showDesktop() {
        hideMenu(); hideQuick(); hideHelp(); hideThemePicker(); hideClipboard(); hideOverview(); dismissPopup(); hideTip()
        if (fullscreenId != -1) exitFullscreen()
        val here = tasks.filter { workspaceOf(it) == workspace && it.id !in wsParked && it.id !in groupHidden }
        val open = here.filter { it.id !in minimized }
        if (open.isEmpty()) {
            here.forEach(::activate)
            if (here.isNotEmpty()) showOsd("Restored windows")
        } else {
            open.forEach(::minimize)
            showOsd("Desktop")
        }
    }

    fun navigateBack() {
        when {
            quakeOpen -> hideQuake()
            switcherOpen -> switchCancel()
            pickerOpen -> closePicker()
            regionOpen -> closeRegion()
            overviewOpen -> hideOverview()
            helpOpen -> hideHelp()
            menuOpen -> if (!menuBack()) hideMenu()
            appsOpen -> hideMenu()
            quickOpen -> hideQuick()
            themeOpen -> hideThemePicker()
            clipboardOpen -> hideClipboard()
            else -> sendKey(KeyEvent.KEYCODE_BACK)
        }
    }

    fun back() = navigateBack()

    fun togglePin(pkg: String) {
        val p = Prefs.pinned
        Prefs.pinned = if (pkg in p) p - pkg else p + pkg
        entries = computeEntries()
    }

    /** Drag-to-reorder in the dock: [order] is the visible pinned apps in their new order. */
    fun reorderPinned(order: List<String>) {
        val p = Prefs.pinned
        var i = 0
        val merged = p.map { if (it in order && i < order.size) order[i++] else it }
        if (merged == p) return
        Prefs.pinned = merged
        entries = computeEntries()
    }
}

data class BarEntry(val pkg: String, val running: Boolean, val focused: Boolean, val pinned: Boolean)

/** `#RRGGBB` for an ARGB colour int. */
fun colourHex(c: Int) = String.format(java.util.Locale.US, "#%06X", c and 0xFFFFFF)

class MenuItem(val label: String, val danger: Boolean = false, val action: () -> Unit)

/** One line in the Quake console; [kind] picks its colour. */
class QuakeLine(val text: String, val kind: QuakeKind = QuakeKind.Output)

enum class QuakeKind { Input, Output, Error }
