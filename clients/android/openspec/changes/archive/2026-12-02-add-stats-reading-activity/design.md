# Design

## Context

Paths are relative to `omnibus/app/src/main/java/com/omnibus/omnibus/` unless noted.

- `feature/shell/ui/SignedInShellScreen.kt` shows `UnderConstructionScreen(UnderConstructionPage.Stats)` inside `ShellPaddedEntry` for `StatsRoot`. Nothing in the app reads stats today.
- The reference is iOS `HeatmapView` in `omnibus-ios/omnibus/Features/Stats/StatsStanding.swift`, read at upstream commit `41f688e`.
- `GET /api/stats` returns `as_of_day` (today for the reader) and `heatmap`, a list of `{day, seconds}` holding active days only. `seconds` is reading plus listening. `heatmap` is cut to the requested `range`, which defaults to `month` (`db/src/stats/compute.rs`).
- `docs/engineering/local-storage.md` puts per-library data in the Room database. `OmnibusDatabase` is at version 1, with no destructive fallback. Its KDoc calls version 1 "final for the whole epic", meaning the finished libraries epic.
- Min SDK is 24, there is no core library desugaring, and the app doesn't use `java.time`.

## Goals / Non-Goals

**Goals:**

- Match the iOS chart's range, layout, shading and labels, as `specs/reading-activity/spec.md` states them.
- Keep the date and shading math in pure Kotlin so it can be unit tested.

**Non-Goals:**

- A general stats layer. The model and table hold only what this chart draws. Later stats sections add what they need.
- A reusable chart component.

## Decisions

### 26 weeks, following iOS rather than the web

The web chart (`frontend-js/src/pages/Stats/heatmap.ts`) differs: 52 Monday-first weeks, four fixed shades for active days, and a peak taken from the days it draws. Android follows iOS on all of these. A 52-week grid was rejected: at the sizes below it would be about 725dp wide, so a phone reader would have much further to scroll.

### One request, with `range=all_time`

Call `api/stats?range=all_time&utc_offset_minutes=<offset>`. Any other range cuts `heatmap` to the current week, month or year. iOS reads this chart from its all-time summary for the same reason. The offset is the device's current one, computed as in `data/audiobook/position/ListeningSessionTracker.kt`. Without it the server uses the offset of the last reading session, which can put "today" on the wrong day.

The DTO declares only `as_of_day` and `heatmap` and ignores unknown keys, like `LibraryJson`. A missing or unreadable `as_of_day` falls back to the device's date, as on iOS. No smaller endpoint exists, and adding one is a server change.

### Data layer shaped like Series Details

Add `data/stats/` with `StatsRepository`, `DefaultStatsRepository`, `remote/` and `di/`. Follow `data/series/DefaultSeriesRepository.kt`: every failure becomes a typed result (`Unreachable`, `SessionExpired`, `Http`, `UnexpectedResponse`, and a no-server result), and only cancellation propagates. `OmnibusHttpClient.execute` already clears the token on a 401.

The repository reduces the response to a `ReadingActivity`: the as-of day, the busiest day's seconds taken over **the whole** response, and the active days inside the 182-day window. The shading rule needs the all-time peak, but not the old days themselves. This also keeps the saved row small.

### Calendar math

A pure function turns a `ReadingActivity` into 26 weeks of 7 cells, each with its day and an intensity, plus the month label per column and the active-day count. It uses `GregorianCalendar` and `SimpleDateFormat` pinned to UTC and `Locale.US`, so a device time zone or non-Gregorian calendar can't move a column. Month names stay English, as on iOS. Rejected: turning on desugaring for `java.time`, which changes the build for one function.

As on iOS, columns are 7 consecutive days counted from `asOfDay - 181`, not calendar weeks. Each row is therefore one weekday, and which one depends on today.

### Screen and state

- Add `feature/stats/` with `StatsViewModel` and a `ui/StatsScreen.kt`, following `docs/engineering/feature-layers.md`.
- The view model tags each load and cancels the one before, like `feature/series/SeriesDetailsViewModel.kt`. The UI state holds the activity, a load failure and the refreshing flag. A failure only becomes a screen state while there is no activity.
- The screen asks for a load each time it resumes, using a lifecycle effect (`LocalLifecycleOwner` is already used in `feature/requests/PollWhileStarted.kt`). This covers the first open, a tab switch and a return to the app, so the view model doesn't also load from `init`. iOS reads this chart only on first open and pull to refresh, but it reloads the rest of its page on every return, and here the chart is the whole page.
- The masthead stays put and the area under it scrolls, so the title is on screen in every state. Pull to refresh covers every state too. A pull keeps what is on screen, an error included, until the result arrives.
- Reuse `ui/components/Masthead.kt`, and `LoadingStateView` and `ErrorStateView` from `ui/components/StateViews.kt`. Use `PullToRefreshBox` as in `feature/library/ui/LibraryScreen.kt`. The session message reuses `R.string.library_error_session_expired`. Other copy goes in a new `res/values/strings_stats.xml`.
- The Stats entry keeps `ShellPaddedEntry`.

