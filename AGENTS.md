# AGENTS.md

Instructions for coding agents working in this repository.

## What this is

HyperDesk is an Android app (Kotlin, Jetpack Compose, minSdk 33, targetSdk 35) that turns an external
monitor on Xiaomi HyperOS phones into a desktop, without root. It is three things at once:

- an accessibility service (`DeskService`) that draws the taskbar, menus and window frames as overlays,
- a shell helper (`shell/ShellServer`) started through `app_process` from the APK, which moves windows,
  keeps the mouse on the monitor and provides the virtual mouse,
- an on-device ADB client (`Adb.kt`) that pairs with the phone's own Wireless debugging for setup.

Read `README.md` (features and how it works), `ROADMAP.md` (what is verified on a device) and
`docs/WORKFLOW.md` (branches and PRs) before changing anything substantial.

## Branches and commits

- `main` only mirrors `origin/main`. **Never commit, merge or push directly to `main`.**
- Work on `experimental` (long-lived). One self-contained change per commit, prefixed `fix:`, `feat:`,
  `build:`, `docs:`, `refactor:`, `perf:`, `test:` or `chore:`.
- Keep every commit buildable and reviewable on its own; unrelated formatting churn goes in its own commit.
- Before opening a PR, run `scripts/sync-main.sh`, then slice the commits with
  `scripts/pr-slice.sh pr/<topic> <commit>...` (add `--pr` to push and open a draft PR). See
  `docs/WORKFLOW.md` for stacked PRs and cleanup.
- Add user-visible changes under `## [Unreleased]` in `CHANGELOG.md` (Keep a Changelog style).
- `AGENTS.md` is agent tooling that lives on `experimental` only: never include it in a PR slice (the slicing
  script refuses it). Keep its commits separate from code changes.
- Never force-push a shared branch, and never rewrite `main` or `experimental` history that has been pushed.

## Build and run

JDK 17 is required (the Android Gradle plugin does not support newer majors). The Android SDK path
comes from `local.properties` (`sdk.dir=...`, git-ignored; create it if missing).

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk        # or any JDK 17
./gradlew :app:assembleDebug                          # app/build/outputs/apk/debug/app-debug.apk
scripts/build.sh                                     # build, install on a connected phone, restart the helper
scripts/build.sh --no-install                         # build only
```

There are no unit or instrumented tests yet. Verify a change by building, installing and exercising it:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.hyperdesk/.MainActivity
adb logcat -d | grep -E 'FATAL|AndroidRuntime'
```

### Emulator

The default APK is arm64-v8a only (every supported phone is ARM), which an x86_64 emulator cannot load.
Build for one with the ABI override:

```bash
./gradlew :app:assembleDebug -PhyperdeskAbis=x86_64
```

On the development workstation two AVDs exist: `hyperdesk_phone` (1080×2400 phone) and
`hyperdesk_desktop` (3840×2160 desktop profile). Start one headless with:

```bash
~/Android/Sdk/emulator/emulator -avd hyperdesk_phone -no-window -no-audio -no-snapshot -gpu swiftshader_indirect &
adb wait-for-device
```

A monitor can only be simulated partially in the emulator; window management, the shell helper and
real multi-display behaviour need a physical phone.

## Code map

| File | Role |
| --- | --- |
| `MainActivity.kt` | Compose settings screen and first-run setup guide |
| `DeskService.kt` | Accessibility service: overlays, window tracking, lifecycle |
| `Desk.kt` | The desktop itself: taskbar, start menu, window frames, shortcuts |
| `shell/ShellServer.kt` / `shell/ShellClient.kt` | Helper running as the shell user / the app's Binder client |
| `Adb.kt` | Wireless-debugging pairing and provisioning |
| `Bridge.kt` | Full-screen host for the virtual display on Android 17 |
| `Decor.kt`, `Overlay.kt`, `Notifs.kt`, `Prefs.kt`, `Search.kt`, `Apps.kt`, `TouchpadActivity.kt`, `Ui.kt` | Desktop pieces, notifications, preferences, search, app list, touchpad, shared UI |
| `scripts/` | adb-based development scripts (see README) |
| `docs/` | Workflow and release documentation |

