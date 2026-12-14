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
    const val DESKTOP = "desktop-menu"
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
    const val DOCK = "dock"
    const val STICKY = "sticky"
    const val SCRATCHPAD = "scratchpad"
    const val SCRATCHPAD_SEND = "scratchpad-send"
    const val TOGGLE_GAPS = "toggle-gaps"
    const val FULLSCREEN_DESK = "fullscreen-desk"
    const val NOTIFICATIONS = "notifications"
    const val CLEAR_NOTIFICATIONS = "clear-notifications"
    const val DISMISS_NOTIFICATION = "dismiss-notification"
    const val THEME = "theme"
    const val WALLPAPER = "wallpaper"
    const val SCALE_UP = "scale-up"
    const val SCALE_DOWN = "scale-down"
    const val RESIZE = "resize"
    const val SCREENSHOT = "screenshot"
    const val REGION_SCREENSHOT = "region-screenshot"
    const val COLOUR_PICKER = "colour-picker"
    const val NIGHT_LIGHT = "night-light"
    const val RECORD = "record"
    const val OVERVIEW = "overview"
    const val QUAKE = "quake"
    const val QUICK = "quick-settings"
    const val SELECT_ALL = "select-all"
    const val COPY = "copy"
    const val CUT = "cut"
    const val PASTE = "paste"
    const val CLIPBOARD = "clipboard"
    const val FLOAT = "float"
    const val LAYOUT = "layout"
    const val LAYOUT_BACK = "layout-back"
    const val WORKSPACE = "workspace"
    const val MOVE_WORKSPACE = "move-workspace"
    const val WORKSPACE_NEXT = "workspace-next"
    const val WORKSPACE_PREV = "workspace-prev"
    const val FOCUS_LEFT = "focus-left"
    const val FOCUS_RIGHT = "focus-right"
    const val FOCUS_UP = "focus-up"
    const val FOCUS_DOWN = "focus-down"
    const val MOVE_LEFT = "move-left"
    const val MOVE_RIGHT = "move-right"
    const val MOVE_UP = "move-up"
    const val MOVE_DOWN = "move-down"
    const val GROUP = "group"
    const val GROUP_OUT = "group-out"
    const val GROUP_CYCLE = "group-cycle"
    const val GROUP_TAB = "group-tab"
    const val PHONE_SEND = "phone-send"
    const val PHONE_PULL = "phone-pull"

    private const val MINUS = KeyEvent.KEYCODE_MINUS
    private const val EQUALS = KeyEvent.KEYCODE_EQUALS

    val bindings: List<KeyBinding> = buildList {
        // ---- menus and help ----
        add(KeyBinding(KeyEvent.KEYCODE_SPACE, MENU, "Menu"))
        add(KeyBinding(KeyEvent.KEYCODE_D, DESKTOP, "Desktop menu", alt = true))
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

        // ---- windows, focus and workspaces (Omarchy's Super plane) ----
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_LEFT, FOCUS_LEFT, "Focus left"))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_RIGHT, FOCUS_RIGHT, "Focus right"))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_UP, FOCUS_UP, "Focus up"))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_DOWN, FOCUS_DOWN, "Focus down"))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_LEFT, MOVE_LEFT, "Swap left", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_RIGHT, MOVE_RIGHT, "Swap right", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_UP, MOVE_UP, "Swap up", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_DPAD_DOWN, MOVE_DOWN, "Swap down", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_T, FLOAT, "Toggle floating"))
        add(KeyBinding(KeyEvent.KEYCODE_O, STICKY, "Pop out (all workspaces)"))
        add(KeyBinding(KeyEvent.KEYCODE_P, PHONE_SEND, "Send window to the phone"))
        add(KeyBinding(KeyEvent.KEYCODE_P, PHONE_PULL, "Bring a window from the phone", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_S, SCRATCHPAD, "Scratchpad"))
        add(KeyBinding(KeyEvent.KEYCODE_S, SCRATCHPAD_SEND, "Send to scratchpad", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_L, LAYOUT, "Cycle layout"))
        add(KeyBinding(KeyEvent.KEYCODE_L, LAYOUT_BACK, "Cycle layout back", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_G, GROUP, "Group / ungroup"))
        add(KeyBinding(KeyEvent.KEYCODE_G, GROUP_OUT, "Move out of group", alt = true))
        // Before the overview binding: Super+Alt+Tab cycles a focused group's tabs, otherwise it opens the overview.
        add(KeyBinding(KeyEvent.KEYCODE_TAB, GROUP_CYCLE, "Cycle group tabs", alt = true))
        for (i in 1..5) add(KeyBinding(KeyEvent.KEYCODE_0 + i, GROUP_TAB, "Group tab $i", alt = true, arg = i))
        add(KeyBinding(KeyEvent.KEYCODE_TAB, WORKSPACE_NEXT, "Next workspace"))
        add(KeyBinding(KeyEvent.KEYCODE_TAB, WORKSPACE_PREV, "Previous workspace", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_TAB, OVERVIEW, "Overview", alt = true))
        for (i in 1..9) {
            add(KeyBinding(KeyEvent.KEYCODE_0 + i, WORKSPACE, "Workspace $i", arg = i))
            add(KeyBinding(KeyEvent.KEYCODE_0 + i, MOVE_WORKSPACE, "Move to workspace $i", shift = true, arg = i))
            add(KeyBinding(KeyEvent.KEYCODE_0 + i, MOVE_WORKSPACE, "Move silently to workspace $i", shift = true, alt = true, arg = i))
        }

        // ---- resizing (Omarchy: Super+-/= adjusts, Shift for height, Alt small, Ctrl big) ----
        for ((ctrl, alt, step) in listOf(Triple(false, false, 100), Triple(false, true, 25), Triple(true, false, 300))) {
            val tag = if (ctrl) " (big)" else if (alt) " (fine)" else ""
            add(KeyBinding(MINUS, RESIZE, "Expand window$tag", ctrl = ctrl, alt = alt, dx = step, repeat = true))
            add(KeyBinding(EQUALS, RESIZE, "Shrink window$tag", ctrl = ctrl, alt = alt, dx = -step, repeat = true))
            add(KeyBinding(MINUS, RESIZE, "Shrink window up$tag", shift = true, ctrl = ctrl, alt = alt, dy = -step, repeat = true))
            add(KeyBinding(EQUALS, RESIZE, "Expand window down$tag", shift = true, ctrl = ctrl, alt = alt, dy = step, repeat = true))
        }

        // ---- panels, style and toggles ----
        add(KeyBinding(KeyEvent.KEYCODE_GRAVE, QUAKE, "Quake console"))
        add(KeyBinding(KeyEvent.KEYCODE_A, QUICK, "Quick settings", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_COMMA, NOTIFICATIONS, "Notifications"))
        add(KeyBinding(KeyEvent.KEYCODE_COMMA, CLEAR_NOTIFICATIONS, "Clear notifications", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_COMMA, DISMISS_NOTIFICATION, "Dismiss latest notification", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_T, THEME, "Theme", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_W, WALLPAPER, "Wallpaper", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_SPACE, WALLPAPER, "Wallpaper", ctrl = true))
        add(KeyBinding(KeyEvent.KEYCODE_SLASH, SCALE_UP, "Interface size up"))
        add(KeyBinding(KeyEvent.KEYCODE_SLASH, SCALE_DOWN, "Interface size down", alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_SPACE, TOGGLE_BAR, "Toggle the top bar", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_N, NIGHT_LIGHT, "Night light", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_D, DOCK, "Dock: auto / always / off", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_DEL, TOGGLE_GAPS, "Toggle window gaps", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_F, FULLSCREEN_DESK, "Full screen desktop", ctrl = true, alt = true))

        // ---- capture ----
        add(KeyBinding(KeyEvent.KEYCODE_S, SCREENSHOT, "Screenshot", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_S, REGION_SCREENSHOT, "Region screenshot", shift = true, alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_R, RECORD, "Record the screen", shift = true))
        add(KeyBinding(KeyEvent.KEYCODE_C, SCREENSHOT, "Screenshot", ctrl = true, alt = true))
        add(KeyBinding(KeyEvent.KEYCODE_SYSRQ, SCREENSHOT, "Screenshot", meta = false))
        add(KeyBinding(KeyEvent.KEYCODE_SYSRQ, COLOUR_PICKER, "Pick a colour"))

        // ---- clipboard: the universal Ctrl shortcuts, sent to the focused app ----
        add(KeyBinding(KeyEvent.KEYCODE_A, SELECT_ALL, "Select all in the app"))
        add(KeyBinding(KeyEvent.KEYCODE_C, COPY, "Copy"))
        add(KeyBinding(KeyEvent.KEYCODE_X, CUT, "Cut"))
        add(KeyBinding(KeyEvent.KEYCODE_V, PASTE, "Paste"))
        add(KeyBinding(KeyEvent.KEYCODE_V, CLIPBOARD, "Clipboard history", ctrl = true))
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
