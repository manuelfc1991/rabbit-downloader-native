# Rabbit Downloader App Study Guide (Code-Level, Step-by-Step)

This document explains the app from startup to download completion using actual code paths in this repository.
Use it as a learning map, debugging guide, and safe-change checklist.

## 1) What This App Does

Rabbit Downloader is an Android downloader with two engines:
- `aria2` for regular files, torrents, magnets
- `yt-dlp` for video/audio extraction and metadata

Core architecture rule:
1. UI writes desired state to Room DB.
2. `DownloadWorker` reconciles DB state with engine state.
3. UI renders DB flows.

That means the DB row is the app’s source-of-truth for what the user sees.

## 2) Study Order (Do This First)

Read in this exact order:
1. `README.md`
2. `app/src/main/java/com/rabbit/downloader/MainActivity.kt`
3. `app/src/main/java/com/rabbit/downloader/ui/navigation/NavGraph.kt`
4. `app/src/main/java/com/rabbit/downloader/data/Download.kt`
5. `app/src/main/java/com/rabbit/downloader/data/AppDao.kt`
6. `app/src/main/java/com/rabbit/downloader/data/DownloadRepository.kt`
7. `app/src/main/java/com/rabbit/downloader/ui/viewmodels/AddDownloadViewModel.kt`
8. `app/src/main/java/com/rabbit/downloader/service/DownloadWorker.kt`
9. `app/src/main/java/com/rabbit/downloader/service/core/*.kt`
10. `app/src/main/java/com/rabbit/downloader/ui/viewmodels/SettingsViewModel.kt`
11. `app/src/main/java/com/rabbit/downloader/ui/screens/settings/*.kt`

Then read supporting docs:
- `ENGINE_ARCHITECTURE.md`
- `ARCHITECTURE_MAINTAINABILITY.md`
- `ARIA2_CONFIG.md`

## 3) Project Map (Mental Model)

- `data/`
  - `Download.kt`: Room entity (download row)
  - `AppDao.kt`: SQL operations
  - `DownloadRepository.kt`: all DB + settings + enqueue + cleanup orchestration
- `service/`
  - `DownloadWorker.kt`: main long-running sync loop
  - `service/core/*`: pure decision helpers (status mapping, matching, policy)
- `ui/viewmodels/`
  - screen state and user actions (`AddDownloadViewModel`, `SettingsViewModel`, etc.)
- `ui/screens/`
  - Compose UI that reads state and triggers ViewModel actions
- `network/`
  - typed aria2 JSON-RPC API calls
- app root helpers
  - `Aria2ProcessManager.kt`
  - `YoutubeDLManager.kt`
  - `NotificationHelper.kt`

## 4) Startup Flow: Exact Steps + Code

### Step 1: App process starts
- `MyApplication.onCreate()` initializes app-level setup.

### Step 2: Activity starts and reads incoming intents
- `MainActivity.onCreate()` creates app-level ViewModel and Compose UI.
- `handleIntent()` inspects `ACTION_VIEW` / `ACTION_SEND` inputs:
  - URL/magnet shared text
  - `.torrent` content URI
- On `.torrent` URI, it calls `queueTorrentUriForAddDownload()` and stores it in `AppViewModel`.

### Step 3: Worker is enqueued
- `AppViewModel.enqueueDownloadWork()` delegates to repository.
- `DownloadRepository.enqueueDownloadWork()` schedules `DownloadWorker` via WorkManager.

### Step 4: Navigation graph is mounted
- `NavGraph()` sets start destination and routes:
  - Dashboard, Settings, Add dialog, Download details
  - Debug/Torrent diagnostics, Network transparency, Player, AriaNg

### Step 5: App lock path (if enabled)
- `MainActivity.maybeRequireAppLock()` -> `refreshAppLockState()` -> `promptForAppUnlock()`.
- This path is controlled by settings (`app_lock_enabled`, timeout seconds).

## 5) Main Domain Model (DB Row)

`Download` (`data/Download.kt`) is the key row model used everywhere.

Important fields:
- Identity: `id`, `gid`, `url`
- Engine: `engine` (`aria2` or `yt-dlp`)
- State: `status`, `progress`, `downloadSpeed`, `uploadSpeed`, `eta`
- Media/torrent: `format`, `quality`, `torrentData`, `infoHash`
- Ownership/provenance: `source` (`App` vs `Remote`)
- Coordination: `lastManualAction`, `scheduledStartTime`, retry counters

Practical rule:
- `gid` can change for magnets when metadata task pivots to real task (`followedBy` flow).

## 6) Add Download Flow (Complete)

### A) Input typing and immediate classification
Code path:
- `AddDownloadScreen` (`LaunchedEffect(text)`)
- `AddDownloadViewModel.onUrlChanged()`

What happens:
1. URL text updates local and ViewModel state.
2. Previous metadata/torrent selection/error state is cleared.
3. File name extraction attempts:
   - magnet `dn` query
   - `content://` display name
   - URL last path segment
4. Restricted policy is checked via `PolicyValidator`.

### B) Metadata fetch decision
Code path:
- `AddDownloadScreen` decides preview behavior
- `AddDownloadViewModel.fetchMetadata(url)`

Decision logic:
1. Debounced fetch (`delay(300)`).
2. If URL restricted -> set error and stop.
3. If `remote_enabled=true` and URL is magnet, preview fetch is skipped.
4. If magnet/torrent/local URI -> `fetchTorrentMetadata(url)`.
5. Else -> yt-dlp metadata or playlist resolution.

### C) Video/playlist metadata
Code path:
- `YoutubeDLManager.getMetadata()`
- `YoutubeDLManager.getPlaylistEntries()`
- `AddDownloadViewModel.isPotentialPlaylist()`

Behavior:
1. Playlist-like URL fetches entries first.
2. For YouTube mix edge cases, fallback entry can be synthesized.
3. Selected format defaults to `best` or `bestaudio` based on mode.

### D) Torrent metadata discovery
Code path:
- `AddDownloadViewModel.fetchTorrentMetadata()`
- `TorrentDiscoveryPolicy.*`

Step-by-step:
1. Ensure aria2 process is running (`Aria2ProcessManager.startAria2()` if needed).
2. Build RPC token and discovery options.
3. Add temporary metadata task (`aria2.addUri` or `aria2.addTorrent`).
4. Reserve discovery GID via `DownloadRepository.markDiscoveryReserved(gid)`.
5. Poll `aria2.tellStatus` in loop.
6. Resolve candidate task using:
   - `followedBy`
   - infoHash lookup fallback
7. Filter real files; populate `_torrentFiles`, `_torrentMetadata`.
8. Keep or clean temporary task based on policy.
9. Always clear reservations and temp directories in `finally`.

Why reservation matters:
- Prevents worker from importing local metadata task as remote orphan.

### E) Final insertion: regular/video add
Code path:
- `AddDownloadViewModel.addDownload(...)`

Key steps:
1. Restriction check.
2. Local `.torrent` URI import path (read bytes -> base64 -> DB insert).
3. Duplicate checks (`repository.findDuplicateDownload(...)`).
4. Existing-file preflight check in `Downloads/Rabbit`.
5. Engine selection:
   - likely video URL -> `yt-dlp`
   - direct file/torrent-like -> `aria2`
6. Insert `Download` row with `source="App"`.
7. Enqueue worker.

### F) Final insertion: torrent add with file selection
Code path:
- `AddDownloadViewModel.addTorrentDownload(...)`

Key steps:
1. Require metadata + selected files.
2. Build `select-file` option (`buildTorrentSelectionValue`).
3. Duplicate handling:
   - normal duplicate -> reject
   - special case: duplicate row from `source=Remote` can be adopted
