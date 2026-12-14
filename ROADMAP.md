# HyperDesk roadmap

A desktop for an external monitor on Xiaomi HyperOS, without root.

Status key: **Done** = built and seen working · **Built** = implemented, not yet verified on the device ·
**Planned** = not started.

## Foundations

| Item | Status | Notes |
| --- | --- | --- |
| Monitor as a separate desktop (no mirroring) | Done | Three developer flags, switched on by the app (or by `scripts/desktop-mode.sh`). |
| Shell helper for window control | Done | `ShellServer`, started by the app over Wireless debugging (or by `scripts/start-helper.sh`). |
| Start the helper without a computer | Done | Verified with the Mac not involved; not yet tried straight after a reboot. |
| Setup without a computer | Done | Pairing, permission grant and finish all on the phone. |
| Pairing code typed into a notification | Built | Needs a real pairing dialog to test. |
| Recover when HyperOS kills the app | Built | Service is re-bound automatically; settings show the live state. |
| HyperOS 4 / Android 17: desktop display shown on the monitor | Done | Apps open, clicking and typing confirmed by hand. |
| Pair again after a system update | Built | HyperDesk detects a forgotten pairing. |
| Phone navigation bar repair | Built | Helper command `fixnav`; the manual version worked. |

## Window management

| Item | Status | Notes |
| --- | --- | --- |
| Real desktop windows (no Xiaomi floating frame) | Done | Multi-window mode + `disable_decoration_dot` while docked. |
| Title bar, shadow, border on every window; wallpaper | Done | One overlay layer (`StageView`). |
| Drag by any title bar, snapshot follows the pointer | Done | Scripted-drag recordings; needs a real-mouse check. |
| Correct stacking, click-to-raise, new windows in front | Done | Uses the system's true stacking order. |
| Maximize / restore with a covering transition | Done | Now with the title bar and tabs kept on the moving window. |
| Minimize, close, with animations | Built | A "Reduce motion" switch disables them. |
| Resize by edges and corners | Built | Outline while dragging, applied on release. |
| Snap to halves and quarters by dragging | Built | |
| Snap layouts: halves, thirds, two-thirds | Built | In the window menu. |
| Exclusive full screen for games and remote desktops | Done | Meta+F, F11 or the window menu. |
| Multiple windows per app ("New window") | Built | Depends on the app allowing a second window. |
| Per-app memory: size, position and "opens maximized" | Built | Restoring the layout on re-dock is still planned. |
| Virtual desktops and an overview screen | Done | Workspaces, tiling, the overview switcher (emulator-verified). |
| Tidy handling of apps that refuse to resize | Built | Overflow outline + a one-time hint that offers a float rule; float fallback when the platform clamps. |
| Window groups (tabs) | Built | `Super+G` grammar; groups are session-only. |
| Scratchpad | Built | `Super+S` / `Super+Alt+S`. |
| Quake console | Built | `Super+grave`, shell commands through the helper. |
| Per-app window rules | Built | Float/never-float, workspace, remember size, maximize; edited in Settings. |

## Shell

| Item | Status | Notes |
| --- | --- | --- |
| Top bar and dock | Done | Omarchy-style bar at the top, auto-hiding dock at the bottom. |
| Menu and apps grid | Done | `Super+Space` / `Super+Alt+Space` (emulator-verified). |
| Quick settings | Done | Seen on the monitor; the toggles themselves are not exercised. |
| Alt+Tab, Meta shortcuts | Built | Cannot be driven over adb; needs a keyboard check. |
| Tooltips, middle-click close, stepping through an app's windows | Built | |
| Themes and wallpaper | Done | 24 Omarchy themes + Dynamic, wallpaper follows the theme. |
| Notifications on the monitor | Done | Card and list seen working; click-to-open and dismiss untested. |
| Window previews in Alt+Tab and on hover | Built | |
| Interface size (monitor scaling) | Done | 85-150%. |
| Phone as touchpad and keyboard | Done | Non-Latin pasted text untested. |
| Phone keyboard on demand | Built | Off by default. |
| Desktop right-click menu and desktop icons | Built | `Super+Alt+D`; the desktop layer is touchable only where no window covers it. |
| Universal search | Built | Apps, settings, calculator, web; files are not searched. |
| Clipboard history and universal clipboard | Built | `Super+A/C/X/V`, `Super+Ctrl+V`; focused-app capture plus a best-effort helper read of the internal IClipboard binder. |
| Region screenshot, screen recording, colour picker | Built | `Super+Shift+Alt+S`, `Super+Shift+R`, `Super+Print`. |
| Night light | Built | `Super+Shift+N`, a warm non-touchable overlay on the monitor. |
| OSD for state changes | Built | Workspace, layout, dock, theme, scale, night light, recording. |
| Arrangeable bar: position and widget order | Built | Top or bottom; drag widgets within a section. |
| Rebindable keyboard shortcuts | Built | Settings → Keyboard shortcuts; the help overlay shows the effective map. |
| Configuration export / import | Built | JSON through the system file picker; pairing secrets excluded. |
| Send a window to the phone and pull it back | Built | `Super+P`, `Super+Shift+P`. |
| Incoming call banner | Built | Caller, text and the notification's own answer/decline actions. |
| Multi-display inventory and window moves | Built | Workspaces are still global to the desk, not per display. |

## Phone and dock

| Item | Status | Notes |
| --- | --- | --- |
| Mouse pointer kept on the monitor | Done | |
| Monitor stays awake while docked | Built | |
| Turn the phone screen off while docked | Built | Experimental. |
| Dock profile: do-not-disturb while docked, phone screen off | Built | Both optional, in settings. |

## Polish

| Item | Status | Notes |
| --- | --- | --- |
| Entrance animations for panels, hover feedback | Done | |
| Window open/maximize animations | Built | 120 ms fade+scale; "Reduce motion" in Settings → Display. |
| Wallpaper from your own photo | Built | Settings → Look. |
| Accent colour and theme choice | Done | The 24-theme picker replaced the old accent list. |
| First-run setup guide | Done | Four steps; the unpaired states are unseen. |
| Unit tests for the layout, rules, bar and config code | Done | `:app:testDebugUnitTest` is part of every integration build. |

## Known limits

- Anything HyperDesk does not know about (a system dialog, an on-screen keyboard on the monitor) can be hidden
  behind the wallpaper layer.
- Xiaomi's own desktop mode exists in the firmware but is locked behind a read-only property; it needs root.
- A second external monitor and per-window audio routing depend on HyperOS and are untested.
- The on-device ADB library (libadb-android) has not had a security audit, and HyperDesk keeps a debugging key
  on the phone.
- Background clipboard capture is limited by Android: the history comes from the focused overlay plus a
  best-effort helper read through the internal IClipboard binder, which may vary by build.
- Workspaces are global to the desk, not per display; window groups are session-only.
- Android cannot clip one app's window to another's rectangle: min-size apps are letterboxed with an outline,
  or floated when the platform clamps them.
- The bar supports the top and bottom edges only (its content is a horizontal strip).
- The recent waves are build-verified and unit-tested, but their runtime behaviour still needs a device pass.
