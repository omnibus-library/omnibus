# Tasks

One PR, the fourth in the Stats stack, on top of PR 3 (`add-stats-reading-clock`). Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 4: The recap shows where the time went

- [ ] 1.1 Read `genre_share`, `genre_tagged_books` and `books_active` from the range summary. Verify with JVM tests for each field present and absent.
- [ ] 1.2 Add `TimeSplit.kt`. Verify with JVM tests for: four genres or fewer with no Other, folding into Other, ties by name, largest-remainder shares adding up to 100, the untagged count never negative, and split percents.
- [ ] 1.3 Build the card with placeholders and add it after the reading clock. Verify with instrumented tests for: the empty text, the untagged note in both numbers, the split hidden with no time, and the donut's summary.
- [ ] 1.4 Add screenshot tests in light and dark for: five slices, two slices, no genres, a narrow card with the legend below, and loading. Confirm every slice color can be told apart in both themes. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [ ] 1.5 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass.

## Workflow follow-up

- Archive the change in PR 4 once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
