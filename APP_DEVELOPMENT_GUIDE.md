# Rabbit Downloader App Development Guide (Full Logic Walkthrough)

This guide is a developer-focused, code-level walkthrough of the app. It explains each logic area and how the pieces work together. Use it to debug, extend, or safely refactor.

## 1) App Boot and Lifecycle

### Application start
- `MyApplication.onCreate()` is the app-level entry point. Use this for global init.
Code explanation:
1. Runs once per process.
2. Safe place to initialize singletons or global services.

### Activity start and intent intake
- `MainActivity.onCreate()` sets up Compose and the top-level app ViewModel.
- `MainActivity.handleIntent()` parses:
  - shared URLs and magnets
  - `.torrent` content URIs
- For torrent URIs it calls `queueTorrentUriForAddDownload()` and stores the pending URI in `AppViewModel`.
Code explanation:
1. `onCreate()` builds the Compose tree, initializes `AppViewModel`, and kicks worker scheduling.
2. `handleIntent()` checks `Intent.action` and extracts `Uri` or shared text.
3. For `.torrent` content URIs:
   - stores pending URI in `AppViewModel`
   - triggers Add screen path to prefill the input

### Worker scheduling
- `AppViewModel.enqueueDownloadWork()` delegates to the repository.
- `DownloadRepository.enqueueDownloadWork()` schedules `DownloadWorker` via WorkManager.
Code explanation:
1. `AppViewModel.enqueueDownloadWork()` is the single call site from UI/lifecycle.
2. `DownloadRepository.enqueueDownloadWork()` builds WorkManager request and enqueues it.
3. Worker runs even when app is idle; it self-stops when no active tasks.

### Navigation graph
`NavGraph()` wires routes:
- `DashboardScreen`, `SettingsScreen`, `DownloadDetailsScreen`
- `AddDownloadScreen` as a dialog route
- `DebugTasksScreen`, `TorrentDiagnosticsScreen`, `NetworkTransparencyScreen`
- `AriaNgScreen` for RPC UI
- `VideoPlayerScreen` for in-app playback
Code explanation:
1. `NavHost` defines all routes.
2. `AddDownloadScreen` is a dialog route to keep context.
3. `PlayerHeaderCache` is used to pass stream headers safely when navigating to player.

## 2) Core Data Model

### `Download` (Room entity)
File: `app/src/main/java/com/rabbit/downloader/data/Download.kt`

Key fields:
- Identity: `id`, `gid`, `url`
- Engine: `engine` (`aria2` or `yt-dlp`)
- State: `status`, `progress`, `downloadSpeed`, `uploadSpeed`, `eta`
- Torrent/media: `torrentData`, `infoHash`, `format`, `quality`
- Ownership: `source` (`App` or `Remote`)
- Coordination: `lastManualAction`, `scheduledStartTime`, retry counters

Important rule:
- `gid` can change for magnets when aria2 pivots from metadata task to real task.
Code explanation:
1. DB row is the UI source-of-truth.
2. `gid` is engine task id and can be replaced when magnet metadata resolves.
3. `source` determines if row was created locally or imported from remote RPC.

### `AppDao`
File: `app/src/main/java/com/rabbit/downloader/data/AppDao.kt`

Responsibilities:
- CRUD and update methods for `Download`
- Settings storage (`Setting` table)
- Fine-grained updates (status, title, file path, metadata, speed limits)
Code explanation:
1. `getDownloadsByStatus` drives dashboard flows.
2. `updateStatus` has variants for GID or URL updates.
3. Settings are key/value rows, read and persisted here.

### `DownloadRepository`
File: `app/src/main/java/com/rabbit/downloader/data/DownloadRepository.kt`

Responsibilities:
- All DB access and transactional updates
- WorkManager enqueue
- Duplicate detection
- Cleanup and deletion
- Settings read/write
- RPC token management
- Helper behaviors like “recently deleted GID” and “discovery reserved GID”
Code explanation:
1. Repository wraps DB + settings + engine RPC where needed.
2. `markDiscoveryReserved` and `isDiscoveryReserved` prevent remote orphan import.
3. `markAsDeleted` and `isRecentlyDeleted` avoid resurrecting removed tasks.
4. `updateStatus` centralizes state transitions and notifications.

