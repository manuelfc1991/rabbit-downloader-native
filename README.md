# 🐰 Rabbit Downloader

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

## 🛠️ Technology Stack

- **Lanuage**: Kotlin
- **UI Framework**: Jetpack Compose (Material 3)
- **Database**: Room Persistence Library
- **Background Support**: AndroidX WorkManager
- **Engines**: 
  - `aria2` (Native C++ binary)
  - `yt-dlp` (Python-based media extractor)
- **Architecture**: MVVM (Model-View-ViewModel)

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

## 🌐 Remote Access Setup

1. Enable **Remote Access** in the app settings.
2. The app will provide an IP address and an RPC Secret.
3. Open a browser on your PC to an Aria2 Web UI (e.g., [AriaNg](http://ariang.mayswind.net/latest/)).
4. Configure the RPC settings with your phone's IP, port `6800`, and the provided secret.

## ⚖️ Disclaimer

Rabbit Downloader is a technical utility tool. The developers do not host, provide, or search for any content. Users are solely responsible for the legality of the content they download and must comply with all local copyright laws and terms of service of any platform they access.

---
Built with ❤️ for the Android Community.
