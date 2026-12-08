# Tasks

One PR, the second in the Stats stack, on top of PR 1 (`define-stats-page-layout`). Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 2: The Stats page shows the reader's run

- [x] 1.1 Read `current_streak_days`, `longest_streak_days` and `books_this_year` from the overall summary. Verify with JVM tests for: each field present, absent, and null.
- [x] 1.2 Add the pure helpers for the run copy, the longest-run line, the spark's week count and bars, and the run highlight. Verify with JVM tests for: 0, 1 and several days, a run that ended yesterday, the current run equal to the longest, the week count at several widths, heights relative to the busiest day shown, and idle days.
- [x] 1.3 Build the header with its placeholders, and add it to the page's header section. Verify with instrumented tests for: each copy case, the year count hidden when absent, the spark's summary for one and several weeks and active days, and the header unchanged by a range switch.
- [x] 1.4 Add screenshot tests in light and dark for: a run, no run, the current run as the longest, loading, and phone and unfolded-foldable widths. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.5 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass. On an emulator, check the run against the web page for the same account.

## Workflow follow-up

- Archive the change in PR 2 once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
