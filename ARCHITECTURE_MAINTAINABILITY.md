# Maintainability Notes

> Last Updated: 2026-02-25


## Current Boundaries
- `DownloadRepository`: persistence and local state update orchestration.
- `DownloadWorker`: runtime reconciliation between DB state and aria2/yt-dlp engines.
- `AriaRpcService`: typed access layer for aria2 JSON-RPC calls.
- `YtdlpUpdatePolicy`: centralized policy for startup/recovery/manual yt-dlp updates.
- `DownloadStatusTransition`: status transition guard rules.
- `SecureSettingsStore`: encrypted secret storage for sensitive settings (RPC token).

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

## Settings UX Rules
- Reset controls must only appear for sections with modified values (dirty-state driven).
- Advanced settings visibility should be persisted (`show_advanced_settings`) and default to Basic mode for new users.

## Permission UX Rules
- Avoid bulk permission prompts at startup unless essential.
- On Android 13+, request `POST_NOTIFICATIONS` at startup and handle media permission contextually on action paths.
- On permission-denied open/share flows, provide explicit user guidance with App Settings deep-link.

## RPC Style Rules
- Prefer `AriaRpcService` over direct `Aria2Client.service` in viewmodels/services.
- When a raw request is necessary, use `JsonRpcParams` helpers for params.
- Avoid inline `listOf(token, ...)` in RPC request construction.

## Test Priorities
- Duplicate torrent/infohash recovery.
- Pause/unpause race conditions.
- Status transition edge cases around terminal states.
- Update policy behavior (startup/recovery/manual).