### Drawing the chart

Draw the squares and month labels on a single `Canvas` inside `Modifier.horizontalScroll`. That is one layout node and one semantics node instead of 182 composables. The scroll is reversed, so position zero is the newest week: the chart opens there, and being saveable the position survives rotation. Rejected: a forward scroll starting at its maximum. While the whole grid fits, that position is saved as zero, so narrowing the window would then show the oldest week.

Sizes follow iOS: 11dp squares, 3dp gaps, 2.5dp corners, a 361dp grid. That is wider than a typical phone's content width, so scrolling is the normal case there. Shrinking the squares to fit was rejected: they would get hard to see, and it would break parity.

Colors come from `OmnibusTheme.palette`: `bg2` at 75% for an empty day, otherwise `accent` at `0.25 + 0.75 × seconds / busiest`. The legend has 9dp squares for 0, 0.25, 0.5, 0.75 and 1.

The grid is laid out left to right in every locale, so time always runs the same way. The canvas carries the screen reader summary, and the legend's semantics are cleared.

### Saved activity goes in Room

Add a `reading_activity` table, one row per library and username:

| Column | Meaning |
|---|---|
| `library_id` | Part of the primary key. Foreign key to `libraries.id`, cascades on delete |
| `username` | Part of the primary key. The username the activity was loaded for |
| `as_of_day` | The chart's last day |
| `busiest_day_seconds` | The all-time peak |
| `days` | The window's active days, as JSON |

- The activity is a reader's own, so the key names the reader as well as the library. A username only names someone within its library. The app signs a library in to one account today, but this way a second account's load can't replace the first's. It doesn't make the app ready for several accounts per library: the per-book tables, pending changes included, record no user.
- Rejected: the server's user id in place of the username. It is the better identifier, but the app doesn't save it, and an existing install that is offline would have none. Choosing the app's user identity belongs with a design for several accounts.
- The days are always read and written together, so a row per day would add nothing.
- Alternatives: a DataStore or JSON file per library. `local-storage.md` puts per-library data in the database, which also gives deletion with the library for free.
- A library keeps its data when its session ends. Signing back in is locked to the library's username (#414), but the data layer doesn't enforce that, and sign-in and the session check record whatever username the server returns. So the repository reads the library's id and username **before** the request and stores both with the answer. A read returns the row for the library's current username. With no username recorded yet, nothing is saved or read.
- A `ReadingActivityStore` in `data/stats/local/` wraps the DAO, so the repository can be unit tested over a fake. Its reads use `readFromActiveLibrary` (`data/libraries/ActiveLibrary.kt`). Its write goes to the library read before the request rather than through `writeToActiveLibrary`, which would pick whichever is active by then. A write for a library removed during the request fails its foreign key and is dropped. A row whose JSON can't be decoded reads as absent.
- The repository exposes `savedActivity()` and `refresh()`, where `refresh()` saves what it loads. The view model shows the saved value first and then refreshes.
- The saved chart has no "offline" or age marker, as on iOS.

### Removing the Stats placeholder

Delete `UnderConstructionPage.Stats`, its scene in `LibrarianScene.kt` and any drawing code only it uses, its two strings, its instrumented and screenshot tests, and its reference images. The You placeholder stays.

## Risks / Trade-offs

- [Rows are keyed by username, so a renamed account leaves its old row until the library is removed, and an account recreated under the same name matches the old one's row] → Accepted until the app saves a user id. A successful load replaces what is shown.
- [The all-time response carries every figure the server computes, for one list] → Accepted. iOS makes the same request, and the server caches stats briefly.
- [A saved chart can end days ago, and nothing says so] → Accepted for parity. Its right edge is the day it was loaded, so no day is drawn as empty without the data to say so.
- [One unusually long day makes every other square faint] → Same as iOS. The 25% floor keeps any active day visible.
- [The faintest accent may be hard to tell from an empty square in the light theme] → Check both themes in screenshot tests. If they can't be told apart, raise it before changing the colors.
- [The username check relies on sign-in recording the username, and `DefaultAuthRepository.recordUsername` only logs a failed write] → Accepted. It takes a failed database write during a change of account.

## Migration Plan

- Schema version 1 → 2 only adds a table. Register the migration in `data/database/di/DatabaseModule.kt`, export `app/schemas/…/2.json`, and add a migration test, as `local-storage.md` requires. Update the `OmnibusDatabase` KDoc.
- Update `docs/engineering/local-storage.md` in the same PR: the "Where data lives" table, the data-relationship diagram, the glossary's per-library data, the table list and schema version, with a bump to 1.2.0 and a changelog entry.
- A release with schema 2 can't be rolled back to an older build, because an older build can't open the newer database. Fix problems with a later release.
