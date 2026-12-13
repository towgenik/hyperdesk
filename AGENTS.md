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
