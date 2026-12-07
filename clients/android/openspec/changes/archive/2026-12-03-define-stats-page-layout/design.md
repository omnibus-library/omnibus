# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/` unless noted.

- `feature/stats/ui/StatsScreen.kt` shows the masthead and one section, the reading activity card (`ActivityChart.kt`). `StatsViewModel` loads on each resume and holds one `ReadingActivity`, a load failure and a refreshing flag.
- `data/stats/DefaultStatsRepository.kt` calls `GET api/stats?range=all_time&utc_offset_minutes=<offset>` and reads `as_of_day` and `heatmap` (`remote/StatsSummaryResponseDto.kt`). It saves each load in the `reading_activity` table through `local/ReadingActivityStore.kt` (schema version 2).
- The server's `GET /api/stats` takes `range` (`week`, `month`, `year` or `all_time`) and `utc_offset_minutes`, and returns one summary. Streaks, the year's count, finished books and the 12-month series in it ignore the range. The other figures are cut to the range so far. The server caches each answer for 60 seconds per reader, range and offset.
- The other clients are the behavior reference: the web page (`frontend-js/src/pages/Stats/`) for the cards and copy, iOS (`omnibus-ios/omnibus/Features/Stats/`) for the 26-week chart. Read at upstream commit `9c96ae4`.

## Goals / Non-Goals

**Goals:**
- One layout rule that works from a narrow phone to an unfolded foldable or tablet.
- One loading, error and reload behavior for every card, so card specs only say what they show.
- Card changes can each be built in their own PR on top of this one.

**Non-Goals:**
- Any card's content. PR 1 builds the range totals tiles (`add-stats-range-totals`) and the reading activity card's fit to the grid (`fit-reading-activity-to-stats-grid`) with this change, so the recap isn't empty and the existing card follows the grid.
- Goals, the library's stats, other readers' stats.

## Decisions

### Three sections, no headings

The web page splits its bands with "In this window" and "Outside the window" headings. Android uses the recap container's tabs to say which cards follow the range, and the container's edge to separate the rest, so the headings would only repeat that. The header sits on the page background, as the web hero does.

### Two requests, one per scope

- **Overall:** `range=all_time`. It feeds the header, reading activity, recently finished and books by month, and the new-reader check.
- **Range:** `range=week|month|year` for the recap. Lifetime reuses the overall answer, so it needs no second request.

Both send `utc_offset_minutes`, computed as the current repository does. `DefaultStatsRepository` gains a range parameter and returns a `StatsSummary` domain model instead of `ReadingActivity`. The DTO keeps ignoring unknown keys. Each card's change adds only the fields that card reads, so this change adds `reading_seconds`, `listening_seconds` and `books_finished` (the new-reader check) and keeps `as_of_day` and `heatmap`. `ReadingActivity` is derived from the overall summary as it is now.

In progress has its own request (`add-stats-in-progress`), so its failure doesn't touch the rest of the page.

Rejected: one request per card, which the server doesn't offer. Also rejected: loading all four ranges up front, which is four times the work for a tab the reader may never tap.

### Failures stay with what they affect

- The overall load failing with nothing on screen shows the page error. This keeps today's copy and `ErrorStateView` from `ui/components/StateViews.kt`.
- The range load failing with nothing on screen shows the same view inside the recap, below the tabs.
- A failed reload changes nothing.

`StatsLoadFailure` keeps its three causes. The UI state holds the overall result and the range result separately, each with its own failure.

### Placeholders, not a spinner

A new `ui/components/Placeholder.kt` draws a rounded block in `bg2` that slowly pulses. The pulse is turned off when the system's animator scale is zero, following `ui/theme/Motion.kt`. Each card draws its loaded layout and swaps each figure for a block of about its size. The cards don't jump when data arrives, and a range switch reads as "these numbers are changing", not "the page is gone". `LoadingStateView` stops being used on this page.

### The grid

A `StatsGrid` in `feature/stats/ui/` measures its width with `BoxWithConstraints`. It sets `columns = max(1, floor((width + gap) / (minWidth + gap)))` and lays out a `FlowRow` with `maxItemsInEachRow = columns`. Each item is `(width - gap × (columns - 1)) / columns` wide, and `Modifier.fillMaxRowHeight()` makes cards in a row match. A run of tiles and a run of cards are separate grids, stacked with the same gap.

Rejected: `LazyVerticalGrid` with `GridCells.Adaptive`. It can't sit inside the page's vertical scroll, and it doesn't match row heights. The page has at most about 20 cards, so laziness buys nothing.

The gap is `Space.md` (12dp). The recap's inner padding matches the page gutter's.

### Chosen range

The chosen range lives in the view model's `SavedStateHandle`. It survives rotation, leaving the tab and process death. It is cleared when the reader closes the app from recents, so a fresh launch opens on Month, as the web page does. Rejected: DataStore, which would keep it across launches and needs a per-library key for no real gain.

The tabs are a custom row in the Atrium style (mono capitals, accent underline), like the mock, not Material `TabRow`, whose indicator and ripple don't match the palette. Each tab is a `Role.Tab` with `selected` semantics.

### Range label

The label is built in pure Kotlin from `as_of_day`, using the `GregorianCalendar` and `Locale.US` approach of `feature/stats/ActivityGrid.kt`, so the device's language can't change it. The week starts on Monday, as on the server.

### Dropping saved stats

The `reading_activity` table, its DAO, its store, `savedActivity()` and the view model's show-saved step are removed. The data is kept only in the view model, which outlives a tab switch because the shell keeps the Stats entry's view model store.

## Risks / Trade-offs

- [Readers who are offline lose the chart they saw before] → Accepted. The reader chose current stats over stale ones.
- [Two requests per reload, three with In progress] → The server caches each for 60 seconds. iOS and web make the same calls.
- [A row of 3 tiles with a fourth alone below looks uneven on some widths] → Accepted for one rule everywhere. Tiles are 160dp, so a 3-tile row only happens between about 520dp and 690dp of content width.

## Migration Plan

- Schema version 2 → 3 drops `reading_activity`. Register the migration in `data/database/di/DatabaseModule.kt`, export `app/schemas/…/3.json`, add a migration test, and update the `OmnibusDatabase` KDoc, as `docs/engineering/local-storage.md` requires.
- Update `docs/engineering/local-storage.md` in the same PR: remove `reading_activity` from the "Where data lives" table, the data-relationship diagram and the table list, and set the schema version to 3. Removing a row is a MAJOR bump, to 2.0.0, with a changelog entry.
- A release with schema 3 can't be rolled back, as with version 2.
