# Rabbit Downloader QA Checklist

> Last Updated: 2026-02-25


Use this checklist before release candidates and production builds.

## Test Environment

- [ ] Device model and Android version recorded
- [ ] App version/build variant recorded
- [ ] Fresh install or update path noted
- [ ] Network conditions available:
- [ ] Stable Wi-Fi
- [ ] Mobile data
- [ ] Offline mode (airplane/no internet)

## 1. Core Add Download Flows

### 1.1 Add Direct URL
- [ ] Add a valid file URL
- [ ] Download appears in Active list immediately
- [ ] Status transitions: `Pending/Starting -> Downloading -> Completed`
- [ ] File size and progress update correctly
- [ ] Completed item moves to Finished list

### 1.2 Add Torrent File (`.torrent`)
- [ ] Import `.torrent` file
- [ ] Metadata/title resolves (not stuck on placeholder)
- [ ] Progress updates continuously
- [ ] Completes or seeds depending on seeding setting

### 1.3 Add Magnet Link
- [ ] Add magnet link
- [ ] Metadata phase occurs, then transitions to real task
- [ ] No duplicate/ghost rows after metadata pivot
- [ ] Final task continues correctly

## 2. Pause/Resume Behavior

### 2.1 Single Download
- [ ] Pause action sets status to `Paused`
- [ ] Resume action returns to runnable state and continues
- [ ] No status flip-flop (`Paused` <-> `Downloading`) after action

### 2.2 Pause/Resume All
- [ ] Pause All pauses all runnable downloads
- [ ] Resume All resumes eligible downloads
- [ ] No item remains incorrectly stuck unless rule-blocked

## 3. Network and Waiting State Logic

### 3.1 Internet Off While Download Exists
- [ ] Turn internet off during active/queued download
- [ ] Status becomes waiting (not stuck at `Starting`)
- [ ] No false `Completed` progress notification shown

### 3.2 Internet Restored
- [ ] Turn internet back on
- [ ] Waiting download resumes automatically
- [ ] Does not incorrectly move to `Paused`

### 3.3 Wi-Fi Only Rule
- [ ] Enable Wi-Fi only, switch to mobile data
- [ ] Status shows `Waiting for Wi-Fi`
- [ ] Reconnect Wi-Fi, download resumes

## 4. Schedule and Battery Guard Rules

### 4.1 Scheduled Start
- [ ] Set future schedule in details
- [ ] Status becomes `Waiting (Scheduled)`
- [ ] Download starts at/after scheduled time

### 4.2 Battery Guard
- [ ] Trigger low battery condition (or simulated)
- [ ] Status becomes `Waiting (Low Battery)`
- [ ] Download resumes when condition clears

## 5. Status Colors (UI)

- [ ] `Waiting` shows orange
- [ ] `Waiting for Wi-Fi` shows orange
- [ ] `Waiting (Low Battery)` shows orange
- [ ] `Waiting (Scheduled)` shows orange
- [ ] Color behavior matches in:
- [ ] Dashboard list item
- [ ] Download details progress section

## 5.1 Empty State Layout

- [ ] Active tab empty state top spacing looks intentional on tall screens
- [ ] Finished tab empty state top spacing looks intentional on tall screens
- [ ] Active tab empty-state primary button uses compact size
- [ ] Finished tab empty-state primary button uses compact size
- [ ] Finished tab empty-state has no `Refresh` text link

## 6. Notifications

### 6.1 Active Download Notification
- [ ] Progress notification appears during active transfer
- [ ] Percentage/speed text updates

### 6.2 Waiting Notification
- [ ] When queued/waiting without active transfer, foreground notification is indeterminate
- [ ] Waiting reason text is appropriate (network/Wi-Fi/battery/scheduled)

### 6.3 Completion Notification
- [ ] Completion alert appears once on completion
- [ ] No fake `100%` terminal state while only waiting

### 6.4 Remote Access Secret Privacy
- [ ] Remote-access notification masks RPC secret (no full token disclosure)

## 7. File Actions and Deletion

### 7.1 Open/Share
- [ ] Completed file opens from list/details
- [ ] Share works from list/details
- [ ] Handles fallback path rescue if direct path missing
- [ ] If blocked by permission/security policy, user gets clear settings CTA message

### 7.2 Delete
- [ ] Delete removes DB entry
- [ ] Optional "delete file from storage" works
- [ ] Deleted task does not reappear as ghost item

## 8. Widget and Background Worker

### 8.1 Widget
- [ ] Active downloads shown in widget
- [ ] Recent completed shown as expected
- [ ] Widget refreshes after status changes
- [ ] Widget preview appears in launcher picker (no blank preview)

### 8.2 Worker Lifecycle
- [ ] Worker stays active while downloads/remote mode require it
- [ ] Worker stops when idle and remote disabled
- [ ] Refresh action can recover/update engine state

## 9. Remote Access (If Enabled)

- [ ] Enable remote access and verify notification
- [ ] Disable remote access and verify notification cleanup
- [ ] No conflict between remote state and local pause/resume
- [ ] RPC token field is masked by default and reveal toggle works

## 9.1 Security & Permission UX

- [ ] Security & Privacy section present in Settings
- [ ] App lock toggle behaves correctly with/without device credential configured
- [ ] Android 13+ startup requests only notification permission
- [ ] Network Transparency screen messaging matches actual runtime behavior

## 10. Regression Smoke Test (15-20 minutes)

- [ ] Add URL + magnet + torrent in one session
- [ ] Pause/resume repeatedly
- [ ] Toggle internet on/off multiple times
- [ ] Open details and return to dashboard repeatedly
- [ ] Verify no crashes, no stuck invalid states, no ghost duplicates

## 10.1 Regression Unit Suite (Local)

- [ ] `com.rabbit.downloader.util.YtdlpUpdatePolicyTest`
- [ ] `com.rabbit.downloader.util.DownloadStatusTransitionTest`
- [ ] `com.rabbit.downloader.network.model.JsonRpcParamsTest`
- [ ] `com.rabbit.downloader.network.AriaRpcServiceTest`
- [ ] `com.rabbit.downloader.network.AriaTaskSnapshotServiceTest`

## 11. Performance/Resource Spot Check

- [ ] Memory usage remains stable over repeated actions
- [ ] No visible UI jank during polling updates
- [ ] Notification updates remain responsive

## Sign-off

- Tester:
- Date:
- Build:
- Device:
- Overall result: [ ] PASS  [ ] FAIL
- Notes:
