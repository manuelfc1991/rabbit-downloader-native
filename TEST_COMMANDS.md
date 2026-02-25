# Test Commands

> Last Updated: 2026-02-25


Use these from project root.

## Quick Checks
```bash
./gradlew :app:compilePlayDebugKotlin --no-daemon
./gradlew :app:compileGithubDebugKotlin --no-daemon
./gradlew :app:testPlayDebugUnitTest --no-daemon
./gradlew :app:qualityGate --no-daemon
```

## Full Local Verification
```bash
./gradlew :app:clean :app:compilePlayDebugKotlin --no-daemon
./gradlew :app:testPlayDebugUnitTest --no-daemon
./gradlew :app:compilePlayDebugAndroidTestKotlin --no-daemon
./gradlew :app:qualityGate --no-daemon
```

## Instrumentation (Device/Emulator Required)
```bash
./gradlew :app:connectedPlayDebugAndroidTest --no-daemon
```

## Run One Unit Test Class
```bash
./gradlew :app:testPlayDebugUnitTest --tests "com.rabbit.downloader.service.core.EngineTaskMatcherTest" --no-daemon
```

## Run One Unit Test Method
```bash
./gradlew :app:testPlayDebugUnitTest --tests "com.rabbit.downloader.service.core.EngineTaskMatcherTest.does not match by title when strong identity exists and differs" --no-daemon
```

## Run One Instrumentation Test Class
```bash
./gradlew :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.rabbit.downloader.NotificationHelperInstrumentationTest --no-daemon
```

## Run One Instrumentation Test Method
```bash
./gradlew :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.rabbit.downloader.NotificationHelperInstrumentationTest#waitingForegroundInfo_isIndeterminateWithReason --no-daemon
```

## Flake Check (Run 3x)
```bash
./gradlew :app:testPlayDebugUnitTest --no-daemon
./gradlew :app:testPlayDebugUnitTest --no-daemon
./gradlew :app:testPlayDebugUnitTest --no-daemon
```

## Build Release (Optional Verification)
```bash
./gradlew :app:assemblePlayRelease --no-daemon
./gradlew :app:assembleGithubRelease --no-daemon
```

## GitHub Release Validation
```bash
./gradlew :app:assembleGithubRelease --no-daemon
./gradlew :app:lintGithubRelease --no-daemon
```

## Targeted Unit Test (yt-dlp Update Policy)
```bash
./gradlew :app:testPlayDebugUnitTest --tests "com.rabbit.downloader.util.YtdlpUpdatePolicyTest" --no-daemon
```

## Regression Suite (Policy + RPC Safety)
```bash
./gradlew :app:testPlayDebugUnitTest --tests "com.rabbit.downloader.util.YtdlpUpdatePolicyTest" --tests "com.rabbit.downloader.util.DownloadStatusTransitionTest" --tests "com.rabbit.downloader.network.model.JsonRpcParamsTest" --tests "com.rabbit.downloader.network.AriaRpcServiceTest" --tests "com.rabbit.downloader.network.AriaTaskSnapshotServiceTest" --no-daemon
```

## Useful Diagnostics
```bash
./gradlew :app:tasks --all
./gradlew --version
```

## Install APK + Continuous Logcat (PowerShell)
```powershell
adb install -r "C:\\Users\\hplap\\Desktop\\Rabbit\\Downloader\\app\\build\\outputs\\apk\\github\\release\\app-github-release.apk"

$pkg='com.rabbit.downloader'; while ($true) { $appPid=(adb shell pidof $pkg 2>$null).Trim(); if ($appPid) { adb logcat --pid=$appPid -v time } else { Write-Host "Waiting for $pkg..."; Start-Sleep 2 } }
```

## Focused yt-dlp/Update Logcat (PowerShell)
```powershell
$pkg='com.rabbit.downloader'; while ($true) { $appPid=(adb shell pidof $pkg 2>$null).Trim(); if ($appPid) { adb logcat --pid=$appPid -v time | Select-String -Pattern 'YoutubeDLManager|MyApplication|updateYoutubeDL|ytdlp_auto_update|Skipping automatic yt-dlp update' } else { Write-Host "Waiting for $pkg..."; Start-Sleep 2 } }
```