4. Optionally force-clean old tasks/files (`force_clean_start` setting).
5. Reuse healthy discovery task when possible; otherwise new add request.
6. Handle duplicate infohash (`errorCode=12`) cleanup + retry.
7. Canonicalize to one healthy task per infohash.
8. Insert DB row with final GID, selection persisted in `quality` field (`torrent_select:...`).
9. Clear discovery reservation, enqueue worker, cleanup siblings.

## 7) Worker Loop (Core Runtime)

Code entry:
- `DownloadWorker.doWork()`
- `startPollingLoop()`

Every poll cycle includes:
1. Refresh settings cache (`refreshPolicySettingsIfNeeded`, `syncGlobalSettingsIfNeeded`).
2. Check policy gates:
   - internet
   - Wi-Fi-only
   - battery guard
   - Night Owl schedule
3. Evaluate with `PolicyGateEvaluator.evaluate(...)`.
4. If blocked:
   - pause running tasks (`pauseAllIfRunning()`)
   - mark waiting reason (`updateStatusForBlockedRules()`)
5. If allowed:
   - `resumeActiveDownloads()`
   - poll aria2 snapshot (`fetchAriaSnapshot()`)
   - sync active/waiting/stopped task sets
6. Sync yt-dlp jobs (`syncActiveYoutubeDLJobs()`).
7. Update notifications and widgets (`updateStatsAndNotifications()`).
8. Exit loop if idle and remote mode disabled.

## 8) Reconciliation Logic (Most Important Code)

### A) Active tasks
- `syncActiveTasks(...)`
- Maps progress, speed, eta, status.
- Uses `AriaTaskStatusMapper.mapActiveTaskStatus(...)`.

### B) Waiting tasks
- `syncWaitingTasks(...)`
- Uses `TaskReconciliationStrategy.resolveWaitingTask(...)` to decide:
  - keep paused
  - unpause engine
  - mark DB paused
  - mark DB waiting

### C) Stopped tasks
- `syncStoppedTasks(...)`
- `mapStoppedTaskStatus(...)` determines terminal state and retry behavior.
- Retry system uses:
  - `getRetryPolicyForDownload()`
  - `isRetryDue()`
  - `scheduleRetry()`

### D) Orphan handling (remote import vs cleanup)
- `handleOrphanedTask(task)`

Key gates:
1. Is GID recently deleted?
2. Is GID reserved for local discovery?
3. Is task representable in DB by matcher?
4. Is remote enabled?
5. Is grace window needed to avoid local-race false import?

Helper used:
- `EngineTaskMatcher.isRepresentedInDb(...)`

### E) Magnet GID pivot
- `syncMagnetGidPivots(...)`

What it does:
1. Detect parent metadata task pointing to child task (`followedBy`/hash correlation).
2. Move DB row `gid` from old to new.
3. Refresh cache in same cycle.
4. Prevent duplicate/orphan split-brain.

## 9) Service Core Helpers (Pure Logic Files)

- `service/core/PolicyGateEvaluator.kt`
  - converts booleans into `rulesSatisfied + blockedReason`.
- `service/core/TaskReconciliationStrategy.kt`
  - resolves waiting-state conflict between engine and DB.
- `service/core/AriaTaskStatusMapper.kt`
  - converts raw task state/progress into app status.
- `service/core/EngineTaskMatcher.kt`
  - identity matching by GID -> infoHash -> URI -> fallback name.

These are safest files to modify first for behavior bugs because they are mostly pure and testable.

## 10) Settings Architecture (How a Toggle Becomes Behavior)

Code path:
1. User toggles in UI section composable.
2. Section calls `SettingsViewModel.updateXxx(...)`.
3. ViewModel updates `SettingsUiState`.
4. ViewModel persists key via repository.
5. For runtime-sensitive settings, it enqueues worker.
6. Worker refresh cache and applies new rules next cycle.

Main screen:
- `SettingsScreen.kt` (category routing and section rendering)

Section files:
- `AppearanceMediaSections.kt`
- `SchedulingNetworkSections.kt`
- `PerformanceAndOpsSections.kt`
- `RemoteAccessSection.kt`
- `SecurityPrivacySection.kt`
- shared components in `SettingsUiComponents.kt`

