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
- **Dock/taskbar**: not persistent. The current bottom taskbar becomes the top bar's app section; see §7.3.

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

## 7. The top bar

### 7.1 Anatomy (left to right)

| Zone | Content | Notes |
| --- | --- | --- |
| Workspaces | `1 2 3 …` pills, active filled, occupied dot, urgent/attention blink | Click to switch, wheel to cycle, `Meta+Shift+click` moves focused window |
| Focused window | App icon + title (ellipsized) | Click opens overview with the window selected; middle-click closes |
| Spacer | | Lets the title breathe |
| Tray | Notification badge, Wi-Fi, Bluetooth, battery %, clock | Click opens quick settings; clock click opens calendar? (later) |
| Helper status | Small dot: green connected, amber starting, red offline | Click shows the reason |

### 7.2 Behaviour

- Height 30dp (compact 26dp), full width, translucent-free solid `C.bar` with a 1px bottom `C.stroke`.
- Auto-hide per §6.3; when hidden, a 1dp reveal edge at the top.
- The bar is an overlay window on the monitor, drawn by Compose like the current taskbar.
- Right-click a workspace pill: move workspace to display, rename (later), close all windows on it (with confirm).
- Drag a window title onto a workspace pill: move that window there (with preview).
- Alt+drag a workspace pill: reorder workspaces (later).
- The bar never steals focus on hover; clicks focus it only while a menu is open.

### 7.3 What happens to the current taskbar and start menu

- The taskbar's app buttons move into the top bar's focused-window zone plus the palette and `Meta+1..9`.
  Recommended default: top bar only. Keep the bottom taskbar as a settings option until the top bar has feature
  parity, then remove it.
- The start menu becomes the command palette (§8). No grid of apps as the primary surface.

## 8. Launcher: the command palette

### 8.1 Why a palette

A grid of app icons wastes space and needs a mouse. A palette is keyboard-first, searchable, and can hold apps,
actions and settings in one list. It is the Android equivalent of Hyprland's launcher, GNOME's search and
Windows' Run/PowerToys in one.

### 8.2 Opening and modes

- `Meta` (tap) opens the palette; `Meta` again or `Esc` closes it. `Meta+Space` also opens it for people who hold.
- The query is a single text field. Prefix modes:
  - `>` actions only (`> tile`, `> close`, `> theme light`)
  - `/` files (later, via SAF)
  - `=` calculator (exists in `Search`)
  - `@` settings screens (`@wifi`, `@display`)
  - plain text: apps + actions + settings + web + sums, ranked.
- The window shows 8–10 rows, centered horizontally, top third of the desk, width 640dp max, no title.

### 8.3 Results and ranking

Score = fuzzy match quality × source weight + recency + frequency + pinned. Sources: installed apps (with actions:
open, new window, pin to workspace, app info, uninstall), desktop actions, settings intents, web fallback,
calculator. Always show at most one web row and one calculator row. Empty query: pinned + recent + "all apps in
alphabetical order on scroll".

### 8.4 The action registry

Every desktop capability is an `Action(id, title, keywords, icon, run)`. Keybinds, palette rows, bar buttons and
context menus all call the same registry. This is the single source of truth for "what the desktop can do" and it
makes the keymap configurable later.

Initial registry (ids): `palette`, `overview`, `quick-settings`, `notifications`, `workspace.next/prev/N`,
`window.focus.{dir}`, `window.move.{dir}`, `window.resize.{dir}`, `window.close`, `window.float`, `window.maximize`,
`window.minimize`, `window.fullscreen`, `window.sticky`, `layout.cycle`, `layout.master-count.inc/dec`,
`layout.ratio.inc/dec`, `workspace.move-to.N`, `screenshot`, `theme.light/dark/system`, `desktop.restart`,
`settings.open`, `helper.start`.

### 8.5 Keyboard and mouse behaviour

- Type to filter; `↑/↓` or `Ctrl+j/k` to move; `Enter` runs; `Shift+Enter` runs as new window (where it applies);
  `Esc` closes; `Tab` completes; hover selects; click runs; right-click shows secondary actions.
