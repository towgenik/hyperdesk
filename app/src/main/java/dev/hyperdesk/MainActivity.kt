package dev.hyperdesk

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.Display
import android.view.KeyEvent
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hyperdesk.shell.ShellClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt

object Sys {
    private val FLAGS = listOf("force_desktop_mode_on_external_displays", "enable_freeform_support", "force_resizable_activities")
    private const val SERVICE = "dev.hyperdesk/dev.hyperdesk.DeskService"

    fun canWrite(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun flagsOn(ctx: Context) = FLAGS.all { Settings.Global.getInt(ctx.contentResolver, it, 0) == 1 }

    fun enableFlags(ctx: Context) = FLAGS.forEach { Settings.Global.putInt(ctx.contentResolver, it, 1) }

    fun serviceOn(ctx: Context) =
        (Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(':').any { it.startsWith("dev.hyperdesk/") }

    fun enableService(ctx: Context) {
        val cr = ctx.contentResolver
        val cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, if (cur.isEmpty()) SERVICE else "$cur:$SERVICE")
        Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
    }

    fun disableService(ctx: Context) {
        val cr = ctx.contentResolver
        val others = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(':').filter { it.isNotEmpty() && !it.startsWith("dev.hyperdesk/") }.joinToString(":")
        Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others)
        if (others.isEmpty()) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
    }

