# Tasks

Built in PR 1 of the Stats stack, with `define-stats-page-layout` and `fit-reading-activity-to-stats-grid`, so the recap isn't empty. That change's tasks.md has the PR's shared steps.

## 1. PR 1: The recap shows the range totals

- [ ] 1.1 Read `books_finished`, `pages_read`, `pages_detail`, `listening_seconds`, `avg_stars` and `previous` from the range summary. Verify with JVM tests for: each field present, absent and null.
- [ ] 1.2 Add `RangeTotals.kt`. Verify with JVM tests for: each value format (singular units, thousands, "—", audio-only "0 pages", the listening thresholds and rounding down, the rating rounding), each badge rule (count, percent with "new" and "flat", rating with no badge), each badge tone, each bar fill, and Lifetime.
- [ ] 1.3 Build the tiles with placeholders, in a tile grid at the top of the recap. Verify with instrumented tests for: the tile order, one screen reader item per tile with its text, and no click action.
- [ ] 1.4 Add screenshot tests in light and dark for: Month with every badge tone, Lifetime, and loading, at phone and unfolded-foldable widths. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.

## Workflow follow-up

- Archive this change in PR 1, with `define-stats-page-layout` and `fit-reading-activity-to-stats-grid`.