Notable current UI detail:
- `SettingSwitchItem` and `SettingClickableItem` description text uses `11.sp`.

## 11) Notifications, Widget, and Foreground Behavior

Important code:
- `DownloadWorker.getForegroundInfo()`
- `syncForegroundAndSecondaryNotifications(...)`
- `NotificationHelper.kt`
- `DownloadRepository.notifyWidget()`
- widget classes under `widget/`

Rule:
- Worker keeps foreground notification while running.
- Secondary progress/status notifications and widget are updated from DB/engine sync data.

## 12) Remote Access Behavior

Controlled by setting `remote_enabled`.

When enabled:
- Worker tends to stay alive to observe/control remote tasks.
- Orphan tasks can be imported as `source="Remote"` if they are truly unknown.

When disabled:
- Unknown tasks are treated as orphans and cleaned more aggressively.

## 13) Safe Bug-Fix Workflow

Use this process for any behavior bug:
1. Reproduce one scenario only.
2. Capture timeline logs around:
   - `AddDownloadViewModel` metadata/add
   - `DownloadWorker` snapshot/reconciliation
   - `handleOrphanedTask`
   - `syncMagnetGidPivots`
3. Confirm DB row identity (`id`, `gid`, `infoHash`, `source`, `status`).
4. Prefer minimal fix in `service/core` or one worker branch.
5. Run tests.
6. Re-run adjacent flows to check regressions.

## 14) Tests to Start With

Unit tests:
- `app/src/test/java/com/rabbit/downloader/service/core/*`
- `app/src/test/java/com/rabbit/downloader/util/*`
- `app/src/test/java/com/rabbit/downloader/network/*`

UI/instrumentation:
- `app/src/androidTest/java/com/rabbit/downloader/ui/screens/*`
- `app/src/androidTest/java/com/rabbit/downloader/service/core/*`

Commands:
- `./gradlew :app:test`
- `./gradlew :app:connectedCheck`

## 15) Debug Playbooks (Common Incidents)

### Issue: App-added torrent appears as Remote
1. Check if worker imported orphan before local bind.
2. Confirm reservation existed during discovery.
3. Verify duplicate-adoption path in `addTorrentDownload`.
4. Confirm `source` after insertion/update.

### Issue: Remote task never appears in list
1. Check orphan grace logs for increasing age.
2. If grace age always `0ms`, timer handling is broken.
3. Verify `remote_enabled=true`.

### Issue: Duplicate torrent tasks / split state
1. Check `syncMagnetGidPivots`.
2. Check infoHash canonicalization in `addTorrentDownload`.
3. Confirm sibling cleanup kept one healthy GID.

### Issue: Downloads stuck in Waiting
1. Check policy gates and blocked reason.
2. Verify `TaskReconciliationStrategy.resolveWaitingTask` output.
3. Check network/battery/schedule settings currently effective.

## 16) High-Risk Hotspots

Read carefully before editing:
- `DownloadWorker.handleOrphanedTask`
- `DownloadWorker.syncMagnetGidPivots`
- `DownloadWorker.syncWaitingTasks`
- `DownloadWorker.syncStoppedTasks`
- `AddDownloadViewModel.fetchTorrentMetadata`
- `AddDownloadViewModel.addTorrentDownload`
- `DownloadRepository.updateStatus`

## 17) Quick Glossary

- `GID`: aria2 task id
- `Orphan`: engine task not mapped to DB row
- `Pivot`: metadata GID replaced by content GID
- `Reconciliation`: worker cycle syncing DB and engine
- `Source=App`: task started from app flow
- `Source=Remote`: task imported from remote engine activity

## 18) Final Learning Advice

For fastest understanding, trace one real scenario end-to-end:
1. Paste magnet in Add screen.
2. Observe metadata resolution.
3. Tap Add with file selection.
4. Watch worker logs for GID mapping and status transitions.
5. Verify dashboard row fields in DB and UI.

That single trace teaches almost all core architecture patterns used in this app.
