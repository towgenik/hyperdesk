# HyperDesk desktop design

Status: draft for discussion · Audience: maintainers and contributors · Related: `README.md`, `docs/WORKFLOW.md`,
`ROADMAP.md`

## 1. The goal

Make an Android phone on an external monitor feel like a *desktop workspace built for Android apps*, driven by a
mouse and a keyboard, with the touchscreen as an optional extra. Not a Windows 11 clone, and not a phone UI
stretched to 1080p: a shell that understands Android's app model and uses the whole screen for content.

The product sentence we design against:

> Plug the phone into a monitor, sit down with a keyboard and mouse, and get a workspace where every Android app
> is usable in a window, every action has a key, and nothing is in the way.

## 2. Why not a Windows 11 clone

Windows 11 is a good source of *shortcut vocabulary*, and a bad source of *layout philosophy* for this product:

- **It assumes a different app model.** Win32 apps can be any size, any DPI, multiple windows per process. Android
  apps are Activities with minimum sizes, orientation requests, single-window assumptions, configuration-change
  relaunches and IME behaviour. A shell that pretends they are Win32 apps fights the platform instead of using it.
- **It wastes space.** A bottom taskbar plus per-window title bars plus a start menu eats vertical space that a
  1080p monitor does not have. The Windows model is built for 1440p+.
- **It throws away Android's strengths.** Notifications, share intents, back navigation, app pairs, PiP, split
  screen, the IME, per-app DPI - all of these are better than what a Windows clone would reimplement.
- **It is mouse-first.** We want keyboard-first with a complete mouse path, not the reverse.

What we keep from Windows 11: `Meta` as the modifier, `Alt+Tab`, `Alt+F4`, `Meta+arrows` familiarity (remapped,
see §12), and snap layouts as one window action among many.

## 3. References and what we take from each

| Reference | What we take | What we do not |
| --- | --- | --- |
| Hyprland / Omarchy | Tiling by default, workspaces, `Meta+arrows` focus grammar, keyboard-first command surface, one theme driving everything, a thin top bar | Wayland/Linux plumbing, config files, its app set |
| i3 / sway | Master-stack layout, per-workspace layouts, window rules, focus/swap/resize key grammar | Its bar and its manual configuration style |
| GNOME | Overview as the window switcher, search-as-launcher, workspaces as a horizontal strip | Its touch-first gestures and its app assumptions |
| ChromeOS | Android apps on a desktop-class shell, window rules for phone apps, keyboard shortcuts | Its browser-centricity |
| Samsung DeX | Proof that Android apps on a monitor work; taskbar + freeform model; its compatibility compromises | Its Windows-like taskbar-first layout |
| macOS | Menu-bar philosophy (one thin global strip), Mission Control | The global menu (Android has no menu model) |
| Android itself | Notifications, share, back, IME, PiP, split screen, app pairs, per-display DPI | The phone-shaped assumptions |

## 4. Principles

1. **Keyboard first, mouse complete, touch optional.** Every action is reachable by key, every action is also
   clickable, and nothing requires a touch. The phone-as-touchpad stays as a fallback, never as a requirement.
2. **Space is for content.** Chrome is thin, auto-hiding and never duplicated. No action bar over a Compose header,
   no second title bar, no permanent taskbar.
3. **Android is the app model.** We negotiate with Activities: min sizes, orientation, relaunch. We expose Android's
   features (notifications, share, back, PiP, app pairs) instead of hiding them.
4. **One visual language.** A single palette (`C`), one type scale, one motion language, one focus ring. A theme is a
   palette switch, not a per-screen project.
5. **Predictable windows.** Rules decide where an app goes; the user can override any rule; nothing moves unless the
   user or a rule asked it to.
6. **No root, no magic.** Everything runs through documented Android surfaces: accessibility, the shell helper over
   Wireless debugging, secure settings.
7. **Degrade honestly.** When the helper is offline, when an app refuses a resize, when a display is mirrored - say
   it in the UI and keep what still works.

## 5. Android reality: the platform we build on

### 5.1 App and task model

- Apps appear as **tasks** (a stack of Activities) on a display. A task usually has one visible window; some have
  several (dialogs, PiP, split screen).
- Tasks have flags: `isResizeable`, `minWidth/minHeight`, `supportsPictureInPicture`, `isFloating`, orientation
  requests. Many phone apps are not resizeable or have a minimum width near a phone's.
- Changing configuration (size, density, orientation) can **relaunch** Activities. Some apps lose state; some
  deliberately restart. We cannot prevent that; rules and remembered bounds reduce the pain.
- Multi-window on Android is Activity-level: **freeform**, **split screen**, **app pairs**, **PiP**. There is no
  concept of a "workspace"; we build it.

### 5.2 What we can drive

The shell helper (`shell/ShellServer`) already exposes these commands over a Binder-backed local socket. This is the
capability budget the design may assume:

| Command | Capability | Used by the desktop for |
| --- | --- | --- |
| `tasks <display>` | List tasks with bounds, flags, package, activity | Window model, reconciliation |
| `resize <task> <l,t,r,b>` | Resize a task | Tiling, snapping, restore |
| `place <task> <l,t,r,b> <scale>` | Move + resize + scale | Layout apply |
| `wmode <task> <mode> <l,t,r,b>` | Set window mode (e.g. fullscreen/window) | Fullscreen games, dialogs |
| `move <task> <display>` | Move task to display | Multi-display, workspace parking |
| `hide <task> <0/1>` | Minimize / restore (WindowOrganizer reorder) | Workspace switching, minimize |
| `focus <task>` | Bring a task to front / focus | Focus model |
| `reorder <task>` | Raise without accessibility focus | Stacking order |
| `close <task>` | Close a task | Window close |
| `density <display> [dpi]` | Read/set display density | Interface size, compact mode |
| `imepolicy <display> [mode]` | IME policy per display | Keyboard handling |
| `panel <mode>` | Phone screen off/on while docked | Docked mode |
| `mouse <display>` | Bind external mice to a display | Pointer confinement |
| `pointer_*`, `pointer` | Virtual mouse start/stop/move/button/scroll | Phone touchpad |
| `key <display> <code> <meta>` | Inject key events | Synthetic keys (paste, back) |
| `text <display> ...` | Inject text | Paste fallback |
| `clip get` | Read the clipboard as the shell user (internal IClipboard) | Clipboard history |
| `shot <display>` | Screenshot of a display | Thumbnails, screenshot |
| `display_resize`, `display_release` | Manage our own virtual display (Android 17) | Bridge mode |
| `fixnav` | Gesture-nav helpers while docked | Fullscreen behaviour |
| `sh <command>` | Run a shell command as the shell user | Query system state, settings |

### 5.3 What we cannot do, and the workaround

| Not possible (no root, sandbox limits) | Workaround |
| --- | --- |
| Replace Android's compositor or window server | Overlays + the helper's task APIs; our own "stage" view |
| True per-window opacity, blur, always-on-top flags | Draw chrome ourselves; use focus/reorder for stacking; no blur |
| Read screen content of arbitrary apps | Accessibility window info + `shot` for thumbnails; never scrollbacks |
| Background clipboard reads | Read while a HyperDesk window has focus; document the limit (§14.3) |
| Intercept keys while the IME is showing in some apps | `onKeyEvent` only filters what the framework delivers; IME path via `key`/`text` |
| Stable behaviour from every app when resized | Rules: float it, letterbox it, keep its preferred size |
| Persistent workspaces across reboots | Persist our model; re-adopt tasks on reconnect |

