# Tasks

Two PRs in one `gh stack`, in this order. Gradle commands run from `omnibus/`. Write tests as `omnibus/docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator, and don't pin a screen size in them.

## 1. PR 1: The Stats tab shows the reading activity chart

- [x] 1.1 Add `data/stats/` (repository, DTO, `ReadingActivity`, `refresh()`, Hilt binding) as design.md describes. Verify with JVM tests for: `range=all_time` and the device offset in the request, unknown keys ignored, the busiest day taken from days older than the window, older days dropped, the device-date fallback for a bad `as_of_day`, and each failure result.
- [x] 1.2 Add the pure function that builds the grid, intensities, month labels and active-day count. Verify with JVM tests for: 26×7 cells ending on the as-of day, a leap day and a year boundary, a non-UTC device time zone not moving cells, reading plus listening shading as one total, the 25% floor, no label on the first column, a month that starts mid-column, and a window with no activity.
- [x] 1.3 Add `StatsViewModel`. Verify with JVM tests for: loading until the first result, each failure with no activity, retry, a reload keeping the chart while in progress, a failed reload leaving it unchanged without an error, and a superseded load being ignored.
- [x] 1.4 Build the chart: canvas, month labels, legend, horizontal scroll starting at the newest week, and the screen reader summary. Add `res/values/strings_stats.xml` with a plural for the active-day count. Verify with instrumented tests for: the summary with one and with several active days, no semantics on the legend, today's column visible on first show, and the scroll position surviving recreation.
- [x] 1.5 Build `StatsScreen`: masthead, "Activity" label, loading, errors, empty-window text, pull to refresh and vertical scroll, loading on each resume. Verify with instrumented tests for: each state's copy, "Try again" calling retry, a load on resume, pull to refresh calling refresh, and the empty-window text appearing only when the window has no activity.
- [x] 1.6 Add screenshot tests in light and dark for: a filled chart, an empty chart, and the legend. Add a wide-window preview showing the whole grid. Record the references and confirm in both themes that the faintest shaded day differs from an empty one. Verify with `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.7 Show `StatsScreen` for `StatsRoot` and remove the Stats placeholder (page, scene and drawing code only it uses, strings, instrumented and screenshot tests, reference images). Verify that a search for `under_construction_stats` and `UnderConstructionPage.Stats` finds nothing, and the You placeholder's tests still pass.
- [ ] 1.8 Run `./gradlew test lint assembleDebug`, the screenshot tests and the new instrumented tests, and confirm they pass. On an emulator signed in to a server, check that the chart matches the iOS chart for the same account (not the web chart, which differs in range and shading), and that TalkBack reads it as one item.

## 2. PR 2: The chart is shown offline

- [x] 2.1 Add the `reading_activity` table and DAO, schema version 2, the 1→2 migration and the exported `2.json`, and update the `OmnibusDatabase` KDoc. Verify with instrumented tests for the migration keeping existing rows, the expected table list, and deleting a library deleting its rows.
- [x] 2.2 Save each successful load and add `savedActivity()`, keyed by the library and username read before the request. Verify with instrumented tests of the store for: a round trip, nothing returned for another library or username, each username of a library keeping its own row, no account without a username, and an undecodable row reading as absent. Verify with JVM tests of the repository over a fake store for: nothing saved without an account, the account from before the request being used when it changes mid-request, and a failed load saving nothing.
- [x] 2.3 Show the saved activity in `StatsViewModel` before refreshing. Verify with JVM tests for: the saved chart shown while the load is pending, replaced on success, and kept with no error on each failure.
- [x] 2.4 Update `omnibus/docs/engineering/local-storage.md` to 1.2.0 as design.md's Migration Plan lists. Verify that its table list matches `2.json` for the new table.
- [x] 2.5 Run `./gradlew test lint assembleDebug`, the screenshot tests and the database and stats instrumented tests, and confirm they pass. On an emulator, load the chart, force-stop the app, turn networking off, and confirm the chart is shown on reopening.

## Workflow follow-up

- Archive the change in PR 2, the last PR, once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
