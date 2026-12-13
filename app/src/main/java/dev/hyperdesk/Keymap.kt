package dev.hyperdesk

import android.view.KeyEvent

/**
 * One desktop shortcut, in the Omarchy/Hyprland grammar: Super is the desktop modifier, Shift moves or
 * reverses, Ctrl takes a bigger step or opens a panel, Alt is a variant of the same thing.
 *
 * The table is the single source of truth for both the dispatcher and the Super+K help overlay, so a
 * binding can never be listed but not work, or work but not be listed.
 */
data class KeyBinding(
    val key: Int,
    val action: String,
    val title: String,
    val meta: Boolean = true,
    val shift: Boolean = false,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    /** Resize deltas, in pixels, for [Keymap.RESIZE]. */
    val dx: Int = 0,
    val dy: Int = 0,
    /** Taskbar slot for [Keymap.APP_SLOT]. */
    val arg: Int = 0,
    /** Repeat while the key is held (resizing, scrolling). */
    val repeat: Boolean = false,
)

object Keymap {
    const val MENU = "menu"
    const val APPS = "apps"
    const val SYSTEM_MENU = "system-menu"
    const val LOCK = "lock"
    const val HELP = "help"
    const val VOICE = "voice"
    const val CLOSE = "close"
    const val MINIMIZE = "minimize"
    const val MAXIMIZE = "maximize"
    const val FULLSCREEN = "fullscreen"
    const val TOGGLE_BAR = "toggle-bar"
    const val NOTIFICATIONS = "notifications"
    const val CLEAR_NOTIFICATIONS = "clear-notifications"
    const val DISMISS_NOTIFICATION = "dismiss-notification"
    const val THEME = "theme"
    const val WALLPAPER = "wallpaper"
    const val SCALE_UP = "scale-up"
    const val SCALE_DOWN = "scale-down"
    const val RESIZE = "resize"
    const val SCREENSHOT = "screenshot"
    const val QUICK = "quick-settings"
    const val SNAP_LEFT = "snap-left"
    const val SNAP_RIGHT = "snap-right"
    const val SNAP_UP = "snap-up"
    const val SNAP_DOWN = "snap-down"
    const val APP_SLOT = "app-slot"

    private const val MINUS = KeyEvent.KEYCODE_MINUS
    private const val EQUALS = KeyEvent.KEYCODE_EQUALS

    val bindings: List<KeyBinding> = buildList {
        // ---- menus and help ----
        add(KeyBinding(KeyEvent.KEYCODE_SPACE, MENU, "Menu"))
        add(KeyBinding(KeyEvent.KEYCODE_SPACE, APPS, "Apps", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_ESCAPE, SYSTEM_MENU, "System menu"))
        add(KeyBinding(KeyEvent.KEYCODE_L, LOCK, "Lock screen", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_K, HELP, "Keyboard shortcuts"))

        // ---- windows and focus ----
        add(KeyBinding(KeyEvent.KEYCODE_Q, CLOSE, "Close window"))
        add(KeyBinding(KeyEvent.KEYCODE_W, CLOSE, "Close window"))
        add(KeyBinding(KeyEvent.KEYCODE_M, MINIMIZE, "Minimize window"))
        add(KeyBinding(KeyEvent.KEYCODE_F, FULLSCREEN, "Full screen"))
        add(KeyBinding(KeyEvent.KEYCODE_F11, FULLSCREEN, "Full screen", meta = false))
        add(KeyBinding(KeyEvent.KEYCODE_F, MAXIMIZE, "Full width", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_D, VOICE, "Voice assistant"))

        // ---- transitional bindings until tiling and workspaces land ----
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_LEFT, SNAP_LEFT, "Snap left"))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_RIGHT, SNAP_RIGHT, "Snap right"))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_UP, SNAP_UP, "Maximize"))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_DOWN, SNAP_DOWN, "Minimize"))
        for (i in 0 until 9) add(KeyBinding(KeyEvent.KEYCODE_1 + i, APP_SLOT, "Taskbar app ${i + 1}", arg = i))

        // ---- resizing (Omarchy: Super+-/= adjusts, Shift for height, Alt small, Ctrl big) ----
        for ((ctrl, alt, step) in listOf(Triple(false, false, 100), Triple(false, true, 25), Triple(true, false, 300))) {
            val tag = if (ctrl) " (big)" else if (alt) " (fine)" else ""
            add(KeyBinding(MINUS, RESIZE, "Expand window$tag", ctrl = ctrl, alt = alt, dx = step, repeat = true))
            add(KeyBinding(EQUALS, RESIZE, "Shrink window$tag", ctrl = ctrl, alt = alt, dx = -step, repeat = true))
            add(KeyBinding(MINUS, RESIZE, "Shrink window up$tag", shift = true, ctrl = ctrl, alt = alt, dy = -step, repeat = true))
            add(KeyBinding(EQUALS, RESIZE, "Expand window down$tag", shift = true, ctrl = ctrl, alt = alt, dy = step, repeat = true))
        }

        // ---- panels, style and toggles ----
        add(KeyBinding(KeyEvent.KEYCODE_A, QUICK, "Quick settings"))
        add(KeyBinding(KeyEvent.KEYCODE_COMMA, NOTIFICATIONS, "Notifications"))
        add(KeyBinding(KeyEvent.KEYCODE_COMMA, CLEAR_NOTIFICATIONS, "Clear notifications", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_COMMA, DISMISS_NOTIFICATION, "Dismiss latest notification", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_T, THEME, "Theme", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_W, WALLPAPER, "Wallpaper", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_SPACE, WALLPAPER, "Wallpaper", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_SLASH, SCALE_UP, "Interface size up"))
        add(KeyBinding(KeyEvent.KEYCODE_SLASH, SCALE_DOWN, "Interface size down", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_SPACE, TOGGLE_BAR, "Toggle the top bar", shift = true))

        // ---- capture ----
        add(KeyBinding(KeyEvent.KEYCODE_S, SCREENSHOT, "Screenshot", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_C, SCREENSHOT, "Screenshot", ctrl = true, alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_SYSRQ, SCREENSHOT, "Screenshot", meta = false))
    }

    fun match(event: KeyEvent): KeyBinding? = bindings.firstOrNull {
        it.key == event.keyCode &&
            it.meta == event.isMetaPressed &&
            it.shift == event.isShiftPressed &&
            it.ctrl == event.isCtrlPressed &&
            it.alt == event.isAltPressed
    }

    /** How the help overlay prints a binding: `Super + Shift + Space`. */
    fun label(b: KeyBinding): String {
        val parts = ArrayList<String>()
        if (b.meta) parts += "Super"
        if (b.ctrl) parts += "Ctrl"
        if (b.alt) parts += "Alt"
        if (b.shift) parts += "Shift"
        val key = KeyEvent.keyCodeToString(b.key).removePrefix("KEYCODE_")
            .replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
        parts += key
        return parts.joinToString(" + ")
    }
}
