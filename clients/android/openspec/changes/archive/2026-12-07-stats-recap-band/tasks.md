# Tasks

## 1. PR 1: The time range recap is a full-width band

- [x] 1.1 In `RangeRecap.kt`, drop the rounded clip and border, and draw 1dp `line` hairlines at the band's top and bottom. Update its KDoc. Verify with `./gradlew assembleDebug`.
- [x] 1.2 Add an instrumented test to `StatsScreenTest` for "Recap band edges": the recap's bounds reach both sides of the window, and its first tile starts at the general stats grid's start and its cards end at the grid's end. Verify with `./gradlew connectedAndroidTest`.
- [x] 1.3 Re-record the screenshot references the band changes. `RangeTotalsScreenshotTest` already renders the whole recap in light and dark on a phone (360dp) and unfolded (800dp), so it covers the band; `StatsScreenshotTest` covers it on the page. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.4 Run `./gradlew test` and `./gradlew lint`, and check both pass.

## Workflow follow-up

- Archive this change in PR 1.
