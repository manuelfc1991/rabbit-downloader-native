# Rabbit Downloader Quick Smoke (5-10 min)

> Last Updated: 2026-02-25


Use this before every release build.

## Setup
- [ ] Fresh app launch
- [ ] Internet ON
- [ ] Notification permission granted
- [ ] Settings opens in Basic mode by default (Advanced OFF)

## Core Flow
- [ ] Add one direct URL download
- [ ] Status flow reaches `Downloading`
- [ ] Pause, then Resume works
- [ ] Download completes and moves to Finished

## Torrent/Magnet Flow
- [ ] Add one torrent or magnet
- [ ] Metadata resolves (not stuck on placeholder)
- [ ] Task starts downloading (or waiting correctly if constrained)

## Offline/Recovery
- [ ] Turn internet OFF during a runnable download
- [ ] Status becomes waiting (not stuck on `Starting`)
- [ ] Waiting notification is indeterminate (not fake 100%)
- [ ] Turn internet ON
- [ ] Download resumes (does not wrongly switch to `Paused`)

## Waiting Status UI
- [ ] `Waiting` state text is visible
- [ ] Waiting color is orange in Dashboard
- [ ] Waiting color is orange in Details

## Empty State UI
- [ ] Active tab empty state has balanced top spacing (not too high, not pinned to top)
- [ ] Finished tab empty state has balanced top spacing (matches active style)
- [ ] Active tab main button appears compact/smaller
- [ ] Finished tab main button appears compact/smaller
- [ ] Finished tab does not show a `Refresh` link in empty state

## Notifications
- [ ] Active progress notification updates during download
- [ ] Waiting notification shown when queued/no active transfer
- [ ] Completion notification appears once on finish

## File Actions
- [ ] Open completed file works
- [ ] Share completed file works
- [ ] Torrent details -> Files tab shows torrent content/file list correctly

## Security/Privacy
- [ ] App lock ON: app requires credential on reopen
- [ ] App lock OFF: app reopens without credential
- [ ] Remote notification does not expose full RPC secret (masked)
- [ ] Remote settings token field is masked by default and reveals only on tap

## Permission Messaging
- [ ] Android 13+: startup prompt is notifications only
- [ ] Open/share fallback shows clear media permission guidance when blocked

## Widget
- [ ] Widget picker shows preview tile/layout (not blank)

## Final Sanity
- [ ] No crash during add/pause/resume/network toggle
- [ ] No ghost duplicate tasks after metadata pivot
- [ ] App remains responsive

## Result
- [ ] PASS
- [ ] FAIL
- Notes:
