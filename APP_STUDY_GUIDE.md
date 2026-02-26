# Rabbit Downloader Study Guide

This guide is for learning this app as a beginner in Kotlin/Android, then fixing bugs safely.

## 1) What This App Is

Rabbit Downloader is an Android app with:
- UI in Jetpack Compose
- Local database in Room
- Background orchestration in WorkManager (`DownloadWorker`)
- Two engines:
  - `aria2` for HTTP/torrent/magnet
  - `yt-dlp` for video/audio extraction

High-level rule:
- UI writes intent/state to DB
- Worker reconciles DB state with engine state
- UI renders DB state

## 2) Start Here (Reading Order)

Read in this order:
1. `README.md`
2. `app/src/main/java/com/rabbit/downloader/MainActivity.kt`
3. `app/src/main/java/com/rabbit/downloader/ui/navigation/NavGraph.kt`
4. `app/src/main/java/com/rabbit/downloader/data/Download.kt`
5. `app/src/main/java/com/rabbit/downloader/data/AppDao.kt`
6. `app/src/main/java/com/rabbit/downloader/data/DownloadRepository.kt`
7. `app/src/main/java/com/rabbit/downloader/service/DownloadWorker.kt`
8. `app/src/main/java/com/rabbit/downloader/ui/viewmodels/AddDownloadViewModel.kt`
9. `app/src/main/java/com/rabbit/downloader/Aria2ProcessManager.kt`
10. `app/src/main/java/com/rabbit/downloader/YoutubeDLManager.kt`

After that:
- `ENGINE_ARCHITECTURE.md`
- `ARCHITECTURE_MAINTAINABILITY.md`
- `app/src/main/java/com/rabbit/downloader/service/core/*`

## 3) Folder Map (Mental Model)

- `data/`: DB model + repository (`DownloadRepository`) + settings access
- `service/`: worker loop and engine reconciliation
- `service/core/`: pure decision helpers for reconciliation/status/policy
- `ui/viewmodels/`: screen-level state machines and actions
- `ui/screens/`: Compose UI
- `network/`: typed JSON-RPC wrappers for aria2
- root engine managers:
  - `Aria2ProcessManager.kt`: starts/stops aria2 binary
  - `YoutubeDLManager.kt`: metadata fetch + yt-dlp execution

## 4) Core Domain Objects

`Download` table (`Download.kt`) is the source of truth for UI:
- identity: `id`, `gid`, `url`
- engine: `engine` (`aria2`/`yt-dlp`)
- state: `status`, `progress`, `eta`, `downloadSpeed`, `uploadSpeed`
- torrent: `torrentData`, `infoHash`
- provenance: `source` (`App` or `Remote`)
- coordination: `lastManualAction`, `scheduledStartTime`

`gid` is engine task ID and can change for magnets (metadata pivot).

## 5) App Startup + Navigation

`MainActivity`:
- handles share/view intents (magnet/url/torrent content URI)
- sets pending URL/ID in `AppViewModel`
- calls `enqueueDownloadWork()` at startup

`NavGraph`:
- Dashboard, Settings, Add dialog, Detail screen

Important behavior:
- worker is started even if user does nothing, but it exits when no active work and remote access is disabled.

## 6) Download Lifecycle

### A) Adding a download (UI side)

`AddDownloadViewModel`:
- detects type (magnet, `.torrent`, normal URL, video URL)
- optionally fetches metadata/files first
- inserts DB rows via repository
- enqueues worker

For magnets:
- discovery can create temporary metadata tasks in aria2
- later they pivot to real GID (`followedBy`)

### B) Worker loop

`DownloadWorker` loop:
1. ensure aria2 is running
2. evaluate policy gates (internet/wifi/battery/night)
3. resume/sync active DB tasks
4. poll aria2 (`active`, `waiting`, `stopped`)
5. reconcile engine tasks <-> DB rows
6. update notifications/widgets
7. stop itself if idle and remote disabled

### C) Engine reconciliation

Main methods:
- `syncActiveTasks`
- `syncWaitingTasks`
- `syncStoppedTasks`
- `handleOrphanedTask`
- `syncMagnetGidPivots`

Rules are partly delegated to:
- `TaskReconciliationStrategy`
- `AriaTaskStatusMapper`
- `EngineTaskMatcher`
- `PolicyGateEvaluator`

## 7) Why “App vs Remote” Can Flip

This app supports remote RPC control. Unknown engine tasks are interpreted based on setting:

- if `remote_enabled=true`: unknown aria2 task can be imported as `source="Remote"`
- if `remote_enabled=false`: unknown task is treated as orphan and removed

Current protection logic in `handleOrphanedTask`:
- skip recently deleted GIDs (cooldown)
- skip reserved local discovery GIDs
- ignore metadata-only transient tasks
- try binding orphan to a recent app-created row before importing as remote
- use grace windows before remote import for torrent-like tasks only when local binding is likely
- do not reset orphan first-seen timestamp every loop (grace age must increase)

If timing is tight (metadata resolved in engine before DB row bind/update), you can still see temporary wrong source labeling.

## 8) Magnet Pivot (Very Important)

Magnet flow often produces:
- metadata GID (temporary)
- final download GID

`syncMagnetGidPivots` handles:
- detect `followedBy`
- update DB `gid` from old to new
- refresh in-memory cache
- set status to starting/downloading

Most duplicate/orphan/remote confusion bugs are around this pivot race.

## 9) Status System (Practical)

Common statuses:
- `Pending`, `Starting`, `Downloading`, `Waiting*`, `Paused`, `Completed`, `Seeding`, `Error`

Design protections:
- terminal states should not downgrade easily
- recent manual action (`lastManualAction`) allows intentional transitions
- waiting/paused conflicts are resolved by reconciliation strategy

## 10) Worker Lifetime (Answer to “always run?”)

No, not always.

Worker continues while:
- there are active/pending/waiting tasks, or
- remote access is enabled (to keep RPC service behavior)

Worker exits when:
- no active jobs, no yt-dlp active jobs, and remote access disabled.

Then it starts again when new work is enqueued.

## 11) Notifications (Why you see many logs)

Two channels are used frequently:
- progress notification
- silent service/status notification

In logs, external apps/services (watch/phone companion) may print blocked/posted messages repeatedly. That does not always indicate app logic failure; often it is listener-side filtering noise.

## 12) Bug Fix Workflow (Safe)

When fixing bugs, follow this process:
1. Reproduce with single scenario and save logcat.
2. Mark timeline of key events:
   - AddDownloadVM metadata start/resolved
   - DB insert
   - Worker discovery/import
   - magnet pivot
3. Check whether mismatch is from:
   - missing DB bind
   - orphan import rule
   - stale cache in same poll cycle
   - race on `lastManualAction`
4. Make smallest change in `service/core` or reconciliation path.
5. Run tests:
   - `./gradlew :app:test`
   - `./gradlew :app:connectedCheck` (device/emulator)
6. Re-verify old flows:
   - normal URL
   - yt-dlp single + concurrent
   - magnet direct add
   - magnet metadata-first then add
   - remote web UI add

## 13) Kotlin/Android Learning Path For This Repo

Learn just enough in this order:
1. Kotlin basics: data classes, nullability, coroutines
2. Android basics: Activity lifecycle, ViewModel, WorkManager, Room
3. Compose basics: state + recomposition
4. Then this project’s patterns:
   - repository pattern
   - worker reconciliation loop
   - RPC wrapper usage

While reading code:
- trace one feature end-to-end
- keep notes by file and function
- avoid reading everything at once

## 14) Function Hotspots (Where Most Bugs Hide)

- `DownloadWorker.handleOrphanedTask`
- `DownloadWorker.syncMagnetGidPivots`
- `DownloadWorker.syncWaitingTasks`
- `DownloadRepository.updateStatus` (state downgrade guards)
- `AddDownloadViewModel.fetchTorrentMetadata/addTorrentDownload`

## 15) Quick Glossary

- GID: aria2 task ID
- Orphan task: engine task not currently mapped in DB
- Pivot: metadata GID replaced by actual content GID
- Reconciliation: sync DB state and engine state each poll cycle
- Remote source: task discovered while remote mode is enabled and not mapped to local app row

## 16) Recent Reconciliation Fixes (Important)

### A) Remote magnet not showing in app list

