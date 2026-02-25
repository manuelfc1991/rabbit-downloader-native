# Detail/Add Flow Simplification Plan

> Last Updated: 2026-02-25

## Goal
Reduce complexity in large download detail and add-download flows without changing user-visible behavior.

## Scope
- `DownloadDetailsScreen` and related ViewModel/state/actions
- `AddDownloadScreen` and related ViewModel/state/actions
- Navigation arguments and shared business logic used by those flows

## Phase Plan

### 1. Baseline and Scope (1 day)
- Map current Add/Details flow graph (UI -> ViewModel -> repository/service).
- Record high-complexity files/functions (LOC, branching, state count).
- Freeze behavior with a must-not-break checklist.

### 2. Feature Slice Boundaries (1 day)
- Split both flows into clear slices:
  - Input/URL handling
  - Metadata/torrent discovery
  - File selection
  - Download options
  - Start/resume/open actions
- Define a small state contract per slice.

### 3. State Model Refactor (2 days)
- Replace broad mutable state with immutable sub-states.
- Use consistent unidirectional event handling (intent -> reducer -> state).
- Separate one-off UI effects (snackbar/nav/dialog) from persistent screen state.

### 4. Extract Use Cases (2 days)
- Move business logic from ViewModels into focused use cases:
  - `ResolveInputUseCase`
  - `LoadMetadataUseCase`
  - `BuildDownloadRequestUseCase`
  - `StartDownloadUseCase`
- Keep ViewModels orchestration-only.

### 5. Composable Decomposition (2 days)
- Break large composables into stable, testable sections:
  - Header
  - Tabs
  - Overview content
  - File panel
  - Footer/action bar
- Hoist state and callbacks, avoid duplicate logic in child composables.

### 6. Navigation Cleanup (1 day)
- Standardize route args and parsing for Add/Details.
- Use typed route helpers and central validation.

### 7. Unified Loading/Error Handling (1 day)
- Standardize loading/empty/error/retry UI patterns.
- Reuse common components for consistency and lower maintenance.

### 8. Regression Test Expansion (2 days)
- Add automated tests for:
  - URL -> metadata -> download
  - Torrent -> file selection -> size -> download
  - Open-with and built-in player branches
  - App lock interactions with these flows
- Add semantics/snapshot checks for key section visibility.

### 9. Performance + Maintainability Pass (1 day)
- Remove repeated DB/settings reads and avoid unnecessary recompositions.
- Add architecture notes for these flows.
- Add guardrails (max function/file size targets for PR review).

### 10. Release Hardening (1 day)
- Run compile/lint/tests for target flavors.
- Execute manual QA against frozen baseline.
- Ship in incremental commits by slice.

## Deliverables
- Smaller, focused ViewModels and composables
- Use-case layer for non-UI logic
- Consistent UI state/event model
- Stronger regression test coverage
- Reduced risk for future feature additions

## Suggested Success Metrics
- `DownloadDetailsScreen` and `AddDownloadScreen` reduced to manageable size
- Large ViewModel methods split into focused units
- No behavior regressions in key user paths
- Faster onboarding for contributors due to clearer architecture
