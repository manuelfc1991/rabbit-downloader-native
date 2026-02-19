# Maintainability Notes

## Current Boundaries
- `DownloadRepository`: persistence and local state update orchestration.
- `DownloadWorker`: runtime reconciliation between DB state and aria2/yt-dlp engines.
- `AriaRpcService`: typed access layer for aria2 JSON-RPC calls.
- `YtdlpUpdatePolicy`: centralized policy for startup/recovery/manual yt-dlp updates.
- `DownloadStatusTransition`: status transition guard rules.

## Status Transition Rules
- Terminal states: `Completed`, `Seeding`.
- Active-or-waiting states: `Pending`, `Starting`, `Downloading`, any `Waiting*`.
- Terminal -> active/waiting is blocked unless one of:
  - recent manual action,
  - reset scenario,
  - explicit progress-drop transition.

## Logging Rules
- Use debug logs for high-volume loop/polling only when `debug_mode=true`.
- Use info logs for state changes.
- Use warning/error logs for actionable failures only.

## RPC Style Rules
- Prefer `AriaRpcService` over direct `Aria2Client.service` in viewmodels/services.
- When a raw request is necessary, use `JsonRpcParams` helpers for params.
- Avoid inline `listOf(token, ...)` in RPC request construction.

## Test Priorities
- Duplicate torrent/infohash recovery.
- Pause/unpause race conditions.
- Status transition edge cases around terminal states.
- Update policy behavior (startup/recovery/manual).

