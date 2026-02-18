# Quality Gates

Release gate is PASS only when all items below are green.

## Automated

- `gradle :app:compilePlayDebugKotlin`
- `gradle :app:testPlayDebugUnitTest`
- `gradle :app:qualityGate`

## Manual

- Execute `QA_SMOKE.md` and mark PASS.
- Execute `QA_CHECKLIST.md` for release candidates.
- Verify Debug Task Inspector has no unexplained engine-only tasks.

## Stop Conditions

- Any test failure.
- Any smoke checklist FAIL.
- Reproducible state mismatch (DB vs engine) without known workaround.

