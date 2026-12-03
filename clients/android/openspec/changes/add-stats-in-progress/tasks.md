# Tasks

One PR, the sixth in the Stats stack, on top of PR 5 (`add-stats-standouts`). Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 6: General stats show the books in progress

- [ ] 1.1 Add a `limit` to `getRecentProgressFlow`, keeping its current default, and read `books_per_month` from the overall summary. Verify with JVM tests for the limit in the request and the default unchanged.
- [ ] 1.2 Add `InProgress.kt`. Verify with JVM tests for: each readout and its fallbacks, low confidence skipped, the first author, the pace at the 15% floor, a leap year, no books, and "1 book".
- [ ] 1.3 Load the open books in `StatsViewModel` beside the stats, holding their result apart. Verify with JVM tests for: a failure with nothing shown hiding the card only, a failed reload keeping the rows, and more than three books.
- [ ] 1.4 Build the card with placeholders, after reading activity, with taps opening book details. Verify with instrumented tests for: the empty text, the "Showing the 3" note, the pace shown and hidden, each row read as one item, and a tap navigating.
- [ ] 1.5 Add screenshot tests in light and dark for: three books with the note and pace, one book, none, and loading. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [ ] 1.6 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass.

## Workflow follow-up

- Archive the change in PR 6 once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
