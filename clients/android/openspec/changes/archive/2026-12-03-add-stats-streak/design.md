# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Builds on `define-stats-page-layout`, which loads `GET /api/stats?range=all_time` as the overall summary.

The summary already carries what the header needs:

| Field | Type | Meaning |
|---|---|---|
| `current_streak_days` | int, may be absent | The current run. It ends today or yesterday, and the range never cuts it. |
| `longest_streak_days` | int | The longest run inside the range, so all-time gives the longest on record. |
| `heatmap` | `[{day, seconds}]` | Active days only. Already read for reading activity. |
| `as_of_day` | `YYYY-MM-DD` | The reader's today. |
| `books_this_year` | int or null, may be absent | Books finished this calendar year. |

A day counts toward a run when a session started on it, in the reader's time zone. The web hero (`frontend-js/src/pages/Stats/StatsHero.tsx`, `hero.ts`, `calendar.ts`) is the copy reference, read at upstream commit `9c96ae4`.

## Goals / Non-Goals

**Goals:**
- Match the web hero's copy and rules, with a spark that adapts to the window.

**Non-Goals:**
- Goals, and the web's "Set goals" link.

## Decisions

### Run figures come from the server

The current and longest runs are read, not computed from `heatmap`, because the server owns day arithmetic and counts a day by session start. The spark's highlight is the run's days: the `current_streak_days` days ending on the last active day on or before today, as on the web, so a run that ended yesterday still lights up.

### Spark width decides the days

The spark measures its width and takes `weeks = floor((width + 2dp) / (8dp + 2dp) / 7)`, at least 1, and `days = weeks × 7`. It draws them on one `Canvas`, with bars stretched to `(width - 2dp × (days - 1)) / days`. The days come from the same `heatmap` reading activity uses, so the spark costs no request. Heights are relative to the busiest day shown, and the stub is 2dp. The height is fixed at 44dp, as on the web.

Rejected: the web's fixed 42 days. On a phone each bar would be under 6dp, and on a tablet the bars would be very wide.

### Layout

The header measures its width. From 480dp it is a `Row`: the run column takes the remaining width and the year count sits at the trailing edge, aligned to the spark's bottom. Under 480dp it is a `Column` with the year count last, so a phone's spark gets the full width and its 5 weeks. The run figure uses `DisplayFontFamily` at 64sp, and labels use the mono capitals style the other stats labels use.

### Placeholders

While the overall summary loads, the header draws its kicker and axis labels with placeholder blocks for the run, the longest-run line and the year count, and flat stubs for the spark, using `ui/components/Placeholder.kt`.

## Risks / Trade-offs

- [A 0-second session can make a day count toward the run while its bar is a stub] → Accepted. That is the server's definition, and such sessions are rare.
- [`books_this_year` is absent on older servers] → The year count is hidden, as the spec says.
