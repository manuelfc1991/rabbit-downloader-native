# Quality Gates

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

## Stop Conditions

- Any test failure.
- Any smoke checklist FAIL.
- Reproducible state mismatch (DB vs engine) without known workaround.
