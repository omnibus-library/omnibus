# Tasks

One PR, the eighth and last in the Stats stack, on top of PR 7 (`add-stats-recently-finished`). Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 8: General stats show books finished by month

- [ ] 1.1 Add `BooksByMonth.kt`. Verify with JVM tests for: 12 columns from a full series, missing months filled, initials across a year boundary, the current month, the peak with ties going to the latest, no peak when the current month is busiest or every month is 0, the average, and both summaries.
- [ ] 1.2 Build the card with placeholders, after Recently finished. Verify with instrumented tests for: the average text, the summary, and no stops on individual months.
- [ ] 1.3 Add screenshot tests in light and dark for: a filled year, a single busy month, every month 0, and loading. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [ ] 1.4 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass.

## Workflow follow-up

- Archive the change in PR 8 once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
