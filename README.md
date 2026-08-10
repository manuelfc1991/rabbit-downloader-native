# 🐰 Rabbit Downloader

> Last Updated: 2026-02-25


A premium, high-performance, multi-protocol download manager for Android. Built with a focus on speed, management, and professional flexibility.

## 🚀 Overview

Rabbit Downloader is a native Android application that serves as a powerful frontend for the world-renowned `aria2` and `yt-dlp` engines. It handles everything from simple HTTP downloads to complex BitTorrent transfers and media extraction.

## ✨ Features

- **Multi-Protocol Support**: Seamlessly handle HTTP, HTTPS, FTP, BitTorrent (.torrent), and Magnet links.
- **Dual Build Flavors**:
  - **Play Store Version**: Fully compliant with Google Play Store policies (Restricted domain filtering).
  - **GitHub Version**: Full unrestricted power for advanced users.
- **Remote Access (RPC)**: Control your phone's downloads from any PC browser using Aria2 Web UIs (like AriaNg).
- **Smart Management**:
  - **Night Owl Mode**: Schedule downloads for specific time windows.
  - **Battery Guard**: Automatically pauses tasks if battery levels drop below 15%.
  - **Wi-Fi Only**: Save mobile data by restricting transfers to wireless networks.
  - **Auto-Categorization**: Organizes files automatically into `Music`, `Video`, `Software`, and `Documents`.
- **Premium UI**: Modern Jetpack Compose interface with Material 3 design, dynamic themes (Day/Night), and specialized progress tracking.
- **Security & Privacy**:
  - Optional app lock (device credential gate on reopen).
  - Encrypted RPC secret storage (Android Keystore-backed preferences).
  - Network permission transparency screen in Settings.
  - Remote access secret is masked in notifications by default.

## 🛠️ Technology Stack

- **Lanuage**: Kotlin
- **UI Framework**: Jetpack Compose (Material 3)
- **Database**: Room Persistence Library
- **Background Support**: AndroidX WorkManager
- **Engines**: 
  - `aria2` (Native C++ binary)
  - `yt-dlp` (Python-based media extractor)
- **Architecture**: MVVM (Model-View-ViewModel)

## 🛠️ Toolchain Requirements

The project targets the latest stable Android release. Platform levels live in
`gradle/libs.versions.toml` (`compileSdk`/`targetSdk`/`minSdk`) — bump them there, not in
`app/build.gradle.kts`.

| Component | Version |
| :--- | :--- |
| compileSdk / targetSdk | 36 (Android 16) |
| minSdk | 24 (Android 7.0) |
| Android Gradle Plugin | 8.13.2 |
| Gradle wrapper | 9.3.1 |
| JDK | 17 |

First-time setup (downloads the SDK platform and build-tools, writes `local.properties`):

```bash
bash scripts/setup-android-sdk.sh
bash scripts/doctor.sh      # verifies the platform is present and libs are 16 KB safe
```

Notes for running on current devices:

- **16 KB page sizes** — Android 15+ devices may use 16 KB pages and Play requires
  alignment for targetSdk 35+. `scripts/check-16kb-alignment.sh` verifies every bundled
  `.so` (and, if given an APK, everything inside `lib/`). It runs in CI on release APKs.
- **Edge-to-edge** — enforced with no opt-out from API 35. `MainActivity` calls
  `enableEdgeToEdge()`; screens must apply insets via `Scaffold` (or `safeDrawing`
  padding). `window.statusBarColor` is ignored on API 35+ and is no longer set.
- **arm64-v8a only** — shipping builds package `arm64-v8a` only, because the bundled
  `libaria2c.so` exists only for arm64. See *Emulator testing* below.

### Emulator testing

A standard x86_64 emulator rejects the default APK with
`INSTALL_FAILED_NO_MATCHING_ABIS`. `-Prabbit.abis` selects the ABIs to package
(default `arm64-v8a`):

```bash
./gradlew :app:assembleGithubDebug -Prabbit.abis=x86_64            # emulator only, ~82 MB
./gradlew :app:assembleGithubDebug -Prabbit.abis=arm64-v8a,x86_64  # both, ~136 MB
```