## 3) Add Download Flow (URL, Video, Torrent)

### A) User input handling
File: `app/src/main/java/com/rabbit/downloader/ui/viewmodels/AddDownloadViewModel.kt`

Logic:
- `onUrlChanged()`:
  - clears previous metadata/errors/selection
  - extracts a best-effort title (magnet `dn`, content URI display name, URL path segment)
  - sets policy error if restricted
Code explanation:
1. Resets preview state on every new URL to avoid stale metadata.
2. Extracts display name using URI parsing or content resolver.
3. If `PolicyValidator.isRestricted(...)` returns true, it sets the error state immediately.

### B) Metadata fetch routing
`AddDownloadScreen` triggers `fetchMetadata()` when input changes.

Decision rules in `fetchMetadata()`:
- If restricted -> error and return.
- If `remote_enabled=true` and input is magnet -> skip metadata preview.
- If magnet/torrent/local URI -> `fetchTorrentMetadata()`.
- Otherwise -> yt-dlp metadata or playlist discovery.
Code explanation:
1. Debounce delay prevents repeated calls while user is typing.
2. Remote mode skips magnet preview to avoid local metadata tasks.
3. Torrent-like input routes to aria2 discovery flow.
4. Non-torrent routes to yt-dlp metadata fetch.

### C) Video metadata and playlists
Logic:
- `isPotentialPlaylist()` identifies playlist-like URLs.
- For playlists, entries are fetched first so UI can show item list.
- For YouTube mix edge cases, a fallback entry may be generated.
- If metadata exists, selected format defaults to `best` or `bestaudio`.
Code explanation:
1. Playlist detection prefers explicit `list=` or `/playlist`.
2. Playlist fetch returns entries for multi-download selection.
3. `selectedFormatId` defaults based on Video/Audio mode.

### D) Torrent metadata discovery
Method: `fetchTorrentMetadata()`

Key steps:
1. Ensure aria2 is running.
2. Build RPC token and options.
3. Add metadata task (`aria2.addUri` or `aria2.addTorrent`).
4. Reserve discovery GID via `DownloadRepository.markDiscoveryReserved(gid)`.
5. Poll `tellStatus` and resolve:
   - `followedBy` pivot
   - infoHash scan
   - real file list extraction
6. Populate `_torrentFiles` and `_torrentMetadata`.
7. Clean up on failure or after completion (task + temp files).

Reservation is critical to prevent worker from importing metadata tasks as remote orphans.
Code explanation:
1. `aria2.addUri` or `aria2.addTorrent` creates a temporary metadata task.
2. `DownloadRepository.markDiscoveryReserved(gid)` flags it for the worker.
3. Poll loop inspects `tellStatus`, then matches real task via infoHash or `followedBy`.
4. When real files appear, it populates file list and metadata.
5. `cleanupDiscoveryTask` removes temporary tasks and clears reservation.

### E) Add regular URL or video download
Method: `addDownload(...)`

Logic:
1. Reject restricted URLs.
2. If local `.torrent` URI:
   - read bytes -> base64 -> insert DB row
3. Duplicate check (`findDuplicateDownload`).
4. Check for existing files in `Downloads/Rabbit`.
5. Decide engine:
   - video-like -> `yt-dlp`
   - direct file -> `aria2`
6. Insert DB row and enqueue worker.
Code explanation:
1. Torrent file URIs are converted to base64 and stored in DB.
2. Duplicate detection uses URL/title/torrentData.
3. Engine selection:
   - `yt-dlp` for video/playlist cases
   - `aria2` for direct file cases
4. Inserted row is always `source="App"` and then worker is enqueued.

### F) Add torrent download with file selection
Method: `addTorrentDownload(...)`

Logic:
1. Ensure metadata and file selection exist.
2. Build `select-file` option and persist it in `quality`.
3. Duplicate handling:
   - normal duplicate -> abort
   - `source=Remote` + aria2 -> allowed to adopt
4. Optional cleanup if `force_clean_start=true`.
5. Reuse discovery GID when healthy; otherwise add a new task.
6. Handle duplicate infohash (`errorCode=12`):
   - cleanup stale tasks
   - retry add once
   - bind to healthy existing GID