Symptom:
- Aria remote screen shows magnet downloading.
- App list does not show the task.

Root cause:
- Remote orphan import grace timer was being reset each loop, so age stayed `0ms`.
- Import never executed.

Expected correct logs:
- `Deferring remote orphan import ... (1500ms/20000ms)` then increasing age.
- Then: `DISCOVERY: Detected new remote task ... Importing...`

Wrong log pattern:
- Repeating `Deferring ... (0ms/20000ms)` forever.

### B) App-added task wrongly marked as remote

Symptom:
- Added from app, but appears with `source=Remote`.

Current defense:
- Prefer bind to recent app-created queued row (same hash or unresolved magnet stub).
- Use short grace only when local bind is likely.

Metadata-first edge case (fixed):
- If worker imported a row as `Remote` before user tapped **Add**, duplicate-check used to abort add flow.
- Now `AddDownloadViewModel.addTorrentDownload()` allows this case and adopts the remote duplicate into app flow.
- Practical result: waiting for content, then tapping **Add**, should no longer remain stuck as `Remote`.

## 17) Step-by-Step Examples (Implementation)

Use this section when you debug. It explains exactly which methods run and in what order.

### Example 1: Add magnet directly from app (no metadata wait)

1. UI opens add screen and calls `addDownload()` / insert path in `AddDownloadViewModel`.
2. App inserts DB row with `source="App"` and `status="Pending"` (or `Waiting`).
3. `DownloadRepository.enqueueDownloadWork()` starts `DownloadWorker`.
4. Worker `resumeActiveDownloads()` adds/ensures task in aria2.
5. Worker polling (`syncActiveTasks`/`syncWaitingTasks`) updates progress/status.
6. UI reads Room Flow and shows row in download list.

Files involved:
- `AddDownloadViewModel.kt`
- `DownloadRepository.kt`
- `DownloadWorker.kt`

### Example 2: Remote WebUI adds magnet (app not used)

1. Aria2 receives new task through RPC.
2. Worker polls aria2 (`tellActive`/`tellWaiting`/`tellStopped`).
3. Task has no DB row -> `handleOrphanedTask()` runs.
4. If `remote_enabled=true`, worker imports it as:
   - `engine="aria2"`
   - `source="Remote"`
   - status `Waiting`/`Downloading` via reconciliation
5. UI shows it in list as remote-origin.

Key method:
- `DownloadWorker.handleOrphanedTask`

### Example 3: Metadata-first flow (paste magnet, wait for files, then tap Add)

1. `fetchTorrentMetadata()` starts discovery in `AddDownloadViewModel`.
2. It adds a discovery task to aria2 and calls `DownloadRepository.markDiscoveryReserved(gid)`.
3. Worker sees task but skips import while reserved:
   - log: `Skipping orphan import for reserved local discovery task ...`
4. Metadata resolves; app has file list and selected-file info.
5. User taps Add -> `addTorrentDownload()` executes.
6. App reuses/creates final aria2 task, inserts DB row with `source="App"`.
7. App clears reservation: `DownloadRepository.clearDiscoveryReserved(gid)`.
8. Worker resumes normal sync and status updates.

Why reservation exists:
- prevents temporary metadata tasks being mislabeled as remote too early.

### Example 4: The old bug (stuck as Remote) and fix

Old behavior:
1. Worker imported task as `Remote` before user tapped Add.
2. User tapped Add after metadata loaded.
3. `findDuplicateDownload(...)` returned existing row.
4. Add flow exited as “duplicate”.
5. Row remained `Remote`.

Fixed behavior:
1. Same initial steps.
2. In `addTorrentDownload()`, duplicate check now allows:
   - `engine="aria2"` and `source="Remote"`.
3. Add flow continues and adopts the task into app flow.
4. Final DB row is app-owned behavior (not stuck remote).

Patch location:
- `AddDownloadViewModel.addTorrentDownload()`

### Example 5: Remote orphan grace logic

Goal:
- avoid false remote import during local binding race.

Current logic:
1. Worker checks if local app binding is likely (recent app queued magnet row).
2. Only then it defers import for short grace.
3. Grace age must increase across loops.
4. After grace, import occurs if still orphan.