- The palette is an overlay on the monitor; typing goes to it, not to the focused app. It dismisses on outside click.
- While the palette is open, the IME on the phone appears if no hardware keyboard is attached (`imepolicy`).

### 8.6 Empty states

"Nothing matches" with the closest 3 app names, and a hint for `> actions`, `@ settings`, `= math`.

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

Android apps declare `minWidth/minHeight`. Policy when a tile is smaller:

1. Try the next layout with fewer columns (grid) or adjust the ratio.
2. If still too small: keep the tile but letterbox the app at its min size (centered, clipped), indicating overflow.
3. If the app is not resizeable at all: float it at its preferred size by rule, with a toast the first time.
4. Never silently move it to another workspace.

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
  terminal).
- Empty workspace: allowed; on switch, show the bar and nothing else.

### 11.3 What a workspace is not

Not a security boundary, not a separate display, not a saved process state. Apps on other workspaces still run,
still notify, still play audio. Document this.

### 11.4 Multi-display

Later phase: workspaces are per display; `Meta+Shift+1..9` can move a window to a workspace on another display;
`Meta+Ctrl+Shift+arrows` moves the focused workspace to the other display. The phone display is never a workspace
target except for the settings/touchpad.

### 11.5 Persistence

`Prefs` keys: `ws.count`, `ws.<n>.name`, `ws.<n>.layout`, `ws.<n>.ratio`, `ws.<n>.masterCount`, `win.<pkg>.ws`,
`win.<pkg>.floatingRect`, `rule.*` (JSON). Export/import as a JSON settings file (later).

### 11.6 Interaction with fullscreen, games, PiP

- Fullscreen windows (games, video) are pinned to their workspace and suspend tiling; the bar is hidden.
- PiP windows are unmanaged and follow Android (they float above everything).
- Split-screen/app pairs are kept as one task group if Android reports them so; otherwise each task is a window.

## 12. Input

### 12.1 Modifiers

- **Meta (Super)** is the desktop modifier, as in Hyprland and Windows.
- **Alt** stays app-level (`Alt+Tab`, `Alt+F4`, app menus) plus mouse move.
- **Ctrl** is never consumed by the desktop except `Ctrl+Alt+...` emergency combos.
- **Meta tap** (press and release without a chord) opens the palette; **Meta held** + key is a binding. The current
  `metaAlone` logic already does this for the start menu; it moves to the palette.
- Key events are filtered by the accessibility service (`canRequestFilterKeyEvents` is already set), which only
  receives them while the service is enabled and never while the IME owns the key.

### 12.2 Default keymap

Direction is `←/→/↑/↓` with `H/J/K/L` not bound (vim users can rebind later).

| Action | Keys | Notes |
| --- | --- | --- |
| Palette | `Meta` tap, `Meta+Space` | Replaces the start menu |
| Overview | `Meta+Tab` | Window grid of the workspace |
| Quick switcher | `Alt+Tab` / `Alt+Shift+Tab` | MRU windows, release Alt to commit (existing) |
| Quick settings | `Meta+A` | Existing |
| Notifications | `Meta+N` | New: notification center |
| Clipboard history | `Meta+V` | Phase 6, feasibility §14.3 |
| Screenshot monitor | `Meta+Shift+S` | Existing |
| Fullscreen toggle | `Meta+F`, `F11` | Existing |
| Show desktop | `Meta+D` | Toggle minimize all / restore |
| Settings | `Meta+comma` | Opens HyperDesk settings |
| Workspace N | `Meta+1..9` | Replaces "taskbar app N" |
| Move window to workspace N | `Meta+Shift+1..9` | |
| Move window to workspace N silently | `Meta+Ctrl+Shift+1..9` | Does not follow the window |
| Next/prev workspace | `Meta+wheel`, `Meta+bracketleft/right` | Mouse and keyboard |
| Last workspace | `Meta+grave` when not in overview | Toggle |
| Focus direction | `Meta+arrows` | **Changes current snap binding** |
| Move window direction | `Meta+Shift+arrows` | Swap with neighbour / reorder |
| Resize (floating) / ratio (tiling) | `Meta+Ctrl+arrows` | Repeat works |
| Snap left/right/max (floating) | `Meta+Alt+arrows` | Keeps the old muscle memory |
| Toggle floating | `Meta+T` | |
| Maximize/restore | `Meta+M` | |
| Minimize | `Meta+H` | "Hide" |
| Close window | `Meta+W`, `Alt+F4` | |
| Cycle layout | `Meta+L` / `Meta+Shift+L` | Master-stack → dwindle → grid → monocle |
| Master count +/− | `Meta+Ctrl+]` / `[` | Master-stack only |
| Pin/sticky | `Meta+P` | Across workspaces |
| Scratchpad | `Meta+S` | Toggle floating scratch window |
| Phone screen off | `Meta+Shift+P` | Existing panel toggle |
| DND toggle | `Meta+Shift+D` | |