7. Canonicalize to a single GID per infohash.
8. Insert DB row, clear reservation, enqueue worker, cleanup siblings.
Code explanation:
1. File selection is stored as `quality="torrent_select:<csv>"`.
2. `force_clean_start` clears stale tasks and file artifacts.
3. Reuse discovery task if healthy to avoid duplicate engines.
4. If aria2 returns error code 12, it retries after cleanup.
5. Final GID is canonicalized by infoHash before DB insert.

## 4) Worker Orchestration

### Entry point
File: `app/src/main/java/com/rabbit/downloader/service/DownloadWorker.kt`

Main loop (`startPollingLoop()`):
1. Refresh settings and policy caches.
2. Evaluate policy gates:
   - internet, Wi-Fi only, battery, Night Owl schedule
3. Apply `PolicyGateEvaluator` decision.
4. If blocked:
   - pause running tasks
   - mark DB waiting reason
5. If allowed:
   - resume runnable tasks
   - poll aria2 snapshot
   - sync active/waiting/stopped groups
6. Sync yt-dlp jobs.
7. Update notifications and widgets.
8. Exit if idle and remote access disabled.
Code explanation:
1. Cache refresh is rate-limited to avoid excessive IO.
2. Policy gate decides if work is allowed this cycle.
3. When blocked, all active engine tasks are paused and DB is updated to `Waiting*`.
4. When allowed, it reconciles DB rows with engine snapshots.

### Active tasks
Method: `syncActiveTasks(...)`
- Computes progress, speeds, ETA.
- Uses `AriaTaskStatusMapper.mapActiveTaskStatus(...)`.
Code explanation:
1. For each active task, it updates progress and speed fields.
2. Status is derived from progress and torrent seeding settings.

### Waiting tasks
Method: `syncWaitingTasks(...)`
- Uses `TaskReconciliationStrategy.resolveWaitingTask(...)`.
- Decides whether to pause/unpause or update DB status.
Code explanation:
1. Uses engine status + DB status + recent edit time.
2. Resolves conflicts (paused vs waiting vs runnable).

### Stopped tasks
Method: `syncStoppedTasks(...)`
- Determines terminal state or retry path.
- Retry uses per-download policy keys and schedules.
Code explanation:
1. Maps engine stop reason to app status.
2. Uses retry policy with backoff schedule.
3. Updates DB and reschedules when appropriate.

### Magnet GID pivots
Method: `syncMagnetGidPivots(...)`
- Detects metadata -> real task change.
- Updates DB GID and cache to avoid orphan import.
Code explanation:
1. Looks for `followedBy` or infoHash-linked tasks.
2. Updates DB GID and internal cache in the same cycle.

### Orphan tasks
Method: `handleOrphanedTask(...)`

Decision sequence:
1. Ignore recently deleted GIDs.
2. Ignore discovery-reserved GIDs.
3. Skip metadata-only transient tasks.
4. Try to bind to recent app row.
5. If remote mode enabled, import as `source=Remote`.
6. Otherwise remove/ignore.
Code explanation:
1. Orphan import depends on `remote_enabled`.
2. Grace windows avoid importing tasks created by local metadata discovery.
3. When imported, `source="Remote"` is applied.

## 5) Service Core Logic (Pure Helpers)

Files: `app/src/main/java/com/rabbit/downloader/service/core/*`

- `PolicyGateEvaluator`
  - maps boolean conditions to `rulesSatisfied` + reason string
- `TaskReconciliationStrategy`
  - resolves paused vs waiting vs runnable conflicts
- `AriaTaskStatusMapper`
  - converts engine state to app status
- `EngineTaskMatcher`
  - matches engine task to DB row by GID, infoHash, URI, or name fallback

These are safe targets for logic changes because they are pure and testable.
Code explanation:
1. These helpers do no IO and are deterministic.
2. Unit tests cover these to prevent regressions.

## 6) Settings System