Correct logs:
- `Deferring ... (1500ms/20000ms)` then increasing.
- later `DISCOVERY: Detected new remote task ... Importing...`

Bad logs (old bug):
- `Deferring ... (0ms/20000ms)` forever.

### Example 6: GID pivot for magnet metadata -> real task

1. Aria2 metadata task may spawn/point to real task via `followedBy`.
2. Worker `syncMagnetGidPivots()` detects pivot.
3. DB row `gid` is updated old->new.
4. Cache is refreshed to avoid false orphan import in same cycle.
5. Status is pushed to `Starting`/`Downloading`.

Why this matters:
- If pivot is missed, you can get duplicates/orphans/wrong source labels.

### Quick debug checklist for each example

1. Confirm which path you executed: app add, remote add, metadata-first.
2. Check logs for reservation lines and orphan-import lines.
3. Verify DB row exists for current GID.
4. Verify `source` field (`App` vs `Remote`).
5. Verify `gid` after pivot matches active aria2 task.

### C) Why you may see `Skipping orphan import for reserved local discovery task ...`

This is expected during local magnet metadata discovery.
- The reservation prevents temporary metadata/orphan tasks from being imported as remote too early.
- Reservation should clear once add flow completes/binds.

---

If you want, next step I can create:
- a second document with sequence diagrams for magnet flow and remote flow, or
- a “first bug to fix” checklist targeting the `source=Remote` race only.

## 18) Latest Changes (Updated: February 26, 2026)

### A) Add Download: Magnet preview is now skipped when Remote Access is enabled

What changed:
- In `AddDownloadScreen`, preview fetch is skipped for `magnet:` input when `remote_enabled=true`.
- In `AddDownloadViewModel.fetchMetadata()`, a defensive guard also skips magnet metadata discovery when `remote_enabled=true`.

Why:
- Prevent local preview/discovery tasks for magnets when user intends remote-control mode.
- Reduce accidental local metadata task creation and related remote/local attribution confusion.

Files:
- `app/src/main/java/com/rabbit/downloader/ui/screens/AddDownloadScreen.kt`
- `app/src/main/java/com/rabbit/downloader/ui/viewmodels/AddDownloadViewModel.kt`

### B) Settings inner pages: subtitle text reduced slightly

What changed:
- Shared settings subtitle/description text now uses a slightly smaller size (`11.sp`).
- Applied in both:
  - `SettingSwitchItem`
  - `SettingClickableItem`

Why:
- Improve readability density in inner settings pages while keeping hierarchy clear.

File:
- `app/src/main/java/com/rabbit/downloader/ui/screens/settings/SettingsUiComponents.kt`

## 19) Technical A-Z Index (Code + Architecture)

Use this as a quick lookup map from concept to code.

- A - `Aria2ProcessManager`: starts/stops aria2 binary with current settings (including remote RPC listen behavior).
- B - `BroadcastReceiver` patterns: network/power triggers feed worker behavior (see worker + scheduling logic).
- C - Compose screens: `ui/screens/*` render state, delegate actions to ViewModels.
- D - Database: Room (`AppDatabase`, `AppDao`, `Download`) is UI source of truth.
- E - Engine reconciliation: worker synchronizes DB rows with aria2/yt-dlp task reality every poll cycle.
- F - `fetchTorrentMetadata`: magnet/torrent metadata discovery state machine in `AddDownloadViewModel`.
- G - GID lifecycle: creation, pivot (`followedBy`), dedupe, orphan handling.
- H - `handleOrphanedTask`: key remote import vs cleanup decision point in worker.
- I - Intents: app accepts shared links, magnet URIs, and `.torrent` file content URIs.
- J - JSON-RPC: typed requests/responses under `network/model/*`, sent via `Aria2Client`.
- K - Kotlin coroutines: ViewModel + worker async orchestration and cancellation handling.
- L - Local vs Remote source: `Download.source` labels provenance (`App` / `Remote`).
- M - Magnet flow: metadata-first and direct-add paths, including reservation and pivot logic.
- N - Notifications: progress + service/status channels updated by worker.
- O - Orphan tasks: unknown engine tasks are bound/imported/removed based on policy.
- P - Policy gates: wifi/battery/time/network rules via worker + `service/core` helpers.
- Q - Queue semantics: `Pending`/`Waiting`/`Paused` transitions guarded against unsafe downgrades.
- R - Repository layer: `DownloadRepository` centralizes DB writes, settings, and enqueue operations.
- S - Settings system: stored via repository keys (`remote_enabled`, `hide_quality_preview`, etc.).
- T - Torrent controls: select-file persistence, metadata save, discovery cleanup, hash matching.
- U - UI state flows: `StateFlow` in ViewModels drives Compose recomposition.
- V - Video metadata: `YoutubeDLManager` fetches formats/playlists and stream headers.
- W - WorkManager: `DownloadWorker` long-running orchestrator loop for sync and policy enforcement.
- X - eXternal control: remote RPC mode keeps worker alive and permits remote-origin task import.
- Y - yt-dlp engine: handles extraction/download jobs not suitable for direct aria2 URL mode.
- Z - Zero-downtime mindset: reconcile and adopt existing tasks when possible to avoid duplicate engine work.

