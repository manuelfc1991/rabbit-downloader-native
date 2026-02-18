# Test Commands

Use these from project root.

## Quick Checks
```bash
gradle :app:compilePlayDebugKotlin --no-daemon
gradle :app:testPlayDebugUnitTest --no-daemon
gradle :app:qualityGate --no-daemon
```

## Full Local Verification
```bash
gradle :app:clean :app:compilePlayDebugKotlin --no-daemon
gradle :app:testPlayDebugUnitTest --no-daemon
gradle :app:compilePlayDebugAndroidTestKotlin --no-daemon
gradle :app:qualityGate --no-daemon
```

## Instrumentation (Device/Emulator Required)
```bash
gradle :app:connectedPlayDebugAndroidTest --no-daemon
```

## Run One Unit Test Class
```bash
gradle :app:testPlayDebugUnitTest --tests "com.rabbit.downloader.service.core.EngineTaskMatcherTest" --no-daemon
```

## Run One Unit Test Method
```bash
gradle :app:testPlayDebugUnitTest --tests "com.rabbit.downloader.service.core.EngineTaskMatcherTest.does not match by title when strong identity exists and differs" --no-daemon
```

## Run One Instrumentation Test Class
```bash
gradle :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.rabbit.downloader.NotificationHelperInstrumentationTest --no-daemon
```

## Run One Instrumentation Test Method
```bash
gradle :app:connectedPlayDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.rabbit.downloader.NotificationHelperInstrumentationTest#waitingForegroundInfo_isIndeterminateWithReason --no-daemon
```

## Flake Check (Run 3x)
```bash
gradle :app:testPlayDebugUnitTest --no-daemon
gradle :app:testPlayDebugUnitTest --no-daemon
gradle :app:testPlayDebugUnitTest --no-daemon
```

## Build Release (Optional Verification)
```bash
gradle :app:assemblePlayRelease --no-daemon
```

## Useful Diagnostics
```bash
gradle :app:tasks --all
gradle --version
```
