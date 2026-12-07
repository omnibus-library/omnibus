# Tasks

One PR, the seventh in the Stats stack, on top of PR 6 (`add-stats-in-progress`). Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 7: General stats show recently finished books

- [x] 1.1 Read `finished_books` from the overall summary. Verify with JVM tests for: the fields, a missing author, cover and rating, and the list absent.
- [x] 1.2 Move `StarRow` to `ui/components/`. Verify that book detail's tests still pass.
- [x] 1.3 Build the card with placeholders, after In progress, with taps opening book details. Verify with instrumented tests for: four rows from a longer list, the empty text, "–" for no rating, each row read as one item with its rating, and a tap navigating.
- [x] 1.4 Add screenshot tests in light and dark for: four books with full, half and no ratings, none finished, and loading. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.5 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass.

## Workflow follow-up

- Archive the change in PR 7 once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
