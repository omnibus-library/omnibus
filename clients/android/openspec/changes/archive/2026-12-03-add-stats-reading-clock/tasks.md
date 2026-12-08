# Tasks

One PR, the third in the Stats stack, on top of PR 2 (`add-stats-streak`). Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 3: The recap shows the reading clock

- [x] 1.1 Read `hour_of_day`, `day_of_week` and `unzoned_seconds` from the range summary. Verify with JVM tests for each field present and absent.
- [x] 1.2 Add `ReadingClock.kt`. Verify with JVM tests for: the peak hour and its 12-hour label (midnight, noon), ties going to the later hour and part of the day, each part's copy, the share rounded down, the late part wrapping midnight, tick lengths and tones, weekday fractions, and the footnote floor.
- [x] 1.3 Build the card with placeholders and add it after the range totals. Verify with instrumented tests for: the empty text, the footnote shown and hidden, the dial's summary, and the weekday rows' text.
- [x] 1.4 Add screenshot tests in light and dark for: a filled clock beside and above, the empty card, the footnote, and loading. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.5 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass.

## Workflow follow-up

- Archive the change in PR 3 once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