    /**
     * HyperOS kills the app when it is swiped away from recents (or by "clear all"), and Android then lists the
     * taskbar service as crashed without starting it again. If the service is switched on but not running,
     * switch it off and on, which makes the system bind it afresh.
     */
    fun ensureServiceBound(ctx: Context) {
        val app = ctx.applicationContext
        if (!canWrite(app) || !serviceOn(app) || DeskService.instance != null) return
        val cr = app.contentResolver
        val others = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(':').filter { it.isNotEmpty() && !it.startsWith("dev.hyperdesk/") }.joinToString(":")
        Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, if (others.isEmpty()) SERVICE else "$others:$SERVICE")
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }, 700)
    }

    fun applyHideDevOptions(ctx: Context, enable: Boolean, syncBoot: Boolean = true): Boolean {
        val cr = ctx.contentResolver
        return try {
            if (enable) {
                Settings.Global.putInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
                Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            } else {
                Settings.Global.putInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
            }
            if (syncBoot) BootReceiver.syncEnabled(ctx, enable)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun openDevOptions(ctx: Context) {
        if (Prefs.hideDevOptions && canWrite(ctx)) {
            try { Settings.Global.putInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1) } catch (_: Throwable) {}
        }
        open(ctx, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
    }

    fun openWirelessDebugging(ctx: Context) {
        if (Prefs.hideDevOptions && canWrite(ctx)) {
            try { Settings.Global.putInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1) } catch (_: Throwable) {}
        }
        val brand = Build.BRAND.lowercase()
        val highlighted = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (brand in setOf("xiaomi", "redmi", "poco")) {
            try {
                ctx.startActivity(highlighted)
                return
            } catch (_: Exception) {
            }
            open(ctx, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            return
        }
        val qsTile = Intent(TileService.ACTION_QS_TILE_PREFERENCES)
            .setPackage("com.android.settings")
            .putExtra(
                Intent.EXTRA_COMPONENT_NAME,
                ComponentName("com.android.settings", "com.android.settings.development.qstile.DevelopmentTiles\$WirelessDebugging"),
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(qsTile)
        } catch (_: Exception) {
            try {
                ctx.startActivity(highlighted)
            } catch (_: Exception) {
                open(ctx, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            }
        }
    }

    fun openNotificationSettings(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
        }
    }

    fun devOptionsState(ctx: Context) =
        debugSwitchState(ctx, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED)

    fun devOptionsOn(ctx: Context) = devOptionsState(ctx) != DebugSwitchState.OFF

    fun wifiConnected(ctx: Context): Boolean {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
    }

    fun open(ctx: Context, action: String) {
        try { ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }

    fun monitor(ctx: Context): Display? = ctx.getSystemService(DisplayManager::class.java).displays
        .firstOrNull { it.displayId != 0 && it.flags and Display.FLAG_PRESENTATION != 0 }
}

class MainActivity : ComponentActivity() {
    private var showGuide by mutableStateOf(false)
    private var guideStartReady by mutableStateOf(false)
    private var showKeys by mutableStateOf(false)
    private var showPair by mutableStateOf(false)
    private val askPairingPermissions = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        // Start the service and open Wireless debugging either way; if notifications are denied, the UI points to notification settings.
        PairingService.start(this)
        Sys.openWirelessDebugging(this)
    }

    /** Start pairing: pops up a heads-up notification where the 6-digit code is typed directly over the system pairing dialog. */
    private fun startPairing() {
        val needed = listOfNotNull(
            Manifest.permission.POST_NOTIFICATIONS,
            localNetworkPermission(),
        ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) {
            PairingService.start(this)
            Sys.openWirelessDebugging(this)
        } else {
            askPairingPermissions.launch(needed.toTypedArray())
        }
    }
    private var onPhotoPicked: (() -> Unit)? = null
    private val pickPhoto = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { input -> Wallpaper.photo.outputStream().use { input.copyTo(it) } }
                Prefs.wallpaper = -1
                DeskService.instance?.desk?.decor?.reloadWallpaper()
                onPhotoPicked?.invoke()
            } catch (_: Exception) {
            }
        }
    }

    /** Bumped after an import so the settings rows re-read [Prefs]. */
    private var configVersion by mutableStateOf(0)
    private var configStatus by mutableStateOf("")
    private var foreground by mutableStateOf(false)
    private val exportConfig = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        configStatus = try {
            val text = Config.encode(ConfigStore.read(photo = true))
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                ?: throw IllegalStateException("the file could not be opened")
            "Exported."
        } catch (e: Exception) {
            "Export failed: ${e.message}"
        }
    }
    private val importConfig = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        configStatus = try {
            val text = contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() }
                ?: throw IllegalStateException("the file could not be opened")
            ConfigStore.apply(this, Config.decode(text, ConfigStore.read()))
            applySystemBars()
            configVersion++
            "Imported."
        } catch (e: Exception) {
            "Import failed: ${e.message}"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        C.apply(this)
        AppIcon.sync(this)
        window.decorView.postDelayed({ Sys.ensureServiceBound(this) }, 2500)
        val forceGuide = intent.getBooleanExtra("guide", false)
        guideStartReady = intent.getBooleanExtra("guide_ready", false)
        // Someone who already has everything working does not need the guide.
        if (!forceGuide && !Prefs.onboarded && Sys.canWrite(this) && Sys.flagsOn(this) && Sys.serviceOn(this) && ShellClient.connected) Prefs.onboarded = true
        // Installs from before pairing was recorded: find out quietly whether we are already paired.
        if (!Prefs.paired) Adb.probe(this)
        showGuide = !Prefs.onboarded || forceGuide
        setContent {
            DeskTheme {
                LaunchedEffect(C.dark) { applySystemBars() }
                val watchPairing = foreground && !ShellClient.connected && (!Prefs.paired || showGuide || showPair)
                DisposableEffect(watchPairing) {
                    if (watchPairing) Adb.watchPairingPort(this@MainActivity)
                    onDispose { if (watchPairing) Adb.stopWatching(this@MainActivity) }
                }
                when {
                    showGuide -> SetupGuide()
                    showKeys -> KeymapScreen()
                    else -> SettingsScreen()
                }
            }
        }
        applySystemBars()
    }

    /** Status and navigation bar icons must contrast with the app background. */
    private fun applySystemBars() {
        val light = !C.dark
        window.insetsController?.setSystemBarsAppearance(
            (if (light) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0) or
                (if (light) WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0),
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("guide", false)) {
            guideStartReady = intent.getBooleanExtra("guide_ready", false)
            showGuide = true
        }
    }

    override fun onStart() {
        super.onStart()
        foreground = true
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.hideDevOptions && Sys.canWrite(this)) {
            Sys.applyHideDevOptions(this, enable = true, syncBoot = false)
        }
    }

    override fun onStop() {
        foreground = false
        super.onStop()
    }

    @Composable
    private fun SettingsScreen() {
        var flags by remember { mutableStateOf(Sys.flagsOn(this)) }
        var service by remember { mutableStateOf(Sys.serviceOn(this)) }
        var helper by remember { mutableStateOf(ShellClient.connected) }
        var running by remember { mutableStateOf(DeskService.instance != null) }
        var monitor by remember { mutableStateOf<String?>(null) }
        var autoMouse by remember(configVersion) { mutableStateOf(Prefs.autoMouse) }
        var panelOff by remember(configVersion) { mutableStateOf(Prefs.panelOff) }
        var wallpaper by remember(configVersion) { mutableStateOf(Prefs.wallpaper) }
        var iconMode by remember(configVersion) { mutableStateOf(Prefs.iconMode) }
        var themeId by remember(configVersion) { mutableStateOf(Prefs.themeName) }
        var tiling by remember(configVersion) { mutableStateOf(Prefs.tiling) }
        var reduceMotion by remember(configVersion) { mutableStateOf(Prefs.reduceMotion) }
        var dockMode by remember(configVersion) { mutableStateOf(Prefs.dockMode) }
        var barEdge by remember(configVersion) { mutableStateOf(Prefs.barEdge) }
        var scale by remember(configVersion) { mutableStateOf(Prefs.scale) }
        var dockDnd by remember(configVersion) { mutableStateOf(Prefs.dockDnd) }
        var photoVersion by remember { mutableStateOf(0) }
        onPhotoPicked = { wallpaper = -1; photoVersion++ }
        val photoPreview = remember(photoVersion, configVersion, C.dark) { if (Wallpaper.photo.exists()) Wallpaper.render(480, 200, -1).asImageBitmap() else null }
        var autoTouchpad by remember(configVersion) { mutableStateOf(Prefs.autoTouchpad) }
        var touchpadSensitivity by remember(configVersion) { mutableStateOf(Prefs.touchpadSensitivity) }
        var touchpadScrollSpeed by remember(configVersion) { mutableStateOf(Prefs.touchpadScrollSpeed) }
        var touchpadAccel by remember(configVersion) { mutableStateOf(Prefs.touchpadAccel) }
        var touchpadNaturalScroll by remember(configVersion) { mutableStateOf(Prefs.touchpadNaturalScroll) }
        var touchpadInertia by remember(configVersion) { mutableStateOf(Prefs.touchpadInertia) }
        var touchpadTapClick by remember(configVersion) { mutableStateOf(Prefs.touchpadTapClick) }
        var touchpadThreeFingerDrag by remember(configVersion) { mutableStateOf(Prefs.touchpadThreeFingerDrag) }
        var touchpadHaptics by remember(configVersion) { mutableStateOf(Prefs.touchpadHaptics) }
        var touchpadDefaultOled by remember(configVersion) { mutableStateOf(Prefs.touchpadDefaultOled) }
        var touchpadDimBrightness by remember(configVersion) { mutableStateOf(Prefs.touchpadDimBrightness) }
        var touchpadIdleBlackout by remember(configVersion) { mutableStateOf(Prefs.touchpadIdleBlackout) }
        var touchpadTouchGlow by remember(configVersion) { mutableStateOf(Prefs.touchpadTouchGlow) }
        var touchpadKeepAwake by remember(configVersion) { mutableStateOf(Prefs.touchpadKeepAwake) }
        var touchpadPinchZoom by remember(configVersion) { mutableStateOf(Prefs.touchpadPinchZoom) }
        var touchpadEdgeSwipes by remember(configVersion) { mutableStateOf(Prefs.touchpadEdgeSwipes) }
        var autoKeyboard by remember(configVersion) { mutableStateOf(Prefs.autoKeyboard) }
        var notifications by remember(configVersion) { mutableStateOf(Prefs.notifications) }
        var userRules by remember(configVersion) { mutableStateOf(Prefs.rules) }
        var ruleEdit by remember { mutableStateOf<String?>(null) }
        var rulePick by remember { mutableStateOf(false) }
        var ruleQuery by remember { mutableStateOf("") }
        var installed by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        var code by remember { mutableStateOf("") }
        var port by remember { mutableStateOf("") }
        var hideDevOptions by remember(configVersion) { mutableStateOf(Prefs.hideDevOptions) }
        val canWrite = Sys.canWrite(this)

        LaunchedEffect(foreground) {
            if (!foreground) return@LaunchedEffect
            while (true) {
                flags = Sys.flagsOn(this@MainActivity)
                service = Sys.serviceOn(this@MainActivity)
                monitor = Sys.monitor(this@MainActivity)?.let { d -> "${d.name} · ${d.mode.physicalWidth}×${d.mode.physicalHeight}" }
                helper = ShellClient.connected
                running = DeskService.instance != null
                delay(2500)
            }
        }
        // Android picks a new pairing port every time its pairing dialog opens; pre-fill it for manual fallback.
        LaunchedEffect(Adb.pairingPort) { if (Adb.pairingPort > 0) port = Adb.pairingPort.toString() }
        LaunchedEffect(rulePick) {
            if (!rulePick || installed.isNotEmpty()) return@LaunchedEffect
            installed = withContext(Dispatchers.IO) {
                val pm = packageManager
                pm.getInstalledApplications(0)
                    .filter { it.packageName != packageName }
                    .map { it.packageName to pm.getApplicationLabel(it).toString() }
                    .sortedBy { it.second.lowercase() }
            }
        }

        Box(Modifier.fillMaxSize().background(C.bg).systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label("HyperDesk", 22.sp, C.text, FontWeight.Bold, mono = true)
                        Label("A desktop on your external monitor", 12.sp, C.dim)
                    }
                    Pill("Setup guide") { guideStartReady = false; showGuide = true }
                    Spacer(Modifier.width(8.dp))
                    val ready = monitor != null && flags && service && running && helper
                    Box(
                        Modifier.background(if (ready) C.code else C.field)
                            .border(1.dp, if (ready) C.ok else C.stroke)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) { Label(if (ready) "Running" else if (monitor == null) "No monitor" else "Setup needed", 11.sp, if (ready) C.ok else C.dim, FontWeight.Medium, mono = true) }
                }

                Card("Status") {
                    StatusRow("Monitor", monitor ?: "Not connected", monitor != null)
                    StatusRow("Desktop mode", if (flags) "On" else "Off", flags) {
                        if (!flags && canWrite) Pill("Turn on", accent = true) { Sys.enableFlags(this@MainActivity); flags = Sys.flagsOn(this@MainActivity) }
                    }
                    // "On" in Android's settings is not the same as actually running: check the live service too.
                    val live = service && running
                    StatusRow("Desktop service", if (live) "Running" else if (service) "Switched on but not running" else "Off", live) {
                        if (!live) Pill(if (service && canWrite) "Restart" else if (canWrite) "Turn on" else "Open settings", accent = true) {
                            when {
                                service && canWrite -> Sys.ensureServiceBound(this@MainActivity)
                                canWrite -> Sys.enableService(this@MainActivity)
                                else -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        }
                    }
                    val helperLabel = when {
                        helper && Adb.transport != AdbTransport.NONE -> "Connected · ${Adb.transport.label}"
                        helper -> "Connected"
                        Adb.working -> "Starting…"
                        else -> "Not running"
                    }
                    StatusRow("Window helper", helperLabel, helper) {
                        if (!helper && !Adb.working) Pill("Start", accent = true) { Adb.start(this@MainActivity) }
                    }
                    if (ShizukuBridge.available) {
                        val shizukuGranted = ShizukuBridge.granted
                        StatusRow(
                            "Shizuku",
                            if (shizukuGranted) "Ready (uid ${ShizukuBridge.uid})" else "Permission needed",
                            shizukuGranted,
                        ) {
                            if (!shizukuGranted) {
                                Pill("Authorize", accent = true) {
                                    ShizukuBridge.requestPermission { ok ->
                                        if (ok && !ShellClient.connected) Adb.start(this@MainActivity)
                                    }
                                }
                            }
                        }
                    }
                    if (!helper) {
                        Label(
                            "The helper moves, resizes and closes windows and keeps the mouse on the monitor. HyperDesk starts it through " +
                                "Shizuku or the phone's own Wireless debugging, so no computer is needed.",
                            13.sp, C.dim, maxLines = 5,
                        )
                    }
                    if (Adb.status.isNotEmpty() && !helper) Label(Adb.status, 13.sp, C.accent, maxLines = 4)
                    if (!helper) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Pill(
                                if (PairingService.running) "Open Wireless debugging" else "Pair with Wireless debugging",
                                accent = !Prefs.paired && !ShizukuBridge.ready,
                            ) { startPairing() }
                            if (PairingService.running) {
                                Pill("Stop") { PairingService.stop(this@MainActivity) }
                            }
                        }
                        if (PairingService.running) {
                            Label("Searching for pairing dialog… Tap “Pair device with pairing code” and type the 6 digits in the popup notification.", 12.sp, C.dim, maxLines = 3)
                        }
                        if (!PairingService.notificationsEnabled(this@MainActivity)) {
                            Label("Notifications are off — enable them so the pairing prompt can pop up over Wireless debugging.", 12.sp, C.accent, maxLines = 3)
                            Pill("Enable notifications") { Sys.openNotificationSettings(this@MainActivity) }
                        }
                        HoverBox(Modifier.height(30.dp), onClick = { showPair = !showPair }) {
                            Label(if (showPair) "Hide manual entry" else "Type code manually", 12.sp, C.dim, modifier = Modifier.padding(horizontal = 6.dp))
                        }
                    }
                    if (!helper && showPair) {
                        Column(
                            Modifier.fillMaxWidth().background(C.code).border(1.dp, C.stroke).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Label("Manual pairing", 14.sp, C.text, FontWeight.Medium)
                            Label(
                                "1. Open Wireless debugging → Pair device with pairing code (keep the dialog visible).\n" +
                                    "2. Type the six-digit code here. The port fills in by itself.",
                                13.sp, C.dim, maxLines = 5,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Field(code, "Pairing code", Modifier.weight(1f)) { code = it.filter(Char::isDigit).take(6) }
                                Field(port, "Port", Modifier.width(110.dp)) { port = it.filter(Char::isDigit).take(5) }
                                Pill("Pair", accent = code.length == 6 && port.isNotEmpty()) {
                                    val p = port.toIntOrNull()
                                    if (code.length == 6 && p != null) Adb.pair(this@MainActivity, p, code, Adb.pairingHost)
                                }
                            }
                            Pill("Open Wireless debugging") { Sys.openWirelessDebugging(this@MainActivity) }
                        }
                    }
                    val incomplete = !canWrite || !flags || !(service && running) || !helper
                    if (incomplete && (Prefs.paired || ShizukuBridge.ready) && !Adb.working) {
                        Pill("Finish setup", accent = true) { Adb.provision(this@MainActivity) }
                    } else if (!canWrite && !Prefs.paired && !ShizukuBridge.ready) {
                        Label("HyperDesk has not been set up yet. The setup guide gets you running in under a minute, without a computer.", 13.sp, C.dim, maxLines = 3)
                        Pill("Open setup guide", accent = true) { guideStartReady = false; showGuide = true }
                    }
                }

                Card("Display") {
                    Label("Interface size on the monitor", 15.sp, C.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (v in listOf(85, 100, 115, 130, 150)) {
                            Pill("$v%", accent = scale == v) {
                                scale = v
                                Prefs.scale = v
                                DeskService.instance?.desk?.applyScale()
                            }
                        }
                    }
                    Label("Larger sizes make text and controls bigger in every app on the monitor. Needs the window helper.", 13.sp, C.dim, maxLines = 3)
                    Toggle("Tiling windows", "Arrange windows to fill the monitor instead of letting them overlap. Super+T floats one, Super+L cycles layouts.", tiling) {
                        tiling = it
                        Prefs.tiling = it
                        DeskService.instance?.desk?.setTiling(it)
                    }
                    Toggle("Reduce motion", "No window animations on the monitor: new windows and maximize or minimize changes appear at once.", reduceMotion) {
                        reduceMotion = it
                        Prefs.reduceMotion = it
                    }
                    Label("Dock", 15.sp, C.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((i, name) in listOf("Auto-hide", "Always", "Off").withIndex()) {
                            Pill(name, accent = dockMode == i) {
                                dockMode = i
                                Prefs.dockMode = i
                                DeskService.instance?.desk?.applyDockMode(i)
                            }
                        }
                    }
                    Label(
                        "The bar at the bottom of the monitor with the apps button, pinned and running apps. Auto-hide " +
                            "leaves it out while the workspace has windows; the bottom edge brings it back. Super+Shift+D cycles it.",
                        13.sp, C.dim, maxLines = 4,
                    )
                    Label("Bar", 15.sp, C.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (edge in BarEdge.entries) {
                            Pill(if (edge == BarEdge.TOP) "Top" else "Bottom", accent = barEdge == edge) {
                                barEdge = edge
                                Prefs.barEdge = edge
                                DeskService.instance?.desk?.applyBarEdge(edge)
                            }
                        }
                    }
                    Pill("Reset bar widget order") {
                        Prefs.barOrder = ""
                        DeskService.instance?.desk?.resetBarOrder()
                    }
                    Label(
                        "The bar can sit at the top or the bottom of the monitor and the desktop area follows it. " +
                            "Drag a widget on the bar to reorder it within its section; reset puts the default order back.",
                        13.sp, C.dim, maxLines = 4,
                    )
                }

                Card("Window rules") {
                    Label(
                        "How an app's windows open. A rule sets only the first state: once a window is open, moving, resizing or tiling it wins.",
                        13.sp, C.dim, maxLines = 3,
                    )
                    val pkgs = (userRules.map { it.pkg } + Rules.shipped.map { it.pkg }).distinct()
                    for (pkg in pkgs) {
                        val rule = Rules.resolve(pkg, userRules) ?: continue
                        val mine = userRules.any { it.pkg == pkg }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Label(Apps.get(this@MainActivity, pkg)?.label ?: pkg, 15.sp, C.text)
                                Label(Rules.summary(rule) + if (mine) "" else " · default", 13.sp, C.dim)
                            }
                            Spacer(Modifier.width(10.dp))
                            Pill(if (mine) "Edit" else "Override") { ruleEdit = pkg }
                            if (mine) {
                                Spacer(Modifier.width(8.dp))
                                Pill("Delete") {
                                    userRules = Rules.remove(userRules, pkg)
                                    Prefs.rules = userRules
                                    if (ruleEdit == pkg) ruleEdit = null
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(if (rulePick) "Done adding" else "Add app") { rulePick = !rulePick; ruleQuery = "" }
                        if (userRules.isNotEmpty()) Pill("Reset to defaults") {
                            userRules = emptyList()
                            Prefs.rules = userRules
                            ruleEdit = null
                        }
                    }
                    if (rulePick) {
                        Column(
                            Modifier.fillMaxWidth().background(C.code).border(1.dp, C.stroke).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.fillMaxWidth().background(C.field).border(1.dp, C.stroke).padding(horizontal = 10.dp, vertical = 9.dp)) {
                                if (ruleQuery.isEmpty()) Label("Search apps", 13.sp, C.dim, mono = true)
                                BasicTextField(
                                    ruleQuery, { ruleQuery = it }, Modifier.fillMaxWidth(), singleLine = true,
                                    textStyle = TextStyle(color = C.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace), cursorBrush = SolidColor(C.accent),
                                )
                            }
                            val hits = installed.filter {
                                ruleQuery.isBlank() || it.second.contains(ruleQuery, true) || it.first.contains(ruleQuery, true)
                            }
                            if (hits.isEmpty()) Label(if (installed.isEmpty()) "Reading the app list…" else "No app matches", 13.sp, C.dim)
                            for ((pkg, name) in hits.take(10)) {
                                HoverBox(Modifier.fillMaxWidth(), onClick = { rulePick = false; ruleQuery = ""; ruleEdit = pkg }) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) { Label(name, 14.sp, C.text) }
                                }
                            }
                            if (hits.size > 10) Label("${hits.size - 10} more: keep typing", 12.sp, C.dim)
                        }
                    }
                    ruleEdit?.let { pkg ->
                        RuleEditor(
                            pkg, Rules.resolve(pkg, userRules) ?: AppRule(pkg),
                            hasRule = userRules.any { it.pkg == pkg },
                            onSave = { r ->
                                userRules = Rules.put(userRules, r)
                                Prefs.rules = userRules
                                ruleEdit = null
                            },
                            onDelete = {
                                userRules = Rules.remove(userRules, pkg)
                                Prefs.rules = userRules
                                ruleEdit = null
                            },
                            onClose = { ruleEdit = null },
                        )
                    }
                }

                Card("Phone as touchpad") {
                    Label("Use the phone's screen as a touchpad and keyboard for the monitor when no mouse is attached.", 13.sp, C.dim, maxLines = 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Open touchpad", accent = true) { TouchpadActivity.open(this@MainActivity) }
                    }
                    Toggle("Open it automatically", "When a monitor is connected and no mouse is found.", autoTouchpad) {
                        autoTouchpad = it; Prefs.autoTouchpad = it
                    }
                    Toggle("Keyboard on demand", "Off by default: picking a text field on the monitor brings up the phone's keyboard when no keyboard is attached.", autoKeyboard) {
                        autoKeyboard = it; Prefs.autoKeyboard = it
                    }

                    SubSection("Pointer & scrolling")
                    SliderRow(
                        "Mouse sensitivity",
                        touchpadSensitivity,
                        TouchpadMath.MIN_SENSITIVITY..TouchpadMath.MAX_SENSITIVITY,
                        default = 100,
                    ) {
                        touchpadSensitivity = it
                        Prefs.touchpadSensitivity = it
                    }
                    SliderRow(
                        "Scroll speed",
                        touchpadScrollSpeed,
                        TouchpadMath.MIN_SCROLL_SPEED..TouchpadMath.MAX_SCROLL_SPEED,
                        default = 100,
                    ) {
                        touchpadScrollSpeed = it
                        Prefs.touchpadScrollSpeed = it
                    }
                    Toggle("Pointer acceleration", "Extra precision for small moves, fast travel on quick flicks.", touchpadAccel) {
                        touchpadAccel = it; Prefs.touchpadAccel = it
                    }
                    Toggle("Natural scrolling", "Content moves in the same direction as your fingers.", touchpadNaturalScroll) {
                        touchpadNaturalScroll = it; Prefs.touchpadNaturalScroll = it
                    }
                    Toggle("Inertial scrolling", "Momentum glide after a two-finger flick; touch to stop.", touchpadInertia) {
                        touchpadInertia = it; Prefs.touchpadInertia = it
                    }

                    SubSection("Gestures & feedback")
                    Toggle("Tap to click", "Single-finger tap clicks, two-finger tap right-clicks, three-finger tap middle-clicks.", touchpadTapClick) {
                        touchpadTapClick = it; Prefs.touchpadTapClick = it
                    }
                    Toggle("Three-finger drag", "Drag windows and text with three fingers (moves desktop swipes to four fingers).", touchpadThreeFingerDrag) {
                        touchpadThreeFingerDrag = it; Prefs.touchpadThreeFingerDrag = it
                    }
                    Toggle("Pinch to zoom", "Two-finger pinch or spread zooms inside apps (Ctrl+- / Ctrl+=).", touchpadPinchZoom) {
                        touchpadPinchZoom = it; Prefs.touchpadPinchZoom = it
                    }
                    Toggle("Edge swipes", "Swipe inward from the left bezel for Back, or right bezel for Quick Settings.", touchpadEdgeSwipes) {
                        touchpadEdgeSwipes = it; Prefs.touchpadEdgeSwipes = it
                    }
                    Toggle("Haptic feedback", "Subtle micro-pulses for clicks, workspace switches, and zoom.", touchpadHaptics) {
                        touchpadHaptics = it; Prefs.touchpadHaptics = it
                    }

                    SubSection("OLED display & battery")
                    Label("Default mode on open", 15.sp, C.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((mode, label) in listOf(0 to "Normal", 1 to "Dim", 2 to "Blackout")) {
                            Pill(label, accent = touchpadDefaultOled == mode) {
                                touchpadDefaultOled = mode
                                Prefs.touchpadDefaultOled = mode
                            }
                        }
                    }
                    SliderRow(
                        "Dim brightness",
                        touchpadDimBrightness,
                        1..50,
                        default = 3,
                    ) {
                        touchpadDimBrightness = it
                        Prefs.touchpadDimBrightness = it
                    }
                    Label("Auto-blackout when idle", 15.sp, C.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((secs, label) in listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "60s")) {
                            Pill(label, accent = touchpadIdleBlackout == secs) {
                                touchpadIdleBlackout = secs
                                Prefs.touchpadIdleBlackout = secs
                            }
                        }
                    }
                    Toggle("Pixel dither", "Show an animated pixel-dither ripple and trail under fingers on the pad.", touchpadTouchGlow) {
                        touchpadTouchGlow = it; Prefs.touchpadTouchGlow = it
                    }
                    Toggle("Keep screen awake", "Prevent the phone from sleeping while the touchpad is open.", touchpadKeepAwake) {
                        touchpadKeepAwake = it; Prefs.touchpadKeepAwake = it
                    }
                }

                Card("Look") {
                    Label("Theme", 15.sp, C.text)
                    ThemePicker(themeId) { id ->
                        themeId = id
                        C.applyTo(id, this@MainActivity)
                        applySystemBars()
                        // The desktop background follows the theme; it caches its bitmap.
                        DeskService.instance?.desk?.decor?.reloadWallpaper()
                    }
                    Label("App icon", 15.sp, C.text)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((mode, label) in listOf(
                            Prefs.ICON_AUTO to "Auto",
                            Prefs.ICON_LIGHT to "Light",
                            Prefs.ICON_DARK to "Dark",
                        )) {
                            Pill(label, accent = iconMode == mode) {
                                iconMode = mode
                                Prefs.iconMode = mode
                                AppIcon.sync(this@MainActivity)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.width(150.dp).aspectRatio(2.4f).background(C.field).border(if (wallpaper == -1) 2.dp else 1.dp, if (wallpaper == -1) C.accent else C.stroke)
                            .mouseClick { if (photoPreview != null && wallpaper != -1) { wallpaper = -1; Prefs.wallpaper = -1; DeskService.instance?.desk?.decor?.reloadWallpaper() } else pickPhoto.launch("image/*") },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (photoPreview != null) Image(photoPreview, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            else Label("Your photo", 12.sp, C.dim)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Label("Use your own picture as the wallpaper", 15.sp, C.text, maxLines = 2)
                            Pill(if (photoPreview != null) "Choose another photo" else "Choose a photo") { pickPhoto.launch("image/*") }
                        }
                    }
                }

                Card("Behaviour") {
                    Toggle("Do not disturb while docked", "Silences the phone while a monitor is connected and turns it back when you unplug.", dockDnd) {
                        dockDnd = it; Prefs.dockDnd = it
                        DeskService.instance?.desk?.applyDockDnd()
                    }
                    Toggle("Show notifications on the monitor", "A card in the top right corner when one arrives, and a list in quick settings.", notifications) {
                        notifications = it; Prefs.notifications = it
                    }
                    Toggle("Keep the mouse on the monitor", "Bind external mice and touchpads to the monitor while it is connected.", autoMouse) {
                        autoMouse = it; Prefs.autoMouse = it
                        ShellClient.request("mouse", if (it) Sys.monitor(this@MainActivity)?.displayId ?: -1 else -1)
                    }
                    Toggle("Turn the phone screen off when docked", "The monitor stays on. Press the power button to bring the phone screen back.", panelOff) {
                        panelOff = it; Prefs.panelOff = it
                    }
                    if (canWrite) {
                        Toggle("Hide Developer options", "Turns Developer options off for banking and game apps while keeping Wireless debugging working.", hideDevOptions) { on ->
                            hideDevOptions = on
                            Prefs.hideDevOptions = on
                            Sys.applyHideDevOptions(this@MainActivity, on)
                        }
                    }
                }

                Card("Configuration") {
                    Label("Save every desktop setting to one JSON file, or load one from another phone or an older install.", 13.sp, C.dim, maxLines = 3)
                    Label(
                        "Included: theme, wallpaper (with your photo), interface size, dock, tiling, window gaps, bar background, " +
                            "workspace count with its layouts and splits, pinned apps, night light, notifications, mouse binding, " +
                            "touchpad, keyboard, phone screen, do not disturb and full-size windows.",
                        13.sp, C.dim, maxLines = 8,
                    )
                    Label("Never included: the Wireless debugging pairing and its key, window positions, the clipboard and the shell history.", 13.sp, C.dim, maxLines = 4)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Export", accent = true) { exportConfig.launch("hyperdesk-config.json") }
                        Pill("Import") { importConfig.launch(arrayOf("application/json", "text/plain")) }
                    }
                    if (configStatus.isNotEmpty()) Label(configStatus, 13.sp, C.accent, maxLines = 3)
                }

                Card("Keyboard shortcuts") {
                    Label(
                        "Every desktop shortcut can be changed. Super+K shows the same list on the monitor.",
                        13.sp, C.dim, maxLines = 3,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Edit shortcuts", accent = true) { showKeys = true }
                    }
                    Shortcut("Super + Space", "Open app launcher")
                    Shortcut("Super + Alt + Space", "Open desktop menu")
                    Shortcut("Alt + Tab", "Switch between windows")
                    Shortcut("Super + Q / Alt + F4", "Close the window")
                }

                Card("Mouse") {
                    Shortcut("Drag title bar", "Move; drag to an edge or corner to snap, to the top to maximize")
                    Shortcut("Double-click title", "Maximize or restore")
                    Shortcut("Drag edges", "Resize")
                    Shortcut("Right-click title", "Window menu with every snap layout")
                    Shortcut("Right-click icon", "Window and pin options")
                    Shortcut("Middle-click icon", "Close the app's windows")
                }

                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("HyperDesk ${BuildConfig.VERSION_NAME}", 12.sp, C.dim, modifier = Modifier.weight(1f))
                    HoverBox(Modifier.height(30.dp), onClick = {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/${BuildConfig.REPO}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {}
                    }) { Label("github.com/${BuildConfig.REPO}", 12.sp, C.dim, modifier = Modifier.padding(horizontal = 8.dp)) }
                }
            }
        }
    }

    /** Edits one app's rule: float mode, workspace, remembered size and maximize. */
    @Composable
    private fun RuleEditor(
        pkg: String, start: AppRule, hasRule: Boolean,
        onSave: (AppRule) -> Unit, onDelete: () -> Unit, onClose: () -> Unit,
    ) {
        var draft by remember(pkg) { mutableStateOf(start) }
        Column(
            Modifier.fillMaxWidth().background(C.code).border(1.dp, C.stroke).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label(Apps.get(this@MainActivity, pkg)?.label ?: pkg, 15.sp, C.text, FontWeight.Medium)
            Label("Applies to new windows of this app.", 13.sp, C.dim)
            Label("Float", 13.sp, C.dim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((mode, name) in listOf(FloatMode.Default to "Default", FloatMode.Always to "Float", FloatMode.Never to "Never")) {
                    Pill(name, accent = draft.float == mode) { draft = draft.copy(float = mode) }
                }
            }
            Label("Open on workspace", 13.sp, C.dim)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Any", accent = draft.workspace == 0) { draft = draft.copy(workspace = 0) }
                for (i in 1..Prefs.wsCount) Pill("$i", accent = draft.workspace == i) { draft = draft.copy(workspace = i) }
            }
            Toggle("Remember size and position", "A floated window opens where you left it.", draft.remember) {
                draft = draft.copy(remember = it)
            }
            Toggle("Maximize on open", "Fills the desk area.", draft.maximize) { draft = draft.copy(maximize = it) }
            Label("Max width", 13.sp, C.dim)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val offMax = if (Rules.hasShippedMaxWidth(pkg)) -1 else 0
                Pill("Off", accent = draft.maxWidth <= 0) { draft = draft.copy(maxWidth = offMax) }
                Pill("Phone", accent = draft.maxWidth == 420) { draft = draft.copy(maxWidth = 420) }
                for (w in listOf(540, 640, 800, 1000)) {
                    Pill("${w}dp", accent = draft.maxWidth == w) { draft = draft.copy(maxWidth = w) }
                }
            }
            Label("Density (DPI)", 13.sp, C.dim)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Auto", accent = draft.dpi == 0) { draft = draft.copy(dpi = 0) }
                for (d in listOf(160, 200, 240, 280, 320, 400, 480)) {
                    Pill("$d", accent = draft.dpi == d) { draft = draft.copy(dpi = d) }
                }
                Pill("Phone", accent = draft.dpi == -1) { draft = draft.copy(dpi = -1) }
            }
            Label("Per-app DPI fixes broken scaling in tablet/React Native apps; Max width keeps portrait-only apps narrow.", 12.sp, C.dim)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Save", accent = true) { onSave(draft) }
                Pill("Cancel") { onClose() }
                if (hasRule) Pill("Delete") { onDelete() }
            }
        }
    }

    // ---------------------------------------------------------------- keybinding editor

    @Composable
    private fun KeymapScreen() {
        var overrides by remember { mutableStateOf(Keymap.overrides()) }
        var recording by remember { mutableStateOf<KeyBinding?>(null) }
        val defaults = remember { Keymap.bindings.associateBy { it.id } }
        val groups = remember(overrides) { Keymap.grouped(Keymap.effective()) }
        BackHandler {
            if (recording != null) recording = null else showKeys = false
        }
        Box(Modifier.fillMaxSize().background(C.bg).systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label("Keyboard shortcuts", 22.sp, C.text, FontWeight.Bold, mono = true)
                        Label("Tap a shortcut to record a new one. Super+K shows the list on the monitor.", 12.sp, C.dim, maxLines = 2)
                    }
                    if (overrides.isNotEmpty()) {
                        Pill("Reset all") { Keymap.resetOverrides(); overrides = Keymap.overrides() }
                        Spacer(Modifier.width(8.dp))
                    }
                    Pill("Done", accent = true) { showKeys = false }
                }
                Card("Actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        groups.forEach { g ->
                            val multi = g.bindings.size + g.extraLabels.size > 1
                            @Composable
                            fun ChordChips() {
                                Row(
                                    if (multi) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    g.bindings.forEach { b ->
                                        val changed = b.id in overrides
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                Modifier.background(if (changed) C.accent else C.code)
                                                    .border(1.dp, if (changed) C.accent else C.stroke)
                                                    .mouseClick { recording = b }
                                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                            ) {
                                                Label(Keymap.label(b), 12.sp, if (changed) C.onAccent else C.text, FontWeight.Medium, mono = true)
                                            }
                                            if (changed) {
                                                Spacer(Modifier.width(3.dp))
                                                HoverBox(Modifier.size(24.dp), onClick = {
                                                    Keymap.resetOverride(b.id)
                                                    overrides = Keymap.overrides()
                                                }) { Label("×", 14.sp, C.dim) }
                                            }
                                        }
                                    }
                                    g.extraLabels.forEach { extra ->
                                        Box(
                                            Modifier.background(C.bg)
                                                .border(1.dp, C.stroke)
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        ) {
                                            Label(extra, 12.sp, C.dim, FontWeight.Medium, mono = true)
                                        }
                                    }
                                }
                            }

                            if (!multi && g.bindings.size == 1) {
                                val b = g.bindings.first()
                                val changed = b.id in overrides
                                Row(
                                    Modifier.fillMaxWidth().mouseClick { recording = b }.padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Label(g.title, 14.sp, C.text, mono = true)
                                        if (changed) Label("Default: ${defaults[b.id]?.let { Keymap.label(it) } ?: ""}", 11.sp, C.dim, mono = true)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    ChordChips()
                                }
                            } else {
                                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Label(g.title, 14.sp, C.text, mono = true)
                                    val changedList = g.bindings.filter { it.id in overrides }
                                    if (changedList.isNotEmpty()) {
                                        val defText = changedList.joinToString(" / ") { defaults[it.id]?.let { d -> Keymap.label(d) } ?: "" }
                                        Label("Default: $defText", 11.sp, C.dim, mono = true)
                                    }
                                    ChordChips()
                                }
                            }
                        }
                    }
                }
            }
            recording?.let { b ->
                KeyRecorder(b, onCancel = { recording = null }) { c ->
                    Keymap.setOverride(b.id, c)
                    overrides = Keymap.overrides()
                    recording = null
                }
            }
        }
    }

    /** The "press keys" dialog: records one chord and refuses what the phone or another action owns. */
    @Composable
    private fun KeyRecorder(b: KeyBinding, onCancel: () -> Unit, onSave: (Chord) -> Unit) {
        var held by remember { mutableStateOf<Chord?>(null) }
        var message by remember { mutableStateOf<String?>(null) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
        // The desk also sees every key through its accessibility service: keep it out of the way.
        DisposableEffect(Unit) {
            Keymap.capturing = true
            onDispose { Keymap.capturing = false }
        }
        // The scrim swallows taps so a stray click cannot reach the list behind the dialog.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).mouseClick {}, contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(16.dp)
                    .background(C.bg).border(2.dp, C.accent)
                    .padding(18.dp)
                    .onPreviewKeyEvent { e ->
                        val code = e.nativeKeyEvent.keyCode
                        if (e.type != KeyEventType.KeyDown) {
                            // A released modifier leaves the preview right away.
                            if (code in Keymap.MODIFIERS) {
                                val mods = Chord(0, e.isMetaPressed, e.isShiftPressed, e.isCtrlPressed, e.isAltPressed)
                                held = mods.takeIf { it.meta || it.shift || it.ctrl || it.alt }
                            }
                            return@onPreviewKeyEvent true
                        }
                        val c = Chord(code, e.isMetaPressed, e.isShiftPressed, e.isCtrlPressed, e.isAltPressed)
                        held = c
                        when {
                            code in Keymap.MODIFIERS -> { message = null; true }
                            code == KeyEvent.KEYCODE_BACK ||
                                (code == KeyEvent.KEYCODE_ESCAPE && !c.meta && !c.ctrl && !c.alt && !c.shift) -> { onCancel(); true }
                            else -> {
                                val why = Keymap.rejected(c, b.id)
                                if (why != null) message = why else onSave(c)
                                true
                            }
                        }
                    }
                    .focusRequester(focus).focusable(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Label(b.title, 17.sp, C.text, FontWeight.Bold, mono = true, maxLines = 2)
                Label("Press the new shortcut.", 12.sp, C.dim, mono = true)
                Box(
                    Modifier.fillMaxWidth().background(C.code).border(1.dp, C.stroke).padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Label(held?.let { Keymap.label(it) } ?: "…", 16.sp, C.text, FontWeight.Medium, mono = true) }
                Label(
                    message ?: "Esc cancels. Back, Home, Recents, volume and media keys stay with the phone.",
                    12.sp, if (message != null) C.accent else C.dim, maxLines = 3,
                )
                Pill("Cancel") { onCancel() }
            }
        }
    }


    // ---------------------------------------------------------------- first-run setup guide

    @Composable
    private fun SetupGuide() {
        var canWrite by remember { mutableStateOf(Sys.canWrite(this)) }
        var flags by remember { mutableStateOf(Sys.flagsOn(this)) }
        var service by remember { mutableStateOf(Sys.serviceOn(this) && DeskService.instance != null) }
        var helper by remember { mutableStateOf(ShellClient.connected) }
        var monitor by remember { mutableStateOf(Sys.monitor(this) != null) }
        var devOptionsState by remember { mutableStateOf(Sys.devOptionsState(this)) }
        var wifi by remember { mutableStateOf(Sys.wifiConnected(this)) }
        var paired by remember { mutableStateOf(Prefs.paired) }
        var step by remember { mutableStateOf(if (guideStartReady || (canWrite && flags && service && helper)) 1 else 0) }
        var code by remember { mutableStateOf("") }
        var port by remember { mutableStateOf("") }
        var otherWays by remember { mutableStateOf(false) }

        LaunchedEffect(foreground) {
            if (!foreground) return@LaunchedEffect
            while (true) {
                canWrite = Sys.canWrite(this@MainActivity)
                flags = Sys.flagsOn(this@MainActivity)
                service = Sys.serviceOn(this@MainActivity) && DeskService.instance != null
                helper = ShellClient.connected
                monitor = Sys.monitor(this@MainActivity) != null
                devOptionsState = Sys.devOptionsState(this@MainActivity)
                wifi = Sys.wifiConnected(this@MainActivity)
                paired = Prefs.paired
                delay(700)
            }
        }
        LaunchedEffect(Adb.pairingPort) { if (Adb.pairingPort > 0) port = Adb.pairingPort.toString() }

        val all = canWrite && flags && service && helper
        val titles = listOf("Set up", "Start using")
        var prevPaired by remember { mutableStateOf(paired) }
        var prevAll by remember { mutableStateOf(all) }

        LaunchedEffect(guideStartReady) { if (guideStartReady) step = 1 }
        LaunchedEffect(paired, all) {
            if (step == 0 && ((!prevPaired && paired) || (!prevAll && all))) step = 1
            prevPaired = paired
            prevAll = all
        }

        fun finish() {
            guideStartReady = false
            Prefs.onboarded = true
            showGuide = false
        }

        BackHandler(enabled = step > 0 || Prefs.onboarded) {
            if (step > 0) step-- else {
                guideStartReady = false
                showGuide = false
            }
        }

        Box(Modifier.fillMaxSize().background(C.bg).systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    titles.indices.forEach { i ->
                        val stepDone = (i == 0 && (paired || ShizukuBridge.ready || all)) || (i == 1 && all)
                        Box(
                            Modifier.weight(1f).height(4.dp)
                                .background(if (i == step) C.accent else if (stepDone) C.ok else C.field),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Label("Step ${step + 1} of ${titles.size} · ${titles[step]}", 12.sp, C.dim, mono = true, modifier = Modifier.weight(1f))
                    HoverBox(Modifier.height(30.dp), onClick = { finish() }) {
                        Label(if (Prefs.onboarded) "Close" else "Skip", 12.sp, C.dim, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))

                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (step == 0) {
                        GuideTitle("Set up HyperDesk", "Turn any USB-C monitor into a desktop on this phone — no computer, no root.")

                        if (ShizukuBridge.available && !all) {
                            Column(
                                Modifier.fillMaxWidth().background(C.code).border(1.dp, C.accent).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Label("Fast setup via Shizuku", 14.sp, C.text, FontWeight.Medium, mono = true)
                                Label("Shizuku is running (uid ${ShizukuBridge.uid}). Skip Wireless debugging and set up in one tap.", 13.sp, C.dim, maxLines = 3)
                                Pill(
                                    if (ShizukuBridge.granted) "Set up via Shizuku" else "Authorize & set up",
                                    accent = true,
                                ) {
                                    if (ShizukuBridge.granted) {
                                        step = 1
                                        Adb.provision(this@MainActivity)
                                    } else {
                                        ShizukuBridge.requestPermission { ok ->
                                            if (ok) {
                                                step = 1
                                                Adb.provision(this@MainActivity)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!paired && !all) {
                            GuideCard {
                                Label("Before you pair", 14.sp, C.text, FontWeight.Medium, mono = true)
                                GuideStatus(wifi, "Wi-Fi connected", "Connect to Wi-Fi")
                                if (!wifi) {
                                    Label("Wireless debugging needs Wi-Fi during setup.", 12.sp, C.dim, maxLines = 2)
                                    Pill("Open Wi-Fi", accent = true) { Sys.open(this@MainActivity, Settings.ACTION_WIFI_SETTINGS) }
                                }
                                GuideStatus(
                                    devOptionsState == DebugSwitchState.ON,
                                    "Developer options unlocked",
                                    if (devOptionsState == DebugSwitchState.UNKNOWN) "Developer options (hidden on Android 17)" else "Unlock Developer options",
                                )
                                if (devOptionsState != DebugSwitchState.ON) {
                                    Label("Open About phone and tap “OS version” 7 times.", 12.sp, C.dim, maxLines = 2)
                                    Pill("Open About phone", accent = devOptionsState == DebugSwitchState.OFF) {
                                        Sys.open(this@MainActivity, Settings.ACTION_DEVICE_INFO_SETTINGS)
                                    }
                                }
                            }
                        }

                        GuideCard {
                            Label("Pair this phone", 14.sp, C.text, FontWeight.Medium, mono = true)
                            if (paired) {
                                GuideStatus(true, "Paired with this phone", "")
                                Label("HyperDesk is paired and ready to finish setup.", 13.sp, C.dim, maxLines = 2)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!all) Pill("Continue setup", accent = true) { step = 1 }
                                    Pill("Re-pair") { startPairing() }
                                }
                            } else {
                                NumberedStep("1", "Tap Start pairing below — Wireless debugging opens.")
                                NumberedStep("2", "Turn on Wireless debugging (if off), then tap “Pair device with pairing code”.")
                                NumberedStep("3", "Tap “Enter pairing code” in the popup notification and type the 6 digits.")
                                val prereqsReady = wifi && devOptionsState != DebugSwitchState.OFF
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Pill(
                                        if (PairingService.running) "Open Wireless debugging" else "Start pairing",
                                        accent = prereqsReady && !ShizukuBridge.available,
                                    ) { startPairing() }
                                    if (PairingService.running) {
                                        Pill("Stop") { PairingService.stop(this@MainActivity) }
                                    }
                                }
                                if (!prereqsReady && !PairingService.running) {
                                    Label("Finish the checklist above first.", 12.sp, C.dim, maxLines = 2)
                                }
                                if (PairingService.running) {
                                    Label("Listening for pairing dialog… Tap “Pair device with pairing code” and type the 6 digits in the popup.", 12.sp, C.dim, maxLines = 3)
                                }
                                if (!PairingService.notificationsEnabled(this@MainActivity)) {
                                    Label("Notifications are off — enable them so the pairing popup can appear.", 12.sp, C.accent, maxLines = 3)
                                    Pill("Enable notifications") { Sys.openNotificationSettings(this@MainActivity) }
                                }
                                if (Adb.status.isNotEmpty()) Label(Adb.status, 13.sp, C.accent, maxLines = 4)
                            }
                        }

                        if (!paired && !all) {
                            HoverBox(Modifier.height(34.dp), onClick = { otherWays = !otherWays }) {
                                Label(if (otherWays) "Hide other ways to pair" else "Other ways to pair", 13.sp, C.dim, modifier = Modifier.padding(horizontal = 8.dp))
                            }
                            if (otherWays) GuideCard {
                                Label("Type code manually", 14.sp, C.text, FontWeight.Medium, mono = true)
                                Label("Keep the pairing dialog visible in split screen or a floating window.", 12.sp, C.dim, maxLines = 2)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Field(code, "Pairing code", Modifier.weight(1f)) { code = it.filter(Char::isDigit).take(6) }
                                    Field(port, "Port", Modifier.width(110.dp)) { port = it.filter(Char::isDigit).take(5) }
                                    Pill("Pair", accent = code.length == 6 && port.isNotEmpty()) {
                                        val p = port.toIntOrNull()
                                        if (code.length == 6 && p != null) Adb.pair(this@MainActivity, p, code, Adb.pairingHost)
                                    }
                                }
                                Box(Modifier.fillMaxWidth().height(1.dp).background(C.stroke))
                                Label("Use a computer instead", 14.sp, C.text, FontWeight.Medium, mono = true)
                                Label("Run once via adb, then start the helper with scripts/start-helper.sh from the repository.", 12.sp, C.dim, maxLines = 2)
                                Code("adb shell pm grant dev.hyperdesk android.permission.WRITE_SECURE_SETTINGS")
                            }
                        }
                    } else {
                        LaunchedEffect(Unit) { if (!all && (paired || ShizukuBridge.ready) && !Adb.working) Adb.provision(this@MainActivity) }
                        GuideTitle(
                            if (all) "You're ready" else if (Adb.working) "Finishing setup…" else "Almost there",
                            if (all) {
                                if (monitor) "Your monitor is connected — the desktop is live."
                                else "Plug your phone into a USB-C monitor or dock and the desktop opens automatically."
                            } else if (Adb.working) {
                                "HyperDesk is turning on desktop mode and starting its helper. This takes a few seconds."
                            } else {
                                "One more thing is needed before the desktop can start."
                            },
                        )

                        GuideCard {
                            if (all) {
                                GuideStatus(true, "Setup complete — desktop mode, service & helper running", "")
                            } else {
                                val live = Adb.steps
                                if (live.isNotEmpty()) {
                                    live.forEach { st ->
                                        GuideStatus(
                                            st.state == 2,
                                            st.label,
                                            st.label + if (st.state == 1) " …" else if (st.state == 3) " — failed" else "",
                                        )
                                    }
                                } else {
                                    GuideStatus(canWrite, "Permission to change settings", "Permission to change settings — missing")
                                    GuideStatus(flags, "Desktop mode", "Desktop mode — off")
                                    GuideStatus(service, "Desktop service", "Desktop service — not running")
                                    GuideStatus(helper, "Window helper", "Window helper — not running")
                                }
                            }
                            GuideStatus(monitor, "Monitor connected", "Waiting for a USB-C monitor or dock")
                        }

                        if (!all && !Adb.working) {
                            if (Adb.status.isNotEmpty()) Label(Adb.status, 13.sp, C.accent, maxLines = 5)
                            if (Adb.needsSecurityToggle) GuideCard {
                                Label("One Xiaomi setting needed", 14.sp, C.text, FontWeight.Medium, mono = true)
                                Bullet("In Developer options, turn on “USB debugging (Security settings)”. The phone asks you to sign in to a Mi account and confirm three warnings.")
                                Pill("Open Developer options") { Sys.openDevOptions(this@MainActivity) }
                            }
                            Pill(if (paired || ShizukuBridge.ready) "Try again" else "Go back and pair", accent = true) {
                                if (paired || ShizukuBridge.ready) Adb.provision(this@MainActivity) else step = 0
                            }
                        }

                        if (all) {
                            GuideCard {
                                Label("How to use HyperDesk", 14.sp, C.text, FontWeight.Medium, mono = true)
                                Shortcut("Super + Space", "Open app launcher")
                                Shortcut("Super + Alt + Space", "Desktop menu (themes, layouts, settings)")
                                Shortcut("Super + K", "Show all shortcuts on the monitor")
                                Shortcut("Super + F / F11", "Full screen (Super + Q closes a window)")
                                Shortcut("Super + 1…9", "Switch workspaces")
                                Box(Modifier.fillMaxWidth().height(1.dp).background(C.stroke))
                                Bullet("No mouse or keyboard? Your phone automatically turns into a touchpad and keyboard when a monitor connects.")
                                Bullet("Drag a window's title bar to move or snap; right-click it for tiling and layout options.")
                                Bullet("Need to pause for a banking app or game? Add the HyperDesk Quick Settings tile to toggle it off and on.")
                                Bullet("After restarting your phone, connect to Wi-Fi once (or run Shizuku) so HyperDesk can restart its helper.")
                            }

                            GuideCard {
                                Label("Keep HyperDesk running", 14.sp, C.text, FontWeight.Medium, mono = true)
                                Bullet("HyperOS closes background apps it thinks are idle. Lock HyperDesk in Recents and set its battery use to “No restrictions”.")
                                Pill("Open app settings") {
                                    try {
                                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (step > 0) Pill(if (all) "Pairing & setup" else "Back") { step = 0 }
                    Spacer(Modifier.weight(1f))
                    if (step == 1) {
                        Pill("Done", accent = true) { finish() }
                    } else {
                        val readyNext = paired || ShizukuBridge.ready || all
                        Pill(if (readyNext) "Next" else "Skip for now", accent = readyNext) { step = 1 }
                    }
                }
            }
        }
    }

    @Composable
    private fun NumberedStep(num: String, text: String) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(20.dp).background(C.field).border(1.dp, C.stroke),
                contentAlignment = Alignment.Center,
            ) {
                Label(num, 11.sp, C.accent, FontWeight.Bold, mono = true)
            }
            Spacer(Modifier.width(10.dp))
            Label(text, 13.sp, C.text, maxLines = 5)
        }
    }

    @Composable
    private fun GuideTitle(title: String, body: String) {
        Label(title, 22.sp, C.text, FontWeight.Bold, mono = true, maxLines = 2)
        Label(body, 14.sp, C.dim, maxLines = 8)
    }

    @Composable
    private fun GuideCard(content: @Composable () -> Unit) {
        Column(
            Modifier.fillMaxWidth().background(C.code).border(1.dp, C.stroke).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { content() }
    }

    @Composable
    private fun GuideStatus(ok: Boolean, yes: String, no: String) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(20.dp).background(if (ok) C.ok else C.field).border(1.dp, if (ok) C.ok else C.stroke),
                contentAlignment = Alignment.Center,
            ) {
                if (ok) androidx.compose.foundation.Canvas(Modifier.size(11.dp)) {
                    val w = size.width
                    val h = size.height
                    val st = 2.dp.toPx()
                    drawLine(Color.Black, androidx.compose.ui.geometry.Offset(0f, h * 0.55f), androidx.compose.ui.geometry.Offset(w * 0.38f, h * 0.9f), st, androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(Color.Black, androidx.compose.ui.geometry.Offset(w * 0.38f, h * 0.9f), androidx.compose.ui.geometry.Offset(w, h * 0.1f), st, androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
            Spacer(Modifier.width(10.dp))
            Label(if (ok) yes else no, 14.sp, if (ok) C.text else C.dim, if (ok) FontWeight.Medium else FontWeight.Normal, mono = true, maxLines = 2)
        }
    }

    @Composable
    private fun Bullet(text: String) {
        Row {
            Box(Modifier.padding(top = 7.dp).size(5.dp).background(C.dim))
            Spacer(Modifier.width(10.dp))
            Label(text, 13.sp, C.text, maxLines = 6)
        }
    }

    @Composable
    private fun Card(title: String, content: @Composable () -> Unit) {
        Column(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Label(title.uppercase(), 11.sp, C.accent, FontWeight.Bold, mono = true)
                Box(Modifier.weight(1f).height(1.dp).background(C.stroke))
            }
            content()
        }
    }

    @Composable
    private fun Field(value: String, hint: String, modifier: Modifier, onChange: (String) -> Unit) {
        Box(modifier.background(C.code).border(1.dp, C.stroke).padding(horizontal = 10.dp, vertical = 9.dp)) {
            if (value.isEmpty()) Label(hint, 13.sp, C.dim, mono = true)
            BasicTextField(
                value, onChange, Modifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(color = C.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(C.accent), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
    }

    @Composable
    private fun StatusRow(title: String, value: String, ok: Boolean, action: (@Composable () -> Unit)? = null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(if (ok) C.ok else C.dim))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Label(title, 14.sp, C.text, mono = true)
                Label(value, 12.sp, C.dim, mono = true)
            }
            action?.invoke()
        }
    }

    @Composable
    private fun SubSection(title: String) {
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label(title.uppercase(), 11.sp, C.dim, FontWeight.Bold, mono = true)
            Box(Modifier.weight(1f).height(1.dp).background(C.stroke))
        }
    }

    @Composable
    private fun SliderRow(
        title: String,
        value: Int,
        range: IntRange,
        default: Int,
        unit: String = "%",
        onChange: (Int) -> Unit,
    ) {
        val latestOnChange by rememberUpdatedState(onChange)
        val fraction = ((value - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1)).coerceIn(0f, 1f)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Label(title, 14.sp, C.text, mono = true, modifier = Modifier.weight(1f))
                Label("$value$unit", 13.sp, C.accent, FontWeight.Bold, mono = true)
                Pill("−") { onChange((value - 5).coerceIn(range)) }
                Pill("+") { onChange((value + 5).coerceIn(range)) }
                if (value != default) Pill("Reset") { onChange(default) }
            }
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .pointerInput(range) {
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        detectTapGestures { offset ->
                            val f = (offset.x / widthPx).coerceIn(0f, 1f)
                            latestOnChange((range.first + f * (range.last - range.first)).roundToInt().coerceIn(range))
                        }
                    }
                    .pointerInput(range) {
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val f = (offset.x / widthPx).coerceIn(0f, 1f)
                                latestOnChange((range.first + f * (range.last - range.first)).roundToInt().coerceIn(range))
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val f = (change.position.x / widthPx).coerceIn(0f, 1f)
                                latestOnChange((range.first + f * (range.last - range.first)).roundToInt().coerceIn(range))
                            },
                        )
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(6.dp).background(C.field))
                Box(Modifier.fillMaxWidth(fraction).height(6.dp).background(C.accent))
                val thumbX = (maxWidth - 10.dp) * fraction
                Box(Modifier.offset(x = thumbX).size(10.dp, 18.dp).background(C.bg).border(2.dp, C.accent))
            }
        }
    }

    @Composable
    private fun Toggle(title: String, detail: String, value: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().mouseClick { onChange(!value) }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(title, 14.sp, C.text, FontWeight.Medium, mono = true)
                Label(detail, 12.sp, C.dim, maxLines = 3)
            }
            Spacer(Modifier.width(12.dp))
            val knob by animateDpAsState(if (value) 21.dp else 3.dp, label = "knob")
            Box(
                Modifier.size(40.dp, 22.dp)
                    .background(if (value) C.accent else C.code)
                    .border(1.dp, if (value) C.accent else C.stroke),
            ) {
                Box(Modifier.offset(x = knob, y = 3.dp).size(16.dp).background(if (value) C.onAccent else C.text))
            }
        }
    }

    @Composable
    private fun Code(text: String) {
        SelectionContainer {
            androidx.compose.foundation.text.BasicText(
                text,
                Modifier.fillMaxWidth().background(C.code).border(1.dp, C.stroke).padding(10.dp),
                TextStyle(color = C.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace),
            )
        }
    }

    @Composable
    private fun Shortcut(keys: String, what: String) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.widthIn(min = 152.dp)) {
                Box(Modifier.background(C.code).border(1.dp, C.stroke).padding(horizontal = 7.dp, vertical = 3.dp)) {
                    Label(keys, 12.sp, C.text, FontWeight.Medium, mono = true)
                }
            }
            Spacer(Modifier.width(10.dp))
            Label(what, 13.sp, C.dim, maxLines = 2)
        }
    }
}
