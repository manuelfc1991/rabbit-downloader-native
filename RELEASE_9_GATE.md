# Release 9 Gate (Target: 9.0)

> Last Updated: 2026-02-25


Ship only when every gate below is green.

## Release Info
- Build/Version:
- Date:
- Tester:
- Device(s):

## 1. Worker Risk Reduction
- [ ] Split one additional `DownloadWorker` responsibility into isolated class (example: notification sync or orphan handling).
- [ ] Reduce `app/src/main/java/com/rabbit/downloader/service/DownloadWorker.kt` size by at least 15% from current baseline.
- [ ] Confirm no behavior change in manual smoke test.

## 2. Deterministic Reconciliation
- [ ] Matching priority is explicit and documented: `gid -> infoHash -> uri -> fallback`.
- [ ] Remove at least one non-essential title/name heuristic from critical path.
- [ ] Add tests for both:
- [ ] false-positive prevention
- [ ] false-negative prevention

## 3. High-Risk E2E Automation (Connected Device)
- [ ] Add and pass instrumentation flow: offline add torrent -> `Waiting`.
- [ ] Add and pass instrumentation flow: network recovery -> auto-resume (not stuck `Paused`).
- [ ] Add and pass instrumentation flow: waiting notification is indeterminate (no fake 100%).
- [ ] Run and pass: `gradle :app:connectedPlayDebugAndroidTest --no-daemon`

## 4. Regression Safety Net
- [ ] `qualityGate` includes compile + unit test + androidTest compile.
- [ ] One-shot local command exists and passes.
- [ ] No flaky tests across 3 consecutive runs.

## 5. Performance Budget
- [ ] Cold launch p95 improved by at least 10% vs baseline.
- [ ] Worker loop CPU not worse than baseline.
- [ ] Memory shows no upward leak trend over a 20-minute active session.

## 6. Manual QA Closure
- [ ] `QA_SMOKE.md` completed.
- [ ] `QA_CHECKLIST.md` completed.
- [ ] Build/version/date/tester recorded.
- [ ] Zero open P0/P1 issues.
- [ ] Permission UX validated on Android 13+ (notifications-only startup prompt + media fallback guidance).
- [ ] Security/privacy checks validated (app lock + masked secrets).
- [ ] Widget preview visible in launcher picker.

## 7. Release Hygiene
- [ ] Changelog updated (fixed + known issues).
- [ ] Upgrade path verified from previous public version.
- [ ] Release tag created only after all gates are green.

## Required Commands
Run all before release:

```bash
gradle :app:clean :app:compilePlayDebugKotlin --no-daemon
gradle :app:testPlayDebugUnitTest --no-daemon
gradle :app:compilePlayDebugAndroidTestKotlin --no-daemon
gradle :app:connectedPlayDebugAndroidTest --no-daemon
gradle :app:qualityGate --no-daemon
```

Flake check (3 runs):

```bash
gradle :app:testPlayDebugUnitTest --no-daemon
gradle :app:testPlayDebugUnitTest --no-daemon
gradle :app:testPlayDebugUnitTest --no-daemon
```

## Final Sign-Off
- [ ] Engineering Sign-Off
- [ ] QA Sign-Off
- [ ] Release Sign-Off