### UI to persistence path
1. Compose section calls `SettingsViewModel.updateXxx(...)`.
2. ViewModel updates `SettingsUiState`.
3. ViewModel persists via `DownloadRepository.setSetting(...)`.
4. If runtime-sensitive, it enqueues worker for refresh.
Code explanation:
1. Each update method writes a specific key.
2. Some settings trigger immediate worker refresh (Wi-Fi, battery, limits).
3. Others are purely UI-level (theme, app lock) and update additional timestamps.

### Files
- `SettingsScreen.kt` (category navigation)
- `SettingsViewModel.kt` (state + persistence)
- Section composables in `ui/screens/settings/*`

### Shared UI components
`SettingsUiComponents.kt` contains:
- `SettingsCategory`
- `SettingSwitchItem`
- `SettingClickableItem`
- `UserAgentSelectionDialog`
- `TimePickerDialog`
Code explanation:
1. `SettingsCategory` renders a labeled card wrapper and optional reset.
2. `SettingSwitchItem` is a standard toggle row with optional description.
3. `SettingClickableItem` is a row with chevron for navigation.
4. `UserAgentSelectionDialog` supports preset radio options and custom input.
5. `formatTimeDisplay` converts 24h to 12h label strings.

## 7) Notifications and Widgets

Main files:
- `NotificationHelper.kt`
- `DownloadWorker.getForegroundInfo()`
- widget classes under `app/src/main/java/com/rabbit/downloader/widget/*`

Behavior:
- Worker runs as a foreground task.
- Progress and status notifications update each cycle.
- Widget reflects DB state via repository notifications.
Code explanation:
1. `getForegroundInfo()` returns the main notification for long-running work.
2. Secondary notifications show active progress or waiting reasons.
3. Widget is updated after DB sync to match UI list.

## 8) Remote Access and AriaNg

Remote access is controlled by setting `remote_enabled`:
- When enabled, worker keeps running to observe remote tasks.
- Unknown tasks can be imported as `source=Remote`.

AriaNg:
- `AriaNgScreen` uses RPC token and localhost IP for WebView access.
Code explanation:
1. Token is pulled from repository settings.
2. Localhost is used to access the embedded RPC service.

## 9) Debugging Playbooks

### App-added torrent becomes `Remote`
Check:
- Reservation in `fetchTorrentMetadata`
- orphan import timing in `handleOrphanedTask`
- duplicate adoption in `addTorrentDownload`

### Remote task not showing in list
Check:
- `remote_enabled=true`
- orphan grace timer increments

### Duplicate tasks
Check:
- infoHash canonicalization in `addTorrentDownload`
- `syncMagnetGidPivots`
- sibling cleanup by infoHash

### Waiting forever
Check:
- `PolicyGateEvaluator` output
- `TaskReconciliationStrategy.resolveWaitingTask`
- current settings (Wi-Fi, battery, Night Owl)
Code explanation:
1. Most “Waiting” states are policy-gated.
2. If rules are satisfied but engine is paused, reconciliation logic is suspect.

## 10) Test Entry Points

Unit tests:
- `app/src/test/java/com/rabbit/downloader/service/core/*`
- `app/src/test/java/com/rabbit/downloader/util/*`
- `app/src/test/java/com/rabbit/downloader/network/*`

Instrumentation:
- `app/src/androidTest/java/com/rabbit/downloader/ui/screens/*`
- `app/src/androidTest/java/com/rabbit/downloader/service/core/*`

Commands:
- `./gradlew :app:test`
- `./gradlew :app:connectedCheck`

## 11) Hotspots (High Risk)

Be cautious editing:
- `DownloadWorker.handleOrphanedTask`
- `DownloadWorker.syncMagnetGidPivots`
- `DownloadWorker.syncWaitingTasks`
- `DownloadWorker.syncStoppedTasks`
- `AddDownloadViewModel.fetchTorrentMetadata`
- `AddDownloadViewModel.addTorrentDownload`
- `DownloadRepository.updateStatus`

## 12) Quick Glossary

- `GID`: aria2 task ID
- `Orphan`: engine task with no DB row
- `Pivot`: metadata task GID replaced by real task GID
- `Reconciliation`: worker’s sync loop
- `source=App`: app-initiated
- `source=Remote`: imported from remote RPC tasks