### 5.4 Android features we deliberately keep

Notifications (with history and DND), share intents, back navigation, the IME, PiP, split screen, app pairs,
per-app DPI, media controls, and the phone itself as a touchpad/keyboard.

## 6. Screen anatomy and chrome

### 6.1 Regions

```
┌──────────────────────────────────────────────────────────────┐
│ Top bar (auto-hide, 30dp)  WS1 WS2 WS3   title      tray      │
├──────────────────────────────────────────────────────────────┤
│                                                              │
│   Desk area: tiled windows with gaps, floating windows,       │
│   fullscreen apps, overview, palette, menus                   │
│                                                              │
└──────────────────────────────────────────────────────────────┘
   phone display (separate): touchpad / keyboard / settings
```

- **Top bar**: the only persistent chrome (§7).
- **Desk area**: everything else, managed by the layout engine.
- **Phone display**: the touchpad activity, the settings activity, the IME.
- **Dock**: a separate overlay at the bottom, auto-hiding (§7.4). The top bar keeps its running-app strip
  only while the dock is off.

### 6.2 Chrome scale and density

The oversized UI problem has two independent knobs and they must not be conflated:

1. **App density** (the display's `wm density`): what Android apps and our overlays lay out against. "Interface
   size" already changes it via the helper (`density`), in the range 70–200%, currently offered as 85–150%.
   Recommended changes: allow 70% and 100% presets; pick a default from display resolution and physical size
   (e.g. 1080p → 100%, 1440p → 115%, 4K → 150%); never require the helper just to read the native density.
2. **Chrome scale** (our own dp values): bar height, title bar height, font sizes, paddings. These should
   independently become *compact* on small displays: a `compact` boolean (or a 0.8–1.2 factor) applied to all
   chrome dimensions, not to app content. Target metrics at 1080p: top bar 26–30dp, title bar 30–34dp, body text
   12–13sp, menus 12–13sp, hit targets ≥ 28dp (mouse) and ≥ 40dp (touch fallback).

Rule: if a number is drawn by HyperDesk, it comes from a token; if it is drawn by an app, it belongs to the app.

### 6.3 Auto-hide and reveal

- Modes: `never`, `when covered` (default), `always`.
- Reveal: mouse to the top edge, `Meta` press (while held), or any bar shortcut.
- The desk area is always the full display; the bar overlays content instead of reserving a strip while hidden.
- When a window is fullscreen, the bar is hidden and only the fullscreen pill/edge exists (current behaviour).

## 7. The top bar (Omarchy parity)

Omarchy's shell is a single program that draws the top bar, the menu, notifications, the popups and the
lock screen. HyperDesk's equivalent is `DeskService` plus its Compose overlays, themed by one palette (`C`).
The goal is that someone coming from Omarchy recognises the bar and the map immediately.

### 7.1 Anatomy

Omarchy's bar has three sections and HyperDesk copies the order:

| Section | Omarchy | HyperDesk (Android) |
| --- | --- | --- |
| Left | Omarchy logo (opens the menu), workspace indicators | Menu glyph (opens the menu), workspace pills |
| Center | Status indicators, clock, world clock, weather, update badge | Indicators (DND, helper, recording), clock, battery, date |
| Right | Tray, keyboard layout, agents, Bluetooth, audio, network, display, power | Tray (notifications), keyboard/IME, Wi-Fi, Bluetooth, audio, display, power |

Sections that have nothing to say stay hidden (Omarchy hides the keyboard layout, update badge and camera
widget until they matter). The same rule applies to the helper dot and the battery on the monitor.

### 7.2 Behaviour

Nearly every widget does something on left, right and middle click, and several respond to scrolling.
The parity table:

| Widget | Left | Right | Middle / scroll |
| --- | --- | --- | --- |
| Menu | Open the root menu | Open the last app | - |
| Workspaces | Focus that workspace | - | Scroll: next/previous workspace |
| Clock | Calendar popup | Cycle label format | Middle: time zone picker |
| Audio | Audio panel | Mute | Middle: panel · scroll: volume |
| Network | Network panel | - | - |
| Bluetooth | Bluetooth panel | Toggle radio | - |
| Battery/display | Display panel | Cycle battery label | Scroll: brightness (if the display allows it) |
| Power | Power panel | Toggle battery percentage | - |
| Tray | Hover to open the drawer | Manage tray icons | - |
| Media | Play/pause | Cover-art popup | Middle: next · scroll: previous/next |

Android mappings for the panels: audio = volume + media controls, network = the system Wi-Fi panel
(`Settings.ACTION_WIFI_SETTINGS`), Bluetooth = `Settings.ACTION_BLUETOOTH_SETTINGS`, display = interface size
and display settings, power = battery and the phone-screen toggle, calendar = `ACTION_MAIN` +
`CalendarContract`, keyboard layout = IME picker.

### 7.3 Look

- Bar background: `none` (transparent over the wallpaper) by default, with `glassy` and `opaque` options;
  Omarchy cycles them by double-clicking empty bar space. In HyperDesk "glassy" is a translucent `C.bar`
  (no blur - Android overlays cannot reliably blur what is behind them), opaque is `C.bar`.
- Height: 28dp (compact 24dp), text 11-12sp, icons 14dp. It is a strip, not a shelf.
- Top by default; [Prefs.barEdge] moves it to the bottom, and the desk area, dock, menus and OSD follow
  the chosen edge. Omarchy also lets you drag the bar to any edge; HyperDesk exposes the edge in
  Appearance → Bar position and Settings → Display (left/right are not supported yet: the bar and its
  widgets are laid out as a horizontal strip).
- Widget rearrangement: the three sections keep their widgets in a persisted order
  ([Prefs.barOrder]). Dragging a widget within its section reorders it, and the Appearance menu or
  Settings → Display resets the order. The running-app strip keeps its horizontal scroll (a drag there
  scrolls it), and the dock's pinned-app drag-to-reorder is unchanged.
- Auto-hide: Omarchy keeps the bar always visible by default; HyperDesk should match (`never` default),
  with `when covered` as an option for small screens. `Super+Shift+Space` toggles it, exactly like Omarchy.

### 7.4 The dock

Omarchy has a separate dock at the bottom: pinned apps, running apps, an apps button, auto-hidden once a
workspace has a window. HyperDesk draws it as its own overlay (`DockContent`), flush with the bottom edge:

- **Contents**: the apps button (opens the apps grid), then the taskbar entries - pinned apps first, other
  running apps after them - with a running dot and an accent underline under the focused app. Right-click
  opens the app's menu (window actions, pin/unpin, close); middle-click closes all its windows.
- **Modes** (`Prefs.dockMode`, Settings → Display, `Super+Shift+D` cycles): `auto` (the default: visible
  while the active workspace is empty, hidden once it has a window), `always`, `off`.
- **Auto-hide reveal**: a 3dp strip along the bottom edge brings the dock back on hover (or on tap, for a
  touch screen); it goes away again 4 seconds after the pointer leaves. A dock that is hovering keeps
  itself alive. Full screen has no dock.
- While the dock is on, the top bar drops its running-app strip; with the dock off the strip stays there.

### 7.5 Panels

Panels are proper popups with keyboard navigation, not tooltips. Omarchy's hotkey table becomes:

| Hotkey | Panel |
| --- | --- |
| `Super+Ctrl+A` | Audio + media |
| `Super+Ctrl+N` | Network (Wi-Fi) |
| `Super+Ctrl+B` | Bluetooth |
| `Super+Ctrl+D` | Display (interface size, density) |
| `Super+Ctrl+P` | Power (battery, phone screen) |
| `Super+Ctrl+Alt+D` | Calendar |
| `Super+Ctrl+1-9` | Toggle the nth panel on the right |

Every panel: arrows move, `Return` activates, `Tab` steps to the neighbouring panel, `Esc` closes.

## 8. Launcher: the menu and the apps grid (Omarchy parity)

Omarchy does not have a command palette. `Super+Space` opens a hierarchical **menu** (the control surface for
everything), and `Super+Alt+Space` opens the **apps grid**. HyperDesk matches that model, with search kept
because Android has far more apps.

### 8.1 The menu (`Super+Space`)

A keyboard-navigable list that opens near the top-left (Omarchy anchors it to the menu logo). Sections,
adapted to Android:

- **Apps** - all apps, the grid.
- **Windows** - close, minimize, float, tile, workspace actions.
- **Capture** - screenshot, screen recording (later), colour picker (later).
- **Appearance** - theme (System/Light/Dark), workshop background, top bar (show/hide, background), dock.
- **Setup** - HyperDesk settings, permission/setup guide, helper status, interface size.
- **System** - power menu (the Android power dialog), lock screen, DND, restart desktop.

Behaviour: `↑/↓` move, `→` opens a submenu, `←` goes back, `Return` runs, `Esc` closes, typing filters. Hovering
with a mouse highlights; click runs. The menu is a Compose overlay on the monitor, anchored like the current
start menu.

### 8.2 The apps grid (`Super+Alt+Space`)

Omarchy's grid: a search field and an icon grid of every installed app. HyperDesk's version:

- Search field at the top (type to filter, `Enter` opens the first result).
- Grid of app icons + labels, 5-6 columns depending on width, scrolls.
- Left click opens (or focuses) the app; middle click opens a new window; right click offers pin, app info,
  uninstall; `Delete` uninstalls.
- Keyboard: arrows navigate the grid, `Enter` opens, `Tab` moves to search, `Esc` closes.

### 8.3 Ranking and search

Fuzzy match on the label, then package name; recency and frequency boost; pinned apps first when the query is
empty. The existing `Search` object already resolves apps, settings, sums and the web - reuse it inside the
menu and the grid.

### 8.4 The action registry

Every desktop capability is an `Action(id, title, keywords, icon, run)`. Keymap, menu, bar and context menus
all call the same registry. This is what keeps the map honest: a binding exists only if an action exists.

## 9. Window model

### 9.1 Managed vs unmanaged

Managed: normal app tasks on the monitor display. Unmanaged: system windows (IME, volume dialog, permission dialogs,
PiP?, toasts) - never tiled, never hidden by workspaces, always on top.

Classification is by task flags and window type, with per-package rules as an escape hatch.

### 9.2 Data model

```kotlin
data class Win(
    val taskId: Int,          // Android task; may be reused after death
    val pkg: String,
    val activity: String?,    // top activity class
    val title: String,
    var rect: Rect,           // current bounds (screen coordinates)
    var mode: WinMode,        // Tiled, Floating, Maximized, Fullscreen, Minimized, Hidden
    var workspace: Int,       // 1..N
    var sticky: Boolean,
    var floatingRect: Rect?,  // remembered for float toggle
    var lastActive: Long,
    var minW: Int, var minH: Int,
    var resizeable: Boolean,
)
```

### 9.3 States

`Tiled` (layout owns the rect) → `Floating` (user owns the rect) → `Maximized` (fills desk area) → `Fullscreen` (fills
the display, bar hidden) → `Minimized` (hidden, kept) → `Hidden` (on another workspace). Transitions are explicit in
the model; only the focused window can be maximized except where rules say otherwise. PiP tasks are unmanaged.

### 9.4 Lifecycle and reconciliation

Sources of truth: the helper's `tasks` output (authoritative for existence and current bounds) and our model
(desired state). On every refresh: adopt new tasks, drop dead ones, detect task-id reuse (compare package +
activity), detect user-initiated moves (bounds differ from the layout by more than a threshold while not
animating → mark floating), and never fight the user: a manual resize sticks until the next explicit layout action.

Refresh triggers: accessibility window events (debounced), helper connect, display change, workspace switch, and a
slow 2.5s safety tick (already exists). No polling faster than that.

### 9.5 Stacking and focus

- Exactly one focused managed window per workspace; the top bar shows it.
- Focus raises the task (`focus`), which also gives it Android focus and the IME.
- Stacking order is Android's task order; we do not maintain our own z-list except for our chrome.
- `Alt+Tab`/`Meta+Tab` operate on most-recently-used order per workspace.
- Clicking a window focuses it. Optional focus-follows-mouse is off by default (it fights Android's IME focus).
- When the focused window disappears, focus the next MRU window; if the workspace is empty, focus the bar.

### 9.6 Window rules

Rules are the contract between "Android app as it is" and "desktop window as we want it". Schema:

```jsonc
{
  "match": { "pkg": "com.android.settings", "activity": null, "title": null, "floating": null },
  "actions": {
    "mode": "float",          // tile | float | fullscreen | maximize
    "workspace": 1,           // optional
    "sticky": false,
    "minW": 480, "minH": 360,
    "width": 900, "height": 640, "center": true,
    "position": "center",     // center | top-left | remember
    "keepAbove": false,
    "titleBar": true
  },
  "priority": 100
}
```

Default rules (shipped):

| App | Rule | Why |
| --- | --- | --- |
| `com.android.settings`, package installer, permission controller | float, center, 70% | They are dialogs in spirit |
| Dialogs, IME, system UI | unmanaged | Not our windows |
| Games / `supportsPictureInPicture` media | fullscreen preferred | Performance and orientation |
| Everything else | tile | The default desktop experience |

Precedence: user rules (highest) → app rules → defaults. The user can create a rule from the window menu: "Keep
this app floating", "Always open on workspace 3", "Remember this size". Rules UI lives in settings (§16).

## 10. Layout engine

### 10.1 Layouts

Per workspace, per display:

1. **Master-stack** (default): one master column, a stack column. Configurable master count (1..3), ratio
   (0.3..0.8), master side (left/right/top/bottom), new windows join the stack.
2. **Dwindle**: each new window splits the largest area alternating axes (Hyprland's default; good for ad hoc).
3. **Grid**: equal cells, rows/cols from count.
4. **Monocle/tabbed**: one window visible, tabs in the top bar; `Meta+Tab` cycles within.
5. **Floating**: no layout; windows keep their rects (the current behaviour, for compatibility mode).

Users cycle layouts with `Meta+L`; each workspace remembers its layout.

### 10.2 Geometry

Definitions: desk area `A = Rect(0, barH, W, H)` (bar overlays; use full display minus nothing when the bar is
hidden), outer gap `o`, inner gap `g`.

Master-stack with `n` windows, master count `m`, ratio `r`:

```
usable = A.inset(o)
if n == 0: return
if n == 1: single = usable
nStack = n - m
masterW = floor((usable.w - g) * r) clamp to [minMasterW, usable.w - minStackW - g]
if nStack == 0: masters share the full width
else:
  for i in 0..m-1: master_i = Rect(usable.left, y_i, masterW, h_i)   // stacked vertically
  for j in 0..nStack-1: stack_j = Rect(masterW + g, y_j, usable.w - masterW - g, h_j)
```

where heights split evenly with gaps. Clamp `r` so every cell respects the largest min width of its windows (fall
back to floating a window that cannot fit, see §10.4).

Dwindle: split the largest rect along the axis with the larger side, alternating per insertion; ratio 0.5 by
default, adjustable with the same ratio actions.

### 10.3 Gaps and padding

`outerGap = 6dp`, `innerGap = 6dp` (compact: 4dp), `smartGaps = true` (no inner gap when a workspace has one
window; no outer gap in monocle/fullscreen). Window chrome (title bar) is part of the window rect: layouts subtract
`titleH` before placing app content, or draw the title bar inside the rect and resize the app to `rect - titleH`.
Recommend: title bar inside the tile, app content below it, so the window is exactly the tile.

### 10.4 Minimum sizes and overflow

Android apps declare `minWidth/minHeight`; the helper reads them from `TaskInfo` (falling back to the top
activity's `WindowLayout`) and the resize policy uses them. Policy when a tile is smaller:

1. Try the next layout with fewer columns (grid) or adjust the ratio. The layout engine does not see
   minimum sizes yet, so this is still open.
2. If still too small: keep the tile. The task gets the whole tile, Android fits the app inside it
   (normally letterboxed at its minimum), and a dashed outline on the click-through stage marks the
   content the app asked for. Because the task covers the tile, the tile is the hit area: clicks in the
   empty margin focus the window.
3. If the platform clamps the task to the app's minimum instead (detected from the reported bounds), float
   the window at that size and offer a "Float" rule in a one-time OSD. Android cannot clip one app's
   window to another's rectangle, so this is the fallback when letterboxing is refused.
4. If the app is not resizeable at all: float it at its preferred size by rule, with the same OSD. A
   "never float" rule keeps it tiled, and the desk stops re-requesting a size the platform refuses.
5. Never silently move it to another workspace.

### 10.5 Animations

- Layout changes animate rects (150ms, decelerate) unless "reduce motion" is on or the helper round trip exceeds the
  budget.
- Open/close: fade+scale 120ms; workspace switch: crossfade 100ms (no sliding; Android windows are re-placed, not
  transformed).
- The stage draws a proxy while animating and commits the real bounds at the end (the existing proxy mechanism).

### 10.6 Per-display configuration

Each display has its own layout state: current workspace, layout, gaps, ratio. The phone display is not managed
(it runs the touchpad/settings at normal Android windowing).

## 11. Workspaces

### 11.1 Model

- Named ordinal workspaces `1..9` (default 5; configurable), each with: windows set, layout, focus memory, layout
  state (ratio, master count), optional name.
- One active workspace per monitor display.
- Membership: every managed window belongs to exactly one workspace (or is sticky: all).
- New windows: rule's workspace, else the active one.
- Workspace metadata persists across desktop restarts; window membership is rebuilt from task ids (best effort).

### 11.2 Switching algorithm

```
switch(from, to):
  save focus + layout state of `from`
  for w in windows(from) where not sticky: hide(w.taskId, true)      // minimize via WindowOrganizer
  for w in windows(to) where not sticky: hide(w.taskId, false)       // restore
  apply layout(to) if dirty
  focus(MRU window on `to`, else bar)
  animate bar indicator
```

- Hide is a minimize, so apps keep running and Android keeps their state.
- The switch is synchronous in the model, asynchronous in the helper: queue operations, coalesce per task, and
  ignore stale responses.
- Sticky windows stay visible on every workspace.
- Special workspace `scratchpad` (`Meta+S`): a single floating window toggled over any workspace (calculator, notes,
  terminal). `Meta+Alt+S` sends the focused window there; it stays visible on every workspace.
- Empty workspace: allowed; on switch, show the bar and nothing else.

### 11.3 What a workspace is not

Not a security boundary, not a separate display, not a saved process state. Apps on other workspaces still run,
still notify, still play audio. Document this.

### 11.4 Multi-display

Later phase: workspaces are per display; `Meta+Shift+1..9` can move a window to a workspace on another display;
`Meta+Ctrl+Shift+arrows` moves the focused workspace to the other display. The phone display is never a workspace
target: windows can be sent to it (`Super+P`) and pulled back (`Super+Shift+P`), and the settings/touchpad live there.

### 11.5 Persistence

`Prefs` keys: `ws.count`, `ws.<n>.name`, `ws.<n>.layout`, `ws.<n>.ratio`, `ws.<n>.masterCount`, `win.<pkg>.ws`,
`win.<pkg>.floatingRect`, `rule.*` (JSON). Export/import as a JSON settings file (later).

### 11.6 Interaction with fullscreen, games, PiP

- Fullscreen windows (games, video) are pinned to their workspace and suspend tiling; the bar is hidden.
- PiP windows are unmanaged and follow Android (they float above everything).
- Split-screen/app pairs are kept as one task group if Android reports them so; otherwise each task is a window.

## 12. Input (Omarchy parity)

This section is verified against Omarchy's actual bindings (`default/hypr/bindings/*.lua`, `keyboard.lua`) and
its manual, not from memory. Omarchy is Hyprland-based: every hotkey sits on a modifier *plane* with one job,
and adding `Alt` is always a variant of the same thing, never something unrelated.

### 12.1 The planes

| Plane | Omarchy job | HyperDesk job |
| --- | --- | --- |
| `Super + key` | The system: windows, workspaces, layouts, core menus | The same |
| `Super + Shift + key` | Apps | The same (launch intents) |
| `Super + Ctrl + key` | Panels and system menus | The same |
| `Super + Ctrl + Alt + key` | Quick actions and notices | The same |
| `Alt + key` | A variant of the same thing | The same |
| `Shift + arrows/Tab` | Move or reverse instead of opening | The same |
| `Ctrl`, `Alt` alone | Apps keep them | Apps keep them |

Legend: **ported** = same key, same intent, implemented · **adapted** = same intent, Android mechanism ·
**deferred** = needs tiling, workspaces, groups, clipboard or multi-display · **n/a** = no Android equivalent.

### 12.2 Menus and help

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+Space` | Omarchy menu | Root menu | ported |
| `Super+Alt+Space` | Apps grid | Apps grid | ported |
| `Super+Escape` | System menu | Android power dialog (`GLOBAL_ACTION_POWER_DIALOG`) | adapted |
| `Super+Ctrl+L` | Lock computer | Lock screen (`GLOBAL_ACTION_LOCK_SCREEN`) | adapted |
| `Super+K` | Show all hotkeys | Keymap overlay | ported |
| `Super+I` / `Super+Shift+I` | Input language / back | IME picker | adapted |
| `Super+D` | Agent dialogue (voice) | Voice command intent (`ACTION_VOICE_COMMAND`) | adapted |
| `Super+Alt+K`, `Super+Ctrl+K` | Tmux / Herdr keys | - | n/a |

### 12.3 Windows and focus

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+Q`, `Super+W` | Close window | Close focused window | ported |
| `Ctrl+Alt+Del` | Close all windows | Close all managed windows (confirm) | adapted |
| `Super+M` | Minimize to dock | Minimize | ported |
| `Super+T` | Toggle tiling/floating | Toggle floating | deferred |
| `Super+J` | Toggle split direction | - | deferred |
| `Super+O` | Pop out: float and pin | Sticky floating window | deferred |
| `Super+F` | Full screen | Fullscreen | ported |
| `Super+Alt+F` | Full width (bar stays) | Maximize | ported |
| `Super+Ctrl+F` | Full screen inside window | Maximize within the desk area | adapted |
| `Super+Arrow` | Focus in direction | Focus in direction | deferred (today the arrows snap) |
| `Super+Shift+Arrow` | Swap window in direction | Swap window in direction | deferred |
| `Super+Left drag` | Move window | Move from anywhere (title bar today) | ported |
| `Super+Right drag` | Resize window | Resize (edge handles today) | ported |
| `Alt+Tab` / `Alt+Shift+Tab` | Cycle windows | Quick switcher | ported |

### 12.4 Layouts and workspaces

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+L` / `Super+Alt+L` | Cycle layout back/forward | Cycle layout | deferred (Phase 3) |
| `Super+1…9/0` | Workspace 1…10 | Workspace 1…10 | deferred (Phase 4; today launches the nth taskbar app) |
| `Super+Shift+1…9/0` | Move window to workspace | Move window | deferred |
| `Super+Shift+Alt+1…9/0` | Move silently | Move without following | deferred |
| `Super+Tab` / `Super+Shift+Tab` | Next/previous workspace | Next/previous workspace | deferred |
| `Super+Ctrl+Tab` | Former workspace | Toggle last workspace | deferred |
| `Super+S` | Scratchpad | Scratchpad window | ported |
| `Super+Alt+S` | Move window to scratchpad | Move to scratchpad | ported |
| `Super+grave` | Quake console | Quake console: a shell over the desktop | ported |
| `Super+Shift+grave` | Move window to Quake | Move to Quake | deferred |
| `Super+wheel` | Scroll workspaces | Scroll workspaces | deferred |

### 12.5 Monitors and scaling

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+Shift+Ctrl+Arrow` | Move window to monitor | Move window to display | deferred (multi-display) |
| `Super+Shift+Alt+Arrow` | Move workspace to monitor | Move workspace to display | deferred |
| `Ctrl+Alt+Tab` | Cycle monitors | Cycle displays | deferred |
| `Super+/` / `Super+Alt+/` | Monitor scaling up/down | Interface size up/down | ported (needs the helper) |
| `Super+Ctrl+Z` / `Super+Ctrl+Alt+Z` | Cursor zoom in/out | - | n/a (Android magnification is a system setting) |

### 12.6 Resizing

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+Minus` / `Super+Equal` | Expand/shrink left | Resize width | ported |
| `Super+Shift+Minus` / `Super+Shift+Equal` | Shrink up / expand down | Resize height | ported |
| `Super+Alt+Minus/Equal` | Same, small steps | Same, 25px | ported |
| `Super+Ctrl+Minus/Equal` | Same, big steps | Same, 300px | ported |
| `Super+Home` / `Super+Alt+Home` | Restore/save width | Restore/remember size | deferred |

The keys are the two right of `0` on the keyboard, whatever the layout prints on them. Use
`KEYCODE_MINUS`/`KEYCODE_EQUALS`, which follow the physical position.

### 12.7 Window groups

`Super+G` group toggle, `Super+Alt+G` move out, `Super+Alt+Tab` cycle and `Super+Alt+1…5` jump are **ported**
as a subset: a group is a set of windows on one workspace that share a single tile, with a tab strip (app
icon, title, close button) in its title bar. The active tab is shown and focused; the rest are parked off
screen the way a workspace parks its windows. `Super+Alt+Tab` opens the overview instead when the focused
window is not grouped. `Super+Alt+Arrow` move in and `Super+Ctrl+Left/Right` move inside a group remain
**deferred**. Groups are session-only: they are keyed by task ids, which do not survive a restart.

### 12.8 Universal clipboard

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+A` | Select all (`Ctrl+A`) | Inject `Ctrl+A` into the focused app | ported |
| `Super+C` | Copy | Inject `Ctrl+C` | ported |
| `Super+X` | Cut | Inject `Ctrl+X` | ported |
| `Super+V` | Paste | Inject `Ctrl+V` | ported |
| `Super+Ctrl+V` | Clipboard manager | Clipboard history | adapted (focused-app capture, §14.3) |

The mechanism is the helper's `key <display> <code> <meta>` with `META_CTRL_ON`. Android text fields support
the standard `Ctrl` shortcuts; apps that do not simply ignore them. Quick settings moved from `Super+A` to
`Super+Ctrl+A` (Omarchy's audio-panel key).

### 12.9 System panels

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+Ctrl+A` | Audio panel | Quick settings (volume, media) | adapted |
| `Super+Ctrl+B` | Bluetooth panel | Bluetooth settings | adapted |
| `Super+Ctrl+N` | Network panel | Wi-Fi settings | adapted |
| `Super+Ctrl+D` | Display panel | Interface size panel | adapted |
| `Super+Ctrl+P` | Power panel | Battery + phone screen | adapted |
| `Super+Ctrl+Alt+D` | Calendar panel | Calendar app | adapted |
| `Super+Ctrl+Alt+E` | World clock | Clock app | adapted |
| `Super+Ctrl+1…9` | Toggle nth bar panel | Toggle nth tray panel | deferred |
| `Super+Ctrl+S` | Share menu | Android share sheet (needs content) | n/a |
| `Super+Ctrl+C` | Capture menu | Screenshot menu | adapted |
| `Super+Ctrl+O` | Toggle menu | Toggle menu | ported |
| `Super+Ctrl+H` | Hardware menu | - | n/a |
| `Super+Ctrl+E` | Emoji picker | IME emoji keyboard | adapted |
| `Super+Ctrl+.` | Transcode media | - | n/a |

### 12.10 Style and toggles

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+Ctrl+T`, `Super+Ctrl+Shift+Space` | Theme menu | Cycle theme (System/Light/Dark) with a toast | ported |
| `Super+Ctrl+W`, `Super+Ctrl+Space` | Background switcher | Cycle wallpaper with a toast | ported |
| `Super+Backspace` | Window transparency | - | n/a (no per-window alpha) |
| `Super+Shift+Backspace` | Window gaps | Toggle gaps | deferred (tiling) |
| `Super+Ctrl+Backspace` | Single-window square aspect | Force a square tile | deferred |
| `Super+Ctrl+Delete` | Toggle laptop display | Phone screen off/on | ported (current panel toggle) |
| `Super+Shift+Space` | Toggle the top bar | Toggle the bar | ported |
| `Super+Ctrl+Alt+F` | Full screen desktop | Hide bar + maximize all | deferred |
| `Super+Ctrl+I` | Toggle idle locking | Android screen timeout? | n/a |
| `Super+Ctrl+Alt+Delete` | Toggle display mirroring | Mirror controls | deferred (multi-display) |

### 12.11 Notifications

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+comma` | Act on latest notification | Open the notification panel | adapted |
| `Super+Shift+comma` | Dismiss all | Clear all notifications | ported |
| `Super+Alt+comma` | Dismiss latest | Dismiss the latest | adapted |
| `Super+Shift+Alt+comma` | Notification history | Notification history | deferred |
| `Super+Ctrl+Alt+comma` | Toggle silencing | Toggle DND | adapted |
| `Super+Ctrl+comma` | Keyboard control | Focus the notification list | deferred |

### 12.12 Capture

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Print` | Screenshot | Screenshot | ported (keyboards with the key) |
| `Super+Ctrl+Alt+C` | Screenshot | Screenshot | ported |
| `Super+Ctrl+C` | Capture menu | Capture menu (screenshot for now) | adapted |
| `Alt+Print` | Screen recording | Screen recording | deferred |
| `Super+Shift+Ctrl+Alt+C` | Record without audio | Record without audio | deferred |
| `Super+Print` | Colour picker | Colour picker | deferred |
| `Super+Ctrl+Print` | OCR to clipboard | - | n/a |
| `Super+Alt+[` / `]` | Webcam overlay size | - | n/a |

### 12.13 Media and adjustments

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `XF86Audio*`, `XF86MonBrightness*` | Volume, mic, brightness | Android handles volume keys; brightness through the display panel | adapted |
| Media keys | Play/next/previous | Media session keys (already in quick settings) | adapted |
| Touchpad toggle key | Toggle touchpad | Open/close the phone touchpad | adapted |

### 12.14 Launching apps

Omarchy binds `Super+Shift+key` (and `Super+Return`) to apps. Android has no fixed app set, so HyperDesk
resolves a standard intent and falls back to the menu with the query typed - never a silent no-op.

| Omarchy | Omarchy action | HyperDesk | Status |
| --- | --- | --- | --- |
| `Super+Return` | Terminal | Termux if installed, else menu `terminal` | adapted |
| `Super+Shift+Return`, `Super+Shift+B` | Browser | `CATEGORY_APP_BROWSER` / `ACTION_VIEW` | adapted |
| `Super+Shift+F` | File manager | `CATEGORY_APP_FILES` | adapted |
| `Super+Shift+N` | Editor | Menu search | adapted |
| `Super+Shift+Q` | Calculator | `CATEGORY_APP_CALCULATOR` | adapted |
| `Super+Shift+C` | Calendar | `CATEGORY_APP_CALENDAR` | adapted |
| `Super+Shift+E` | Email | `CATEGORY_APP_EMAIL` | adapted |
| `Super+Shift+G` | Messenger | `CATEGORY_APP_MESSAGING` | adapted |
| `Super+Shift+M` | Music (Spotify) | `CATEGORY_APP_MUSIC` | adapted |
| `Super+Shift+Y` | YouTube | `ACTION_VIEW` youtube.com | adapted |
| `Super+Shift+X` | X | `ACTION_VIEW` x.com | adapted |
| `Super+Shift+A` | AI (ChatGPT) | `ACTION_VIEW` chatgpt.com | adapted |
| `Super+Shift+P` | Google Photos | `CATEGORY_APP_GALLERY` if present, else menu | adapted |
| `Super+Shift+/` | Password manager | - | n/a |

If no app handles the intent, the menu opens with the search pre-filled.

### 12.15 Mouse

| Input | Action |
| --- | --- |
| Left click | Focus/raise |
| Left drag title | Move (snap previews at edges) |
| Left drag edges | Resize |
| Double-click title | Maximize/restore |
| Right-click title | Window menu |
| Right-click app icon | App/window menu |
| Middle-click app icon | Close the app's windows |
| `Super+left drag` | Move from anywhere in the window |
| `Super+right drag` | Resize from anywhere |
| Wheel on bar | Cycle workspaces |
| Wheel on title | Cycle windows in the stack |
| Drag to top edge | Maximize |
| Drag to left/right edge | Snap half |
| Drag to corner | Snap quarter |
| Drag onto a workspace pill | Move to that workspace |

### 12.16 Touchpad gestures

Omarchy uses three- and four-finger swipes for workspaces, window moves, the menu and the Quake console.
HyperDesk's touchpad gets: three-finger swipe left/right = workspace, three-finger swipe up = menu,
three-finger tap = middle click, four-finger swipe down = show desktop. Deferred until workspaces exist.

### 12.17 Dispatch

```
AccessibilityService.onKeyEvent
  └─ Keymap.match(event)            // exact modifier match, data-driven table
       ├─ binding found → Actions.run(id), consume
       └─ no binding → return false (app gets the key)
```

Modes (menu open, overview open, resize mode) are a stack of keymaps; the top one wins; `Esc` pops.
`Super` tap without a chord opens the menu (Omarchy's logo click analogue). A chord with `Super` that is not
in the table is passed through unless it is a prefix of a known binding.

### 12.18 Reserved and system keys

The desktop never steals: `Ctrl`-only shortcuts, `Alt`-only shortcuts except `Alt+Tab`/`Alt+F4`/`Alt+Print`,
media keys, `Print`, and `Ctrl+Alt+Del` (handled specially). Android's own `Home`, `Recents` and `Back` keep
working (accessibility global actions), and `Esc` means back when no HyperDesk surface is open.

## 13. Overview and switcher

Two surfaces, one data source:

- **Quick switcher (`Alt+Tab`)**: MRU list of the current workspace, icons + titles, keyboard only, commit on Alt
  release (existing).
- **Overview (`Meta+Tab`)**: full-screen on the monitor:
  - Workspace strip at the top (like the bar, but bigger), current highlighted, occupied dots.
  - Grid of live window thumbnails (from `shot`, cached, refreshed on open), with title and app icon.
  - Type to filter by title; `Enter` focuses; `X` or middle-click closes; drag a thumbnail onto a workspace to
    move it; right-click shows the window menu.
  - `Esc` closes; clicking empty space closes.
  - Performance: thumbnails only while the overview is open; capture at most 12 windows, downscaled, one batch per
    open, never during a layout animation.

## 14. Notifications, quick settings, clipboard, screenshots

### 14.1 Notifications

Existing notification listener + toast + quick settings list. Extend: notification center (`Meta+N`) as a list
with per-app grouping, dismiss and clear-all, click opens the app/window, DND toggle. On the monitor, never touch
the phone's own notification shade.

### 14.2 Quick settings

Existing panel: Wi-Fi, Bluetooth, phone screen, screenshot, volume, media keys. Move it to a top-bar tray click;
keep `Meta+Ctrl+A`. Add DND and helper status.

### 14.3 Clipboard history

Android 10+ hands the clipboard only to the app that has focus (or the default IME), and accessibility
services are not reliably exempt. While the panel is open it is read two ways:

- Through the helper (`clip get`): as the shell user it calls the internal `IClipboard` binder service
  directly (the route privileged tools use), so the focused-app rule does not apply. Polled when the panel
  opens and every two seconds while it stays open.
- From the focused overlay itself (a focusable window) as the fallback when the helper is offline or the
  binder call returns nothing.

`Super+Ctrl+V` opens the panel. The last 20 text entries are kept in memory, newest first (never written to
disk), with per-entry delete and clear-all. Click or `Enter` pastes an entry: it becomes the clipboard and the
app gets `Ctrl+V` through the helper, or an accessibility paste when the helper is offline. Not captured:
copies made while the panel is closed (nothing runs in the background), images and other non-text clips.

### 14.4 Screenshots

`Meta+Shift+S` captures the monitor (`shot`), saves to Pictures/Screenshots, toasts. Later: region selection (drag on
the stage), copy to clipboard, open in a viewer. Recording: `screenrecord` via the helper (later).

## 15. Visual language

### 15.1 Tokens

The existing `C` object is the palette: `bg, bar, surface, card, code, field, hover, active, stroke, tip, preview,
accent, text, dim, danger, ok` plus `onAccent`. Light and dark are complete palettes; a theme switch flips one
snapshot state. Add semantic tokens only when a component needs a meaning the palette lacks (`focusRing`,
`wsActive`, `wsOccupied`), never per-screen colours.

### 15.2 Typography

System sans (Roboto/SF/Inter on the phone as available), one scale: 11 (bar small), 12 (body small), 13 (body), 15
(section), 26 (guide title). No custom fonts in v1. Monospace only for code blocks.

### 15.3 Motion

120–170ms, decelerate; no bounce in the desktop chrome (springs only in the taskbar icon lift, existing). Reduce
motion setting disables layout animations. Never animate something the helper has not committed yet.

### 15.4 Window chrome

- Title bar inside the tile: 30dp (compact 26dp), app icon 16dp, title 12sp, minimize/maximize/close on the right
  (24dp buttons), only for the focused window? Recommended: always visible but low-contrast when unfocused.
- Border: 1dp `C.stroke`, focused 1dp `C.accent`.
- Shadow only for floating windows; tiled windows share edges, so no shadow.
- Rounded corners 8dp on floating, 0–4dp on tiled (a shared edge cannot have a radius).
- Focus ring drawn by the stage, not by the app.

### 15.5 Wallpapers

Existing presets with light/dark variants. Workspaces may later have per-workspace wallpapers; not v1.

### 15.6 Accessibility

- Contrast: text on surfaces ≥ 4.5:1 in both themes; accent text only for large text.
- Focus ring visible on every interactive surface, 2dp.
- Everything reachable by keyboard; the palette is the access key.
- Text scales with the chrome scale; respect the system's font scale where Compose allows it.
- Reduce motion respected.

## 16. Settings

The existing settings screen grows sections (each one small):

- **Desktop**: default layout, workspaces count, gaps, bar visibility, top/bottom bar, floating mode.
- **Keybindings** (read-only list in v1, rebinding later).
- **Window rules**: list of rules, add from an app picker, edit mode/workspace/size, reset to defaults.
- **Appearance**: theme (exists), accent (exists), chrome scale/compact, wallpaper (exists), interface size (exists).
- **Input**: mouse speed, focus-follows-mouse, touchpad gestures.
- **Advanced**: helper status, diagnostics dump (workspaces, windows, tasks, display info), restart desktop,
  export/import config (later).

## 17. Architecture

### 17.1 Package layout (target)

```
dev.hyperdesk
├── MainActivity.kt, TouchpadActivity.kt, PairingService.kt   // Android entry points
├── Adb.kt, Notifs.kt, Prefs.kt, Apps.kt, Search.kt            // platform services
├── desk/
│   ├── Desk.kt               // orchestrator: overlays, wiring, lifecycle (today's Desk.kt)
│   ├── wm/
│   │   ├── WindowModel.kt    // Win, states, adoption/reconciliation
│   │   ├── LayoutEngine.kt   // pure geometry: master-stack, dwindle, grid  (unit-testable)
│   │   ├── Workspaces.kt     // membership, switching, persistence
│   │   ├── Rules.kt          // matching, actions, defaults, user overrides
│   │   └── Focus.kt          // MRU, focus changes, stacking requests
│   ├── input/
│   │   ├── Keymap.kt         // bindings table, modes
│   │   ├── Actions.kt        // action registry (shared with palette)
│   │   └── Mouse.kt          // drag/resize state machine
│   └── ui/
│       ├── Theme.kt          // C, DeskTheme (moved out of Ui.kt)
│       ├── Bar.kt            // top bar
│       ├── Palette.kt        // launcher
│       ├── Overview.kt       // overview/switcher
│       ├── Chrome.kt         // title bars, focus ring, stage
│       ├── Panels.kt         // quick settings, notifications, menus
│       └── Widgets.kt        // Label, Pill, HoverBox, Glyph (today's Ui.kt)
└── shell/ShellClient.kt, ShellServer.kt
```

This is a target, not a big-bang rewrite. Each phase moves the code it touches and leaves the rest compiling.

### 17.2 State and data flow

- One `DesktopState` (Compose state holder) owned by `Desk`: windows, workspaces, focus, layout config, UI surfaces
  (palette open, overview open, mode).
- UI reads state and calls `Actions`; actions mutate state and enqueue helper operations. Never call the helper
  directly from a composable.
- The helper is the only authority for real bounds; the model is the desired state. Reconcile on every `tasks`
  response (§9.4).
- All UI mutations on the main thread (Compose); helper callbacks posted to the main thread (`handler.post`).

### 17.3 Helper IPC

- `ShellClient.request(cmd, vararg args, onResult)` is asynchronous and ordered per socket.
- Add an operation queue with coalescing: per task, only the latest pending geometry wins; workspace hide/show is
  ordered per task; close/cancel pending ops for a task when it dies.
- Timeouts and retries: if the helper disconnects mid-op, mark state unknown and reconcile when it reconnects.
- Never block the UI thread on the helper.

### 17.4 Key dispatch

`DeskService.onKeyEvent` → `Keymap` → `Actions`. The keymap is data, not an `if` chain. Keys not matched return
`false`. Modes push/pop maps. The palette and overlays receive text through their own Compose focus when open; the
global map is suppressed while a text field is focused (except `Esc`/`Meta`).

### 17.5 Performance budgets

| Budget | Target |
| --- | --- |
| Layout computation | < 2ms for 20 windows |
| Overlay frame | 60fps on the monitor; no allocations in `onDraw` |
| Helper calls | ≤ 10/s steady state, burst on layout changes |
| Thumbnails | only overview/switcher, ≤ 12, downscaled, cached per open |
| Key to action | < 16ms for UI actions, < 100ms to helper ack |
| Memory | no bitmap leaks; recycle thumbnails when surfaces close |

### 17.6 Persistence

`Prefs` (SharedPreferences) for everything user-facing; JSON for rules and exported config; no files beyond the
wallpaper photo and exports.

## 18. Edge cases and failure modes

These are the stones. Every one needs a defined behaviour and, where possible, a test.

**Windows and tasks**
- Task id reuse after an app dies: identify by id + package + activity; stale entries dropped.
- App refuses resize: float at preferred size, toast once, rule created optionally.
- App relaunches on resize (config change): remembered state may be lost; do not resize repeatedly in a loop - apply
  once per layout change, debounce.
- Dialog activity belonging to a tiled app: appears as its own task/window; rule to float dialogs.
- Multiple windows of the same app: distinct tasks, each a window; taskbar grouping by package.
- Split screen/app pair: one root task with two activities; treat as one window group or exclude from tiling.
- PiP: unmanaged, always on top; no title bar.
- Games with fixed orientation/fullscreen: fullscreen by rule; never tile; bar hidden.
- DRM/secure windows: thumbnails come back black - show the app icon instead.
- Permission dialogs and IME: unmanaged system windows, never hidden by workspaces.

**Display and dock**
- Monitor connect/disconnect while running: rebuild desk (existing `syncDisplays`), restore windows to phone or close
  gracefully.
- Android 17 mirroring vs virtual display: the bridge path must keep the same workspace model.
- Display density change: desk restarts (existing); warn about a 700ms flicker.
- Secondary monitor: workspaces per display; move operations.
- Rotation of the phone display while docked: phone UI only.
- Very high DPI or very low DPI monitor: chrome scale presets, clamp.
- Display sleep/wake, screen off while docked: pointer and key handling paused; resume on wake.

**Helper**
- Helper offline: windows still managed by accessibility where possible; tiling disabled with a banner; bar shows a
  red dot; palette action "Start helper".
- Helper dies mid-layout: pending ops cancelled, state reconciled on reconnect.
- Wireless debugging disconnects after reboot: helper auto-start fails quietly (existing), UI explains.
- Shell command fails (ROM differences): feature degrades, log a diagnostic, no crash.
- HyperOS kills the service/app: restart logic (existing), workspace state restored from Prefs.

**Input**
- IME steals keys: global map suppressed while a text field has focus except Esc/Meta.
- Sticky Meta/Alt after a chord: reset on window focus change.
- Keyboard repeats: only repeatable actions repeat (resize, ratio, workspace next).
- Multiple keyboards/mice: merge; track input device for "hardware keyboard attached".
- Touchpad disconnected while dragging: cancel drag and release buttons.
- Modifier stuck after app switch: clear all keys on focus change.

**Model and layout**
- Zero windows, one window, more windows than fit: define all.
- Workspace with only sticky windows.
- Window minimized by the user while tiled: remove from layout, reflow.
- Window moved by the user while tiled: switch it to floating (threshold), do not snap it back.
- Layout with min-size violations: §10.4.
- Rotation of a window inside a tile: the app may letterbox; the tile stays.
- Workspace switch during an animation: cancel animation, commit model, queue.
- Rapid workspace switching: coalesce, final state wins.

**Lifecycle**
- Process death: Prefs restore; tasks re-adopted; workspace membership by package remembered.
- Accessibility service disabled: everything falls back to plain Android; UI explains.
- App uninstalled while open: window disappears; clean model.
- Low memory: thumbnails dropped first.

## 19. Security and privacy

- The accessibility service reads window metadata and key events only to implement the desktop; it never stores
  screen content or keystrokes, and no clipboard data leaves the device.
- The ADB pairing key stays on the phone; uninstalling removes it (documented).
- No analytics, no network except the phone's own Wireless debugging (existing invariant).
- Clipboard history (if implemented) is in-memory or local, clearable, and documented.
- Window rules and config are local files.
- The helper runs with shell uid by design; commands are a fixed surface, never arbitrary user input without
  review.

## 20. Compatibility matrix

| Surface | v1 target | Later |
| --- | --- | --- |
| Android 16 (HyperOS 3), physical monitor | Primary | |
| Android 17 (HyperOS 4), virtual display bridge | Primary | |
| Xiaomi 15 Ultra (tested device) | Primary | |
| Other HyperOS devices | Best effort | |
| Emulator (API 36 x86_64) | Development only | |
| Multiple monitors | Not v1 | Phase 6 |
| Touchscreen monitor | Not v1 | Phase 6 |
| Hardware keyboard / mouse | Required-ish | |
| Bluetooth keyboard | Supported | |
| Game controllers | Pass through | |

## 21. Phases and PR slices

Each slice is a PR from `experimental` (see `docs/WORKFLOW.md`), builds, and is demoable.

**Phase 0 - quick wins (do first)**
- 0.1 Remove the platform action bar: a `HyperDeskTheme` without `windowActionBar`, applied to MainActivity.
  Acceptance: no "HyperDesk" strip; Compose content starts at the status bar; light/dark still correct.
- 0.2 Compact chrome: a `compact` token set for bar/title bar/menus/paddings, auto by resolution, manual override.
  Acceptance: at 1080p the taskbar is ≤ 34dp and menus ≤ 13sp text.
- 0.3 Auto-hide taskbar with a top reveal strip. Acceptance: hidden after 3s of no pointer near it; reveal on hover.
- 0.4 Interface size presets 70/85/100 and a default from resolution. Acceptance: 1080p looks normal without the helper.

**Phase 1 - top bar**
- Bar overlay with workspace pips (one workspace), focused title, tray, helper dot; replaces the bottom taskbar
  behind a setting; quick settings and notifications open from it.
- Acceptance: all current taskbar functions reachable; bar auto-hides; no bottom bar in default mode.

**Phase 2 - command palette**
- Action registry, palette overlay (`Meta`), app/action/settings search with ranking, keyboard + mouse.
- Acceptance: every desktop action has an id; palette replaces the start menu; `>`, `@`, `=` prefixes work.

**Phase 3 - tiling engine**
- Pure `LayoutEngine` (master-stack, dwindle, grid), window model, apply/restore, min-size policy, toggle floating,
  `Meta+arrows` focus/move/resize remap with snap on `Meta+Alt`.
- Acceptance: 1, 2, 3, 5 windows tile correctly at 1080p; a non-resizeable app floats; unit tests for geometry.
- Feature flag: "Tiling (beta)", default on for ≥ 1080p displays, off for smaller.

**Phase 4 - workspaces**
- Workspace model, switching via hide/show, bar pips, `Meta+1..9`, sticky, scratchpad, persistence.
- Acceptance: 5 workspaces with apps keep running; switching < 300ms perceived; state survives desktop restart.

**Phase 5 - rules and overview**
- Rule engine + defaults + settings UI; overview grid with thumbnails; drag to workspace.
- Acceptance: settings float centered; a rule can pin an app to workspace 2; overview opens < 400ms.

**Phase 6 - polish**
- Clipboard (if feasible), gestures on the touchpad, region screenshot, multi-display moves, keybinding editor,
  config export/import, accessibility pass, animations tuning.

## 22. Open questions (need decisions)

1. **Default mode at launch**: tiling by default, or floating until the user opts in? Recommendation: tiling on
   displays ≥ 1080p, floating below.
2. **Bar position and survival of the bottom taskbar**: top bar only, or top + optional bottom? Recommendation: top
   only after parity.
3. **Workspace count**: 5 or 9 default? Recommendation: 5, configurable 1–9.
4. **Keymap migration**: breaking `Meta+arrows` snap is significant for existing users. Recommendation: do it in
   Phase 3 with an in-app "what changed" note and `Meta+Alt+arrows` as compatibility.
5. **Palette name**: "Launch", "Desk", "Command"? Recommendation: "Command palette" in docs, no visible name.
6. **Clipboard feasibility**: spike before promising it.
7. **Rules UI in v1 or defaults only?** Recommendation: defaults in Phase 3, UI in Phase 5.
8. **Title bars**: always visible or only on focus/hover? Recommendation: always, low contrast when unfocused.
9. **Do we keep the start-menu grid anywhere?** Recommendation: no; the app grid lives in the palette's "all apps".
10. **Multi-monitor**: when? After the core is solid (Phase 6).

## 23. Glossary

- **Desk**: the whole desktop on one display.
- **Stage**: the full-screen click-through layer that paints wallpaper, shadows, borders and title bars.
- **Slice**: a set of commits turned into a PR from `experimental`.
- **Helper**: the shell helper (`ShellServer`) started through `app_process`.
- **Task**: Android's unit of an app's window stack.
- **Tile**: a window whose bounds are owned by a layout.
- **Workspace**: a virtual desktop grouping windows.
- **Chrome**: everything HyperDesk draws that is not app content.
- **Rule**: a per-app policy for mode, workspace and size.