Reserved and never bound by the desktop: `Ctrl+C/V/X/Z/...`, anything with `Ctrl` only, `Escape` (except cancel
palettes/modes/fullscreen), `Enter` (app), `Alt+Tab` is special-cased as above.

### 12.3 Dispatch path

```
AccessibilityService.onKeyEvent
  └─ Keymap.match(event) → Action?  (exact modifier match, key down only, repeat-aware)
       ├─ consumed by desktop → run action, return true
       └─ not matched → return false (app gets it)
```

Modes (e.g. resize mode) are a stack of keymaps: the top map wins. `Esc` pops. A visible indicator shows the mode.
Emergency escape: `Meta+Esc` closes all desktop surfaces (palette, overview, menu, fullscreen) and returns to apps.

### 12.4 Mouse bindings

| Input | Action |
| --- | --- |
| Left click | Focus/raise window; click bar/menus normally |
| Left drag title | Move window (snap previews at edges, drop on workspace pill) |
| Left drag edges/corners | Resize (existing handles) |
| Double-click title | Maximize / restore |
| Right-click title | Window menu (existing layout list) |
| Right-click taskbar/app icon | App/window menu (existing) |
| Middle-click app icon | Close the app's windows (existing) |
| Wheel on desktop | Scroll workspace if `Meta` held, else nothing |
| Wheel on bar | Cycle workspaces |
| Wheel on window title | Cycle windows in the stack (raise next) |
| `Alt+left drag` | Move from anywhere in the window |
| `Meta+right drag` | Resize from anywhere |
| Drag to top edge | Maximize |
| Drag to left/right edge | Snap half |
| Drag to corner | Snap quarter |
| Drag onto a workspace pill | Move to that workspace |

Pointer confinement: the helper binds external mice to the monitor display while docked (existing `mouse`); the
phone touchpad drives the virtual pointer (`pointer_*`).

### 12.5 Touch and the phone

- Phone as touchpad: one finger pointer, tap click, double-tap-hold drag, two-finger scroll, two-finger tap right
  click (existing).
- Add gestures: three-finger swipe left/right = workspace, three-finger swipe up = overview, three-finger tap =
  middle click. Implement on the touchpad's `PadView` (it already tracks fingers).
- Touchscreen on the monitor (if the display supports it): tap focuses, drag title moves; edge swipe up = overview.
- The IME: keyboard-on-demand already exists (`autoKeyboard`, `imepolicy`); the palette always brings it up.

### 12.6 IME handling

- The IME is a system window on the phone display by default; HyperDesk hides it from the monitor while docked
  (existing `imepolicy`).
- When the focused monitor window has an editable field and no hardware keyboard is attached, the phone's IME
  appears; typed text goes through the app's normal input connection.
- The palette uses the same path.
- Physical keyboard: no IME; `Enter` goes to the app.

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
keep `Meta+A`. Add DND and helper status.

### 14.3 Clipboard history

Feasibility is the open question: Android 10+ restricts clipboard reads to the focused app or the default IME.
Accessibility services are not reliably exempt. Plan:

1. Research (spike): can `DeskService` read `ClipboardManager` while a monitor app or our overlay has focus?
2. Fallback: a small focused overlay reads the clipboard when the user opens `Meta+V`; history is captured only for
   copies made while the clipboard palette is open (weak), or
3. Fallback: the helper can read via `service call clipboard` on some builds - not reliable, do not ship it.
4. If none works: drop clipboard history from v1 and keep paste (helper `text`), documenting why.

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