## Constraints that are easy to break

- **Do not enable R8/minification.** `ShellServer` is started by class name through `app_process`, and the
  ADB client relies on reflection; renaming or removing classes breaks both. Keep class names and
  `AndroidManifest.xml` component names stable.
- **One app ID** (`dev.hyperdesk`) for debug and release on purpose: two copies would both try to run the
  desktop on the monitor. Do not add an applicationId suffix for debug builds.
- **Keep the APK arm64-v8a by default.** The override exists for emulators only; releases and CI must keep
  the arm64 default so the TLS library copies stay out of the APK.
- **Privacy is a feature.** No analytics, no telemetry, and no network access except to the phone's own
  Wireless debugging. Do not add third-party SDKs that phone home.
- **No root.** Everything goes through documented settings, the accessibility service and the shell helper.
- Keep compatibility with both HyperOS 3 / Android 16 and HyperOS 4 / Android 17 (the Android 17 path
  uses a virtual display; see `Bridge.kt`).
- Version name/code are derived from git tags (`docs/RELEASE.md`); never hardcode them.

## Work log (newest first)

Keep this current: after a chunk of work, add a short entry here (what changed, what was verified, what is
still open) so a fresh context can pick it up. Details live in `docs/DESKTOP.md` and the git history.

### 2026-12-15 - Streamlined 2-step setup guide and Dynamic default theme

Committed and pushed on `experimental`:

- **2-step setup guide** (`MainActivity.kt`, `PairingService.kt`, `README.md`): collapsed the 4-step guide
  into **Set up** → **Start using** with a Shizuku 1-tap card, compact Wi-Fi/Developer options prerequisites,
  numbered heads-up pairing steps, a single **Other ways to pair** disclosure, auto-advance + `guide_ready`
  handoff from `PairingService`, and updated quick-start shortcuts/tips (`Keymap.kt`-aligned).
- **Dynamic default theme** (`Themes.kt`, `Ui.kt`, `MainActivity.kt`, `scripts/gen-themes.py`, `ThemesTest.kt`):
  changed `Themes.DEFAULT` to `Themes.DYNAMIC` (with `Themes.FALLBACK = "tokyo-night"` for context-free init)
  and synced system bar contrast via `LaunchedEffect(C.dark)` inside `DeskTheme`.

Verified: `:app:testDebugUnitTest` (9 suites, 94 tests), `:app:assembleDebug` with JDK 17, and installed/verified on `af3c5db2`.

### 2026-12-15 - Heads-up Wireless ADB pairing, Shizuku bridge, Quick Settings tile

Committed and pushed on `experimental`:

- **Effortless heads-up pairing** (`PairingService.kt`, `Adb.kt`, `MainActivity.kt`, `AndroidManifest.xml`):
  event-driven `adb_pairing` heads-up notification (`RemoteInput`) triggered instantaneously by
  `Adb.onPairingFound` (verifying `isPortListening` and host match — no polling, no `PairingReceiver`, no
  split screen needed); deep-links straight to Wireless debugging (`toggle_adb_wireless` on HyperOS, QS
  tile preferences elsewhere) and requests `POST_NOTIFICATIONS` + `NEARBY_WIFI_DEVICES` (SDK 36) /
  `ACCESS_LOCAL_NETWORK` (SDK 37). Removed redundant `Helper & ADB` settings toggles (`AdbOffline` hotspot,
  Classic TCP toggle, phantom-kill toggle).
- **Zero-dep Shizuku / Shizuku-Next bridge** (`ShizukuBridge.kt`, `BinderContainer.java`, `aidl/moe/shizuku/server/*.aidl`):
  push-driven `ShizukuBridgeProvider` (`dev.hyperdesk.shizuku`), optional 1-tap authorization and provisioning/helper
  start fast-path in `Adb.kt` and `MainActivity.kt` with zero external Gradle dependencies.
- **Wireless ADB reliability** (`Adb.kt`, `AdbSupport.kt`, `WirelessPortFinder.kt`, `AdbSupportTest.kt`):
  boot-scoped port caching, `service.adb.tls.port` / loopback probe fast-path, Android 17 (`SDK 37`)
  debug-switch redaction handling, serialized mDNS pairing/connect resolution with ref-counted
  `watchPairingPort`/`stopWatching`, and exponential retry backoff.
