# Tasks

One PR, shared with `add-stats-range-totals` and `fit-reading-activity-to-stats-grid`: a recap with no cards would be half-wired, and the reading activity card has to fit the new grid. It is the first PR of the Stats stack; every other stats change builds on it. Gradle commands run from the repository root. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 1: The Stats page gets its sections, range tabs and range totals

- [ ] 1.1 Change `DefaultStatsRepository` to load a `StatsSummary` for a given range (`all_time`, `week`, `month`, `year`), with `reading_seconds`, `listening_seconds` and `books_finished` added to the DTO. Verify with JVM tests for: each range's query parameter, the offset still sent, and each failure result.
- [ ] 1.2 Remove saved activity: the `reading_activity` table, DAO, store, `savedActivity()`, and the 2→3 migration with `3.json`. Update `docs/engineering/local-storage.md` to 2.0.0. Verify with an instrumented migration test and the expected table list.
- [ ] 1.3 Add the range label builder. Verify with JVM tests for: a week starting on Monday across a month and a year boundary, each range's copy, and a non-UTC device time zone.
- [ ] 1.4 Rework `StatsViewModel`: separate overall and range results, the chosen range in `SavedStateHandle` (Month by default), placeholders while a range loads, scoped failures, reloads keeping what is shown, and the new-reader check. Verify with JVM tests for: the default range, a range switch showing placeholders, a failed range leaving the overall stats alone, a failed reload changing nothing, Lifetime reusing the overall load, a superseded load ignored, and the new-reader check with old activity only.
- [ ] 1.5 Add `Placeholder` and `StatsGrid`. Verify with instrumented tests for the column count at several widths, a short last row, and equal row heights.
- [ ] 1.6 Rebuild `StatsScreen`: three sections, the recap container and tabs, placeholders, the page and recap errors, the new-reader state, the footer, and the reading activity card as a General stats card. Verify with instrumented tests for: each state's copy, a tap changing the range and a swipe not changing it, "Try again" in each place, the range kept across recreation, and pull to refresh.
- [ ] 1.7 Add screenshot tests in light and dark for: loading, loaded, a range loading, a range error, the page error, and the new-reader state, each at phone and unfolded-foldable widths. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [ ] 1.8 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass. On an emulator signed in to a server, switch ranges, go offline and switch again, and check the page against the specs.

## Workflow follow-up

- Archive this change, `add-stats-range-totals` and `fit-reading-activity-to-stats-grid` in PR 1, once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
