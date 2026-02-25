# Quality Gates

> Last Updated: 2026-02-25


Release gate is PASS only when all items below are green.

## Automated

- `gradle :app:compilePlayDebugKotlin`
- `gradle :app:testPlayDebugUnitTest`
- `gradle :app:qualityGate`
- `gradle :app:assembleGithubRelease`
- `gradle :app:lintGithubRelease`
- `gradle :app:testPlayDebugUnitTest --tests "com.rabbit.downloader.util.YtdlpUpdatePolicyTest" --tests "com.rabbit.downloader.util.DownloadStatusTransitionTest" --tests "com.rabbit.downloader.network.model.JsonRpcParamsTest" --tests "com.rabbit.downloader.network.AriaRpcServiceTest" --tests "com.rabbit.downloader.network.AriaTaskSnapshotServiceTest"`

## Manual

- Execute `QA_SMOKE.md` and mark PASS.
- Execute `QA_CHECKLIST.md` for release candidates.
- Verify Debug Task Inspector has no unexplained engine-only tasks.
- Verify empty-state UI in both tabs:
- top spacing is balanced
- compact primary button sizing is applied
- no `Refresh` link in Finished empty state
- Verify Security & Privacy basics:
- app lock gate works on reopen
- remote secret is masked in notifications and settings field
- Verify permission UX:
- Android 13+ startup asks notifications only
- media permission fallback guidance opens App Settings when blocked
- Verify torrent details `Files` tab shows actual file content/list.
- Verify widget picker preview is visible.

## Stop Conditions

- Any test failure.
- Any smoke checklist FAIL.
- Reproducible state mismatch (DB vs engine) without known workaround.