- **Hardening & Quick Settings** (`MainActivity.kt`, `DeskTileService.kt`, `BootReceiver.kt`, `DeskService.kt`):
  "Hide Developer options" toggle under Behaviour (with dynamically enabled `BootReceiver`), and Quick
  Settings tile to pause/resume `DeskService` while preserving other accessibility services.

Verified: `:app:testDebugUnitTest` (including `AdbSupportTest`), `:app:assembleDebug` with JDK 17, and
installed/launched on `af3c5db2`.
Still open: on-device UI walkthrough of the heads-up pairing notification and Shizuku-Next handoff.

### 2026-12-15 - Touchpad overhaul, Omarchy UI parity, nav hotkeys, dynamic light themes, adaptive icons

Committed and pushed on `experimental`:

- **Touchpad & Landscape split keyboard** (`TouchpadActivity.kt`, `LandscapeKeyboard.kt`, `TouchpadMath.kt`):
  continuous sensitivity/scroll sliders, acceleration curve, natural & inertial scroll, multi-finger tap/drag,
  pinch-to-zoom, edge swipes, haptics, landscape keyboard + right-hand trackpad (plus full-width `Pad` mode
  and taller thumb mouse buttons), buttonless OLED Blackout with corner wake, and Bayer 4×4 pixel-dither
  feedback.
- **Omarchy parity & Settings** (`MainActivity.kt`, `TouchpadActivity.kt`): sharp `0dp` monospace UI,
  inline titled separators, no rounded cards.
- **Desktop navigation, rules & fixes** (`Desk.kt`, `DeskService.kt`, `Keymap.kt`, `Rules.kt`,
  `LayoutEngine.kt`, `ShellServer.kt`, `Ui.kt`): `Super+Backspace` Back, `Super+H` Home,
  `Super+Ctrl+Tab` Overview, grouped multi-chord shortcut lists (`Super+K` / Settings), per-app DPI & max-width
  rules, fixed tiled window resizing bounds and cross-display moves, and idle CPU/battery reductions.
- **Dynamic Material You theme** (`Themes.kt`): fixed Android `system_*` shade mapping so Light/Dark
  Dynamic themes render accurate palettes (`ThemesTest.kt`).
- **Light & Dark adaptive icons** (`AppIcon.kt`, `AndroidManifest.xml`, `mipmap-*`): explicit
  `.LauncherLight` / `.LauncherDark` `<activity-alias>` switching triggered by `DeskService` configuration
  changes and `Prefs.iconMode` (`Auto | Light | Dark` in Settings → Look), solving Xiaomi HyperOS ignoring
  `-night` icon qualifiers.

Verified: `:app:testDebugUnitTest`, `:app:assembleDebug`, and on-device testing on `af3c5db2` (including
HyperOS home screen icon switching across Light/Dark UI modes).

### 2026-12-14 - Sprint 6: animations, arrangeable bar, resize policy

Merged into `experimental` (3 commits, not pushed yet):

- **Window animations**: a new window fades and grows its chrome open (120 ms) after the helper commits
  the bounds; the maximize transition is bar-aware and keeps the title bar/tabs; a "Reduce motion" setting
  turns it all off. The workspace crossfade was deliberately skipped: it would fade only our chrome while
  Android moves the real windows.
- **Arrangeable bar**: the bar can sit at the top or the bottom and every overlay and geometry follows it;
  widgets are drag-reorderable within their section, persisted and resettable. Left/right edges are
  documented as unsupported (the strip is horizontal).
- **Resize policy**: the helper reports each task's declared minimum. A window whose minimum exceeds its
  tile gets a dashed overflow outline and a one-time OSD with a Float action that writes a rule. When the
  platform clamps the task anyway it floats at its size instead; a never-float rule or an explicit tile
  wins. `LayoutEngine.letterbox` has unit tests.

Verified: each branch compiled alone; the merged tree passes all unit tests and `:app:assembleDebug` with
JDK 17. Still open: runtime verification on a device for this whole wave.

### 2026-12-14 - Sprint 5: config export, window rules, rebinding, multi-display

Merged into `experimental` (4 commits, not pushed yet):

- **Config export/import** (Settings -> Configuration): versioned JSON through SAF, validated and applied to
  the running desk. The Wireless debugging pairing and the ADB key are never exported. The codec has unit tests.
- **Window rules** (Settings -> Window rules and the window menu): per-app float/never-float, workspace,
  remember size, maximize. Defaults float the settings app, installers and permission prompts. The engine
  (`Rules.kt`) is pure and unit tested.
- **Rebindable shortcuts** (Settings -> Keyboard shortcuts): every action's chord can be re-recorded. Overrides
  resolve before the default table, conflicts and phone-owned keys are refused, and Super+K lists the
  effective map.
- **Multi-display**: a helper `displays` inventory, move-window-across-extended-displays actions and a
  mirror-state chip in the bar. Workspace-to-display was not implemented: workspaces are global in the model.

Verified: each branch compiled alone; the merged tree passes all unit tests and `:app:assembleDebug` with
JDK 17. Still open: runtime verification on a device (the SAF flow, the recorder dialog, a second display).

### 2026-12-14 - Sprint 4: OSD, colour picker, overview extras, phone transfer

Merged into `experimental` (4 commits, not pushed yet):

- **OSD**: one non-touchable pill at the bottom centre for workspace, layout, dock, theme, interface size,
  night light and recording state, replacing the matching toasts. Volume is skipped: the desk never receives
  volume keys.
- **Colour picker** (`Super+Print`): a frozen capture with a magnifier and the hex of the pixel under the
  pointer; a click copies it. The capture plumbing is shared with the region picker.
- **Overview extras**: drag a thumbnail onto a workspace pill to move the window, and the wheel switches
  workspaces while the overview is open (three snapshot batches per open, capped).
- **Phone transfer** (`Super+P`, `Super+Shift+P`): move a window to the phone display and pull one back; the
  window model reconciles without ghosts. The pull picker lists the phone's tasks through the helper.

Verified: each branch compiled alone; the merged tree passes `:app:testDebugUnitTest` and
`:app:assembleDebug` with JDK 17. Still open: runtime verification on a device.

### 2026-12-14 - Sprint 3: layout tests, scratchpad, clipboard, window groups

Merged into `experimental` (5 commits, not pushed yet):

- **Layout tests**: 37 unit tests for the layout geometry (master-stack, dwindle, grid, monocle, gaps,
  min-size overflow) at 1080p and ultrawide. They exposed and fixed inverted rects and a crash when the gaps
  no longer fit the area.
- **Scratchpad** (`Super+S`, `Super+Alt+S`): one sticky floating window toggled over every workspace. It has
  its own id instead of reusing the pop-out flag, so `Super+O` does not fight it.
- **Clipboard** (`Super+A/C/X/V`, `Super+Ctrl+V` history): the history is memory-only. The app captures what
  Android shares with the focused overlay, and the helper gained a read-only `clip get` that asks the internal
  IClipboard binder as the shell user (the Shizuku route, suggested by a Gemini consult). Quick settings moved
  to `Super+Ctrl+A`.
- **Window groups** (`Super+G`, `Super+Alt+G`, `Super+Alt+Tab`, `Super+Alt+1..5`): a group is one tile with a
  tab strip in the title bar; inactive tabs are parked like other workspaces. `Super+Alt+Tab` cycles tabs when a
  group is focused and opens the overview otherwise. Groups are session-only.

Verified: each branch compiled alone; the merged tree passes `:app:testDebugUnitTest` and
`:app:assembleDebug` with JDK 17. Still open: runtime verification on a device for all of it.

### 2026-12-14 - Sprint 2: night light, Quake console, screen recording, desktop icons

Merged into `experimental` (4 commits, not pushed yet):

- **Night light** (`Super+Shift+N`, quick settings tile): a 12% amber, non-touchable overlay on the monitor,
  persisted across restarts. The system night display was deliberately not used: it is device-wide and would
  tint the phone panel too.
- **Quake console** (`Super+grave`): a top console that runs typed commands through the helper as the shell
  user, with wrapping output, persisted history and Ctrl+L. Keys go to the field while it is open. Known
  limit: a non-terminating command keeps it "running" - the helper `sh` has no timeout.
- **Screen recording** (`Super+Shift+R` or the quick settings tile): the helper runs `screenrecord
  --display-id` against the monitor, the tile shows a red dot, and the MP4 is finalized with SIGINT and
  scanned into MediaStore. screenrecord's three-minute limit.
- **Desktop icons and menu**: pinned apps in a left column on the wallpaper; right-click (or long-press) on
  empty space opens the desktop menu (menu, apps, theme, wallpaper, gaps, dock, tiling, settings). The desktop
  layer is touchable only where no window covers it (full desk when empty, a 96dp strip otherwise), so app
  windows keep every click. `Super+Alt+D` opens the menu from the keyboard.

Verified: each branch compiled alone; the merged tree passes `:app:assembleDebug` with JDK 17 (conflicts
resolved in Keymap constants, Desk debug hooks, the Ui Icon enum and CHANGELOG). Still open: runtime
verification on a device for all of it (the emulator's configured install was not replaced), plus the
helper-state gaps noted above.

### 2026-12-14 - Sprint 1: call banner, region screenshots, dock polish, overview

Merged into `experimental` (4 commits, not pushed yet):

- **Incoming call banner**: call notifications (`CATEGORY_CALL`, with a dialer/telecom fallback) show a banner
  at the top of the monitor with the notification's own answer/decline actions. It follows ringing -> active and
  goes away when the call ends; without actions, tapping it opens the call app.
- **Region screenshot** (`Super+Shift+Alt+S`): the monitor is frozen, everything outside the dragged rectangle
  is dimmed (with a pixel size label), and only the selection is saved to Pictures/Screenshots via MediaStore.
  Esc or right-click cancels. The helper got a `capture <display> <path>` command so the app can read the file
  (scoped storage).
- **Dock polish**: hover tooltips (window preview when the app is running) and drag-to-reorder of pinned apps,
  persisted to `Prefs.pinned`; a drag keeps the auto-hidden dock alive.
- **Overview** (`Super+Alt+Tab`): workspace strip plus a thumbnail grid of the active workspace. Arrows select,
  Enter focuses, X or middle-click closes, Esc or an empty-space click leaves. One snapshot batch per open (max
  12), app-icon fallback when the helper is offline.

Verified: every branch compiled alone; the merged tree passes `:app:assembleDebug` with JDK 17 after resolving
the conflicts (Ui.kt import, Desk.kt dispatch, DeskService Escape priority, Keymap constants, CHANGELOG). Not
verified at runtime: the emulator already has a configured HyperDesk install, so its APK was not replaced.
Still open: a device/emulator run of all four (hover and drag feel, the region picker, call PendingIntents,
overview key routing).

### 2026-12-14 - The dock

Done and pushed on `experimental`:

- **Dock**: a bottom overlay (`DockContent` in `Ui.kt`) with the apps button, pinned and running apps, a
  running dot and an accent underline under the focused app. Right-click opens the app's menu above the
  dock, middle-click closes its windows.
- **Modes**: `Prefs.dockMode` - auto (default), always, off - cycled by `Super+Shift+D`, listed in the menu
  under Appearance, and offered in Settings -> Display. While the dock is on, the top bar drops its app strip.
- **Auto-hide**: hidden as soon as the active workspace has a window, revealed by a 3dp strip along the bottom
  edge (hover, or a tap on a touch screen), hidden again 4 seconds after the pointer leaves. Full screen has
  no dock. A hovered dock keeps itself alive even without new motion events.
- Debug hook: `content call --uri content://dev.hyperdesk.helper --method debug --arg 'dock 0|1|2'`.

Verified in the emulator: the dock appears on an empty workspace, hides when a window opens, comes back from
the bottom edge, the three modes switch, and the Settings controls show up. Still open: dock tooltips and
drag-to-reorder of dock icons.

### 2026-12-14 - Omarchy shell parity

Done and pushed on `experimental`:

- **Top bar**: the bar moved from the bottom to the top (`barH` 40dp, transparent, no tray buttons).
  Left: menu glyph + workspace numbers; centre: clock (opens quick settings); right: helper state + gear.
  `deskArea` starts below the bar; `workArea` below the bar plus the window title strip.
- **Menu**: `Super+Space` opens a compact sectioned menu (`MenuContent`), `Super+Alt+Space` the apps grid
  (`StartMenuContent`). Both are centred overlays (Omarchy's `Menu.qml` centres the card). Selection state
  lives in `Desk` (`menuIndex`, `menuQuery`, `menuMove`, `menuRun`, `updateMenuQuery`) and the
  accessibility service consumes arrows/Enter, because keys may target another display than the overlay.
  `Esc` closes menu/apps/help/quick/theme picker from any display.
- **Themes**: `Themes.kt` holds all 24 Omarchy themes generated from `themes/<id>/colors.toml`, plus
  `Dynamic` from Android's Material You palettes. Default is `white` (the lightest). `C` reads the active
  theme; Settings → Look shows a swatch grid; `Super+Ctrl+T` opens the desktop theme picker overlay.
  The wallpaper derives from the theme (`Wallpaper.render`), the four old presets are gone.
  Regenerate with `python3 scripts/gen-themes.py <path-to-omarchy-checkout>/themes > app/src/main/java/dev/hyperdesk/Themes.kt`.
- **Look**: dwindle is the default layout (Hyprland's), gaps are 5 inner / 10 outer (toggle with
  `Super+Shift+Backspace`), 2px accent border on the focused window, no window shadows, rounding 0.
- **Gestures**: touchpad 3-finger left/right = workspace, down = menu, up = apps grid; 4-finger
  left/right = move window, down = fullscreen.
- **Bar background** can be clear (default), glassy or opaque (menu → Bar background).
- **Action bar**: the platform action bar is gone (`HyperDeskTheme` with `windowActionBar=false`), so the
  Compose UI starts right under the status bar.

Verified in the emulator (see below): menu open/Enter/Escape, dwindle with 1-4 windows, gaps toggle,
theme switching (4 themes), theme picker open/close, workspace switch, apps grid.

Still open (Omarchy has them, we do not): the auto-hiding dock, window groups (tabs), scratchpad and Quake
console, OSD popups, clipboard manager, per-widget bar rearrangement, image pickers, bar position dragging.

### Testing the desktop on the emulator

The desk only runs on a non-default display, so use scrcpy's virtual display:

```bash
~/Android/Sdk/emulator/emulator -avd hyperdesk_phone -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect &
ANDROID_SERIAL=emulator-5556 scripts/start-helper.sh
scrcpy -s emulator-5556 --new-display=1920x1080/180 --no-audio -N --record=/tmp/out.mp4 --no-cleanup &
# screenshot the virtual display:
adb shell dumpsys SurfaceFlinger --display-id   # find the "scrcpy" display id
adb shell screencap -d <id> -p /sdcard/s.png && adb pull /sdcard/s.png
```

- **Real key events**: `adb shell input` is injected *below* the accessibility filter and never reaches
  `onKeyEvent`. Use `scripts/emu-chord.sh META K` instead: it registers a uinput keyboard, so the keys go
  through the whole input pipeline. Kernel key names are `KEY_LEFTMETA`, `KEY_ESC`, `KEY_ENTER`, ...
- **Desk actions without keys**: `adb shell "content call --uri content://dev.hyperdesk.helper --method debug --arg 'ws 2'"`
  (quote the whole command; `ws`, `theme <id>`, `open <pkg>`, `tiling 1`, `state`, `focus 1 0`, `swap 0 1`,
  `float`, `ratio 100`, ...). `state` dumps the window-manager state to logcat under `HyperDesk`.
- After reinstalling the APK, restart the accessibility service (toggle the secure setting) and restart the
  helper (`scripts/start-helper.sh`); a restarted app loses its helper binder otherwise.
- `adb screencap` on the phone display does not capture Compose content; use `uiautomator dump` for the
  phone UI and the virtual display for the desk.