yt-dlp, ffmpeg and python ship all four ABIs, so everything works on x86_64 **except the
aria2 engine** (arm64-only prebuilt). `Aria2ProcessManager` logs and returns `false`
instead of crashing, so torrent/aria2 downloads are simply unavailable there. For full
aria2 coverage use a physical arm64 device or an `arm64-v8a` system image.

Never pass `-Prabbit.abis` to a release build.

**Emulator on another machine.** Emulators bind adb to `127.0.0.1` on their own host, so
`adb connect <ip>:5555` never reaches them — that form only works for physical devices
after `adb tcpip`. Tunnel the remote adb server over SSH instead:

```bash
./gradlew :app:assembleGithubDebug -Prabbit.abis=x86_64
bash scripts/connect-remote-emulator.sh user@host
```

The script checks key auth, forwards the remote adb server, installs and launches. It
needs SSH key auth (`ssh-copy-id user@host`) and the emulator already running there.

**Installing on a physical phone.** Debug builds are signed with the debug keystore, so
they cannot replace an install signed with the release key — `adb install` fails with
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Uninstall first (`adb uninstall
com.rabbit.downloader`); files in `/sdcard/Download/Rabbit` survive, in-app history does
not.

## 📦 Build Variants

The project uses Android Product Flavors to manage compliance:

| Variant | Logic | Purpose |
| :--- | :--- | :--- |
| `play` | `ENABLE_POLICY_FILTER = true` | Google Play Store distribution. |
| `github` | `ENABLE_POLICY_FILTER = false` | Direct APK / GitHub distribution. |

To switch variants in Android Studio:
1. Open the **Build Variants** tab.
2. Select either `playDebug`/`playRelease` or `githubDebug`/`githubRelease`.

### CLI Build Commands

- Compile (Play debug): `./gradlew :app:compilePlayDebugKotlin`
- Compile (GitHub debug): `./gradlew :app:compileGithubDebugKotlin`
- Assemble (Play debug): `./gradlew :app:assemblePlayDebug`
- Assemble (GitHub debug): `./gradlew :app:assembleGithubDebug`
- Run quality gate: `./gradlew :app:qualityGate`

### Helper Scripts

- Windows build helper: `scripts/build-debug.ps1 -Flavor github` or `scripts/build-debug.ps1 -Flavor play`
- Environment doctor (Windows): `scripts/doctor.ps1`
- Environment doctor (Linux/macOS): `bash scripts/doctor.sh`
- Android SDK setup (Linux/macOS): `bash scripts/setup-android-sdk.sh`
- 16 KB alignment check: `bash scripts/check-16kb-alignment.sh [apk|dir ...]`
- Remote emulator install: `bash scripts/connect-remote-emulator.sh user@host`

## 🌐 Remote Access Setup

1. Enable **Remote Access** in the app settings.
2. The app will provide an IP address and an RPC Secret.
3. Open a browser on your PC to an Aria2 Web UI (e.g., [AriaNg](http://ariang.mayswind.net/latest/)).
4. Configure the RPC settings with your phone's IP, port `6800`, and the provided secret.

## 🔐 Permission Behavior (Current)

- Android 13+ startup request: `POST_NOTIFICATIONS` only.
- `READ_MEDIA_VIDEO` is not used/declared in the current build.
- `READ_MEDIA_VISUAL_USER_SELECTED` is optional and only relevant for selected-media access on Android 14+.
- Media/storage permission prompts are handled contextually through open/share flows and fallback guidance.

## 🧾 Recent Changes (2026-02)

- Settings reset buttons are now section-dirty aware (`Reset` shows only when values differ from defaults).
- Advanced settings visibility is persisted (`show_advanced_settings`) and defaults to Basic mode.
- `Files` tab is now torrent-only in details; media/file details use Overview/Network/Advanced.
- Added `Use Built-in Video Player` setting to control internal player vs external app chooser (open + streaming flows).
- Widget preview metadata updated (`previewLayout` + drawable preview image) for launcher compatibility.

## ⚖️ Disclaimer

Rabbit Downloader is a technical utility tool. The developers do not host, provide, or search for any content. Users are solely responsible for the legality of the content they download and must comply with all local copyright laws and terms of service of any platform they access.

---
Built with ❤️ for the Android Community.
