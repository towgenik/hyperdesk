# Changelog

All notable changes to HyperDesk. The format follows [Keep a Changelog](https://keepachangelog.com/),
and versions follow [Semantic Versioning](https://semver.org/).

Each `vX.Y.Z` tag publishes a GitHub Release whose notes are the matching section below.

## [Unreleased]

### Added
- Effortless heads-up Wireless debugging pairing (`PairingService`): tapping Pair opens Wireless debugging
  directly (requesting local-network discovery permission on Android 16/17) and pops up a silent heads-up
  notification with inline code entry the instant the pairing dialog opens — no split screen needed.
- Shizuku / Shizuku-Next fast-path: when Shizuku is running and authorized, HyperDesk can provision itself
  and start the window helper directly over Binder without Wireless debugging pairing (with a one-tap
  "Authorize" / "Finish setup via Shizuku" card in Settings and the setup guide, zero external SDK
  dependencies).
- Improved Wireless ADB reliability: caches the active port per boot count, probes live loopback ports
  first (`WirelessPortFinder`), handles Android 17 redacted debug settings, and uses exponential backoff on
  quiet retries.
- "Hide Developer options" toggle in Settings → Behaviour (turns `development_settings_enabled` off while
  keeping Wireless debugging working, re-applied on boot only when enabled) and a Quick Settings tile
  (`DeskTileService`) to pause/resume HyperDesk's accessibility service before opening banking or game apps.
- Window animations: a window that opens fades its frame in and grows it from its centre line instead of
  appearing all at once, and maximizing or restoring keeps the title bar on the moving window (with its
  tabs and maximize icon) instead of letting the chrome pop at the end; a tiled window now fills the
  desk flush under the top bar when maximized. A new "Reduce motion" switch in Settings → Display
  turns the window animations off.
- An arrangeable bar: it can sit at the top (default) or the bottom of the monitor (Appearance → Bar
  position, or Settings → Display), and the desk area, dock, menus, popups, OSD and tooltips follow it.
  Drag a widget within its bar section to reorder it; the order is persisted, and the Appearance menu or
  Settings → Display resets it to the default.
- Configuration export and import (Settings → Configuration): every desktop setting goes to one JSON
  file through the system file picker, and an imported file is validated and applied to the running desk
  without a restart. The Wireless debugging pairing, its key, window positions, the clipboard and the
  shell history are never exported.
- Window rules: per-app rules decide how an app's windows open - float or never float, a workspace,
  remembering the last size, maximize - set in Settings → Window rules (with an app picker, per-action
  editing, delete and reset to defaults) or from a window's menu ("Always float this app", "Never
  float", "Open on workspace N"). The settings app, installers and permission prompts float centred
  by default.
- Rebindable keyboard shortcuts: Settings → Keyboard shortcuts lists every desktop action with its current
  chord, and tapping one opens a "press keys" recorder. Overrides live in the app's preferences and are
  resolved before the built-in table, which stays the fallback; a chord that is already taken is refused,
  modifier-only chords and the keys the phone owns (Back, Home, Recents, volume, media) are never recorded,
  every chord needs Super (bare function keys aside), and `Super+K` shows the effective list. Each row can be
  reset on its own, or all at once.
- A colour picker: `Super+Print` freezes the monitor and magnifies the pixel under the pointer with its
  hex value; a click copies `#RRGGBB` to the clipboard and closes it. Esc or a right-click cancels.
- Windows can move between the monitor and the phone screen: "Move to phone screen" in a window's
  menu and in the dock/taskbar app menu, `Super+P` for the focused window, and `Super+Shift+P` (or
  "Bring a window from the phone") lists the phone's app windows and pulls the chosen one back. A
  window sent away leaves the monitor's model at once (no ghost taskbar entry, workspace or group
  state), and a pulled one is adopted like a new window. An offline helper only shows a toast.
- Universal clipboard shortcuts: `Super+A/C/X/V` send select all, copy, cut and paste to the focused app
  through the helper. `Super+Ctrl+V` opens a clipboard history panel with the last 20 text entries: click
  or `Enter` pastes one, right-click or × removes it, Clear all empties the list. While the panel is open it
  reads the clipboard through the helper (which as the shell user is exempt from Android's focused-app
  rule) and, failing that, from the focused overlay itself - never in the background - and the history
  lives in memory only (text clips only).
- A Quake console (`Super+grave`): a shell console slides over the top of the monitor and runs what you
  type through the helper as the shell user. The output scrolls and wraps, commands keep a history
  (arrow keys, persisted), `Ctrl+L` or `clear` empties it, and `Esc` puts it away.
- Screen recording of the monitor: the quick settings tile (with a red dot while it runs) or `Super+Shift+R`
  starts and stops it. The MP4 lands in Movies/HyperDesk and is indexed for the gallery; screenrecord's
  three-minute limit ends it on its own.
- Region screenshots: `Super+Shift+Alt+S` freezes the monitor, dims everything outside a dragged
  rectangle (with its size in pixels) and saves only that part to Pictures/Screenshots. Esc or a
  right-click cancels.
- An overview of the monitor (`Super+Alt+Tab`, GNOME-style): a workspace strip with occupied dots and
  the current workspace highlighted, and a grid of the active workspace's windows with thumbnails, app
  icons and titles. Arrows select, `Enter` focuses, `X` or a middle-click closes a window, `Esc` or a
  click on empty space leaves. Thumbnails are captured once when it opens (at most 12 windows) and
  fall back to app icons when the helper is offline.
- Overview extras: drag a window thumbnail onto a workspace pill to move that window there (the pill
  highlights while it hovers), and scroll the wheel over the overview to step through workspaces,
  wrapping, without leaving it - `Super+Tab`/`Super+Shift+Tab` and `Super+1…9` do the same, and clicking
  a pill now switches in place instead of closing. The grid rebuilds for the new workspace, with at most
  three thumbnail batches per open.
- Window groups (tabs): `Super+G` puts the focused window in a group (joining one on the workspace) or
  takes it out, `Super+Alt+G` moves it out, `Super+Alt+Tab` cycles the tabs and `Super+Alt+1…5` jumps to
  one. A group takes a single tile and its title bar shows a tab per window (app icon, title and a close
  button), so several windows behave as one. `Super+Alt+Tab` still opens the overview when the focused
  window is not grouped. Groups last for the session: they are keyed by window ids, which do not survive
  a restart.
- A dock at the bottom of the monitor with the apps button, pinned and running apps. It auto-hides once the
  workspace has a window and comes back from the bottom edge; Settings → Display (or `Super+Shift+D`) switches
  it between auto-hide, always and off.
- Incoming calls from the phone show a banner at the top of the monitor with the caller and the notification's
  own answer/decline buttons. It follows the call from ringing to active and goes away when the call ends; a
  banner without buttons opens the call app when tapped.
- Dock polish: hovering an icon shows its label just above the dock (with a window preview when the app is
  running), and pinned icons can be dragged into a new order, which the dock remembers.
- Night light: a warm amber tint over the monitor, toggled from quick settings or `Super+Shift+N` and kept
  across restarts. It is a 12% non-touchable overlay, so it only shades the monitor (the phone's own night
  display is left alone) and it goes away with the desk.
- Desktop icons and a desktop menu: pinned apps sit in a column on the left of the wallpaper, and a
  right-click (or long-press) on empty desktop space opens a menu with the menu, the apps grid, theme,
  wallpaper, window gaps, dock mode, tiling and HyperDesk settings. Right-clicking an icon offers open,
  pin/unpin, app info and close windows. `Super+Alt+D` opens the desktop menu from the keyboard.
- A scratchpad (`Super+S`): one window kept floating over every workspace, centred at 60% of the desk.
  `Super+Alt+S` sends the focused window there (replacing the previous one), `Super+S` shows or hides it
  through minimize/restore, and closing it empties the scratchpad.
- An on-screen display for state changes: switching workspace, layout, dock mode, theme, interface size,
  night light and recording start/stop flash a short pill at the bottom centre of the monitor (above the
  dock) for 1.2 s. Newer changes replace the pill instead of stacking, and it takes no clicks unless a
  hint offers an action. Messages that are not state changes (errors, the saved recording's path) keep
  the top toast.
- Display handling: the helper reports every connected display (id, name, size, state), logged by the
  `displays` debug hook, and `Super+Ctrl+Shift+Right/Left` (or `Ctrl+Alt+Tab`) move the focused window to
  the next or previous extended display, wrapping. The live display list is read again right before each
  move, so an unplugged display is never acted on, and the bar marks the monitor as `mirrored` when the
  desktop runs through the Android 17 bridge. Workspaces belong to the desk, not a display, so there is
  no move-workspace-to-display yet.
- Windows that will not fit: when a tiled app declares a minimum size larger than its tile, the tile is
  kept and the app is letterboxed inside it, with a dashed outline marking the content it asked for. The
  task still covers the whole tile, so a click in the empty margin focuses the window like any other. If
  the platform clamps the window to its minimum instead, the window floats at that size and a one-time
  OSD offers a "Float" rule for the app; apps that cannot resize at all keep floating with the same
  hint, and "always"/"never float" rules are honoured.
- Phone touchpad overhaul: continuous mouse-sensitivity and scroll-speed sliders, pointer acceleration,
  natural and inertial two-finger scrolling, tap/two-finger/three-finger clicks, three-finger drag,
  two-finger pinch-to-zoom, bezel edge swipes, haptic feedback, a landscape split keyboard alongside a
  right-hand trackpad (with collapsible full-width trackpad mode and taller thumb mouse buttons), 100%
  buttonless OLED Blackout with single-tap wake in the dim corner, and a Bayer 4×4 pixel-dither ripple
  and trail under fingers.
- Desktop navigation hotkeys: `Super+Backspace` for Back, `Super+H` for Home (desktop reveal), and
  `Super+Ctrl+Tab` for Overview, plus grouped multi-chord shortcut display in `Super+K` and Settings.
- Per-app DPI and max-width window rules (for mobile-layout apps on desktop), plus Light and Dark
  adaptive launcher icons (`Auto` / `Light` / `Dark` in Settings → Look, syncing automatically with
  Android OS dark mode on HyperOS).

### Fixed
- Fixed Material You `Dynamic` light and dark theme shade mapping, tiled window keyboard resizing bounds,
  and moving windows across displays.
- Reduced idle CPU and battery use across overlays, clocks, battery listeners, window refreshes, and the
  shell helper.

### Changed
- First-time installs now default to the Material You `Dynamic` theme (`Themes.DYNAMIC`), following the
  phone's light or dark system palette automatically.
- Streamlined the first-run setup guide into two steps ("Set up" → "Start using") with an actionable
  prerequisite checklist, one-tap Shizuku or popup-notification pairing, automatic advance into provisioning,
  and an updated quick-start shortcut & usage summary on completion.
- Touchpad, keyboard, and Settings now match Omarchy's flat sharp-cornered layout and monospace hierarchy,
  with inline titled separators and no rounded cards.
- Quick settings moved from `Super+A` to `Super+Ctrl+A` (Omarchy's audio-panel key): `Super+A/C/X/V` are
  now select all, copy, cut and paste in the focused app.
- The desktop now wears Omarchy's themes: all 24 of them (Tokyo Night, Catppuccin, Catppuccin Latte, Gruvbox,
  Nord, Everforest, Kanagawa, Rose Pine, Matte Black, ...) plus **Dynamic**, which takes its palette from
  Android's Material You colours. Settings → Look shows them as swatches, and the wallpaper follows the theme.
  The old light/dark switch, accent picker, wallpaper presets and snap-layout menu are gone.
- The shell is laid out like Omarchy's: the bar is at the top (menu and workspaces on the left, the clock in the
  centre, the tray on the right), `Super+Space` opens a compact menu, `Super+Alt+Space` the apps grid, and the
  Windows-style start menu and bottom taskbar are gone.
- Keyboard shortcuts now follow Omarchy's grammar: `Super` is the desktop key, `Super+K` shows the full map,
  `Super+Space` opens the menu, `Super+Q/W` closes a window, `Super+M` minimizes, `Super+F` goes full screen,
  `Super+Alt+F` maximizes, `Super+comma` opens notifications, `Super+Ctrl+T` cycles the theme,
  `Super+Ctrl+W` cycles the wallpaper, `Super+-/=` resizes, `Super+D` starts the voice assistant and
  `Super+/` steps the interface size.
- The monitor now has virtual workspaces and tiling: `Super+1…9` switches workspace, `Super+Shift+1…9` moves
  the focused window, `Super+Tab` goes to the next one, `Super+arrows` moves focus, `Super+Shift+arrows`
  swaps windows, `Super+L` cycles the tiling, grid, monocle and floating layouts, `Super+T` floats a window
  and `Super+M` minimizes it. The taskbar shows the workspaces, and Settings → Display has a tiling switch.

## [0.1.1] - 2026-11-25

### Added
- HyperOS 4 / Android 17 support. Android 17 keeps a connected monitor in mirroring mode, where apps cannot open;
  HyperDesk now runs the desktop on a display of its own and shows it full-screen on the monitor. The mouse and
  keyboard follow automatically.

### Fixed
- Brief glitches on both screens: HyperDesk re-applied the layout of its resize handles every 2.5 seconds even when
  nothing had moved, which made HyperOS re-check the displays and reset the phone's refresh rate each time.
- After a system update forgets HyperDesk's Wireless debugging pairing, HyperDesk now says so and offers to pair
  again, instead of showing an SSL error.

## [0.1.0] - 2026-11-11

First public release. Tested on a Xiaomi 15 Ultra (HyperOS 3.0, Android 16); see ROADMAP.md for which features
have been verified on a device.

### Added
- Desktop on an external monitor: apps open as real, resizable desktop windows instead of Xiaomi's phone-shaped
  floating windows, with title bars, shadows and a wallpaper.
- Window management: drag by the title bar, resize from the edges, double-click to maximize, snap to halves and
  quarters by dragging to an edge or corner, and a window menu (right-click the title bar) with halves, thirds,
  two-thirds, full screen and "New window".
- Exclusive full screen for games and remote-desktop apps (Meta+F or F11).
- Taskbar with pinned and running apps, window previews on hover, tooltips, and middle-click to close.
- Start menu with search across apps, phone settings, sums and the web.
- Quick settings: Wi-Fi, Bluetooth, volume, media controls, phone screen, screenshot, and notifications.
- The phone's notifications on the monitor.
- Keyboard shortcuts: Alt+Tab with previews, Meta for the start menu, Meta+arrows, Meta+1…9, Meta+D, Meta+A,
  Meta+Shift+S and Alt+F4.
- Phone as touchpad and keyboard when no mouse is attached.
- Interface size for the monitor (85–150%), four wallpapers or your own photo, seven accent colours, and a
  centred or left-aligned taskbar.
- Optional do-not-disturb and phone screen off while docked.
- Setup guide that sets everything up on the phone alone, through Android's Wireless debugging: no computer and
  no root. The pairing code can be typed straight into a notification.
- The mouse pointer stays on the monitor while it is connected.

[Unreleased]: https://github.com/3ig/hyperdesk/compare/v0.1.1...HEAD
[0.1.1]: https://github.com/3ig/hyperdesk/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/3ig/hyperdesk/releases/tag/v0.1.0