## 20) Code File Index (A to Z by major file/function)

Core:
- `MainActivity.kt`: startup intent ingestion + worker enqueue.
- `Aria2ProcessManager.kt`: aria2 process bootstrap/config arguments.
- `YoutubeDLManager.kt`: metadata extraction + yt-dlp execution.
- `NotificationHelper.kt`: channels and notification composition.

Data:
- `data/Download.kt`: entity schema.
- `data/AppDao.kt`: DB access API.
- `data/DownloadRepository.kt`: transactional app operations, settings, and work enqueue.
- `data/AppDatabase.kt`: Room database provider.

Network:
- `network/Aria2Client.kt`: RPC service entry point.
- `network/model/*`: RPC request/response models.
- `network/AriaRpcService.kt`: Retrofit API definition.

Worker + reconciliation:
- `service/DownloadWorker.kt`: orchestration loop and sync lifecycle.
- `service/core/EngineTaskMatcher.kt`: task-row matching heuristics.
- `service/core/AriaTaskStatusMapper.kt`: raw engine status -> app status mapping.
- `service/core/TaskReconciliationStrategy.kt`: conflict resolution strategy.
- `service/core/PolicyGateEvaluator.kt`: gating decisions.

Add flow:
- `ui/viewmodels/AddDownloadViewModel.kt`:
  - `onUrlChanged`
  - `fetchMetadata`
  - `fetchTorrentMetadata`
  - `addDownload`
  - `addTorrentDownload`
- `ui/screens/AddDownloadScreen.kt`: add UI, metadata preview triggers, submit controls.

Settings UI:
- `ui/screens/SettingsScreen.kt`: top-level settings page.
- `ui/screens/settings/SettingsUiComponents.kt`: shared rows/cards/text styles for inner pages.
- `ui/screens/settings/RemoteAccessSection.kt`: remote toggles and RPC-related controls.
- `ui/screens/settings/AppearanceMediaSections.kt`: appearance/media behavior.
- `ui/screens/settings/SchedulingNetworkSections.kt`: network/schedule controls.
- `ui/screens/settings/PerformanceAndOpsSections.kt`: engine/perf/cleanup tools.
- `ui/screens/settings/SecurityPrivacySection.kt`: lock/privacy/permissions controls.
- `ui/viewmodels/SettingsViewModel.kt`: state + persistence for all settings sections.

Navigation + screens:
- `ui/navigation/NavGraph.kt`: route definitions and composable destination graph.
- `ui/screens/DashboardScreen.kt`: main downloads list and actions.
- `ui/screens/DownloadDetailsScreen.kt`: per-download detail and controls.
- `ui/viewmodels/DownloadDetailsViewModel.kt`: detail-level state and actions.

Theme/system:
- `ui/theme/*`: color/typography/shape/tokens.
- `ui/theme/DesignSystem.kt`: shared spacing/shape/elevation/settings tokens.

Tests (important starting points):
- `app/src/test/java/com/rabbit/downloader/service/core/*`
- `app/src/test/java/com/rabbit/downloader/ui/viewmodels/core/TorrentDiscoveryPolicyTest.kt`
- `app/src/androidTest/java/com/rabbit/downloader/ui/screens/DownloadListUiTest.kt`
