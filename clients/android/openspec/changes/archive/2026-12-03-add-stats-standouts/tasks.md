# Tasks

One PR, the fifth in the Stats stack, on top of PR 4 (`add-stats-time-split`). Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 5: The recap shows the range's standouts

- [x] 1.1 Read `superlatives`, `busiest_week_start`, `busiest_week_seconds`, `top_authors` and `top_tags` from the range summary. Verify with JVM tests for each present and absent.
- [x] 1.2 Add `Standouts.kt`. Verify with JVM tests for: the order, each record's headline and detail ("1 page", "in a day"), each hiding rule, the lead being the first shown, and whether the note is needed.
- [x] 1.3 Build the tiles and note with placeholders, after the time split. Verify with instrumented tests for: two-line headlines, no tiles when there are no standouts, each tile read as one item, and no click action.
- [x] 1.4 Add screenshot tests in light and dark for: all eight, a lead other than Longest book, long titles, and loading, at phone and unfolded-foldable widths. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.5 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass.

## Workflow follow-up

- Archive the change in PR 5 once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
