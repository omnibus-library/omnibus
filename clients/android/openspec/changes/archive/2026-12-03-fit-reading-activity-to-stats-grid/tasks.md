# Tasks

Built in PR 1 of the Stats stack, with `define-stats-page-layout` and `add-stats-range-totals`. That change's tasks.md has the PR's shared steps.

## 1. PR 1: The reading activity card follows the grid

- [x] 1.1 Make the card fill its grid cell and row, size the squares from the height, and keep the chart at the leading edge when it is narrower than the card. Verify with JVM tests of the size calculation for: the 11dp minimum, a taller row, the 3/11 gap, and the fixed label and legend heights.
- [x] 1.2 Draw the edge fades. Verify with instrumented tests for: only the leading fade on first show in a narrow card, both fades mid-scroll, and no fade when the chart fits.
- [x] 1.3 Add screenshot tests in light and dark for: a phone card, a card beside a taller card in a two-column row, and a card wider than the chart. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.

## Workflow follow-up

- Archive this change in PR 1, with `define-stats-page-layout` and `add-stats-range-totals`.
