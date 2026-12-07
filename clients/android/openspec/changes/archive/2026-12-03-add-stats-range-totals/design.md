# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Built in PR 1 with `define-stats-page-layout`, which loads the range summary from `GET /api/stats?range=week|month|year`, and reuses the all-time answer for Lifetime.

The fields this change reads:

| Field | Type | Meaning |
|---|---|---|
| `books_finished` | int | Books finished in the range |
| `pages_read` | int or null, may be absent | Estimated pages read |
| `pages_detail.measured_books`, `.unmeasured_books`, `.audio_books` | int | How the range's books split by whether pages can be measured |
| `listening_seconds` | int | Time listened |
| `avg_stars` | float or null, may be absent | Average rating given to books finished in the range |
| `previous` | `{books_finished, avg_stars?, listening_seconds, pages_read}`, may be absent | The same elapsed stretch of the previous range. All zero, with no rating, for `all_time`. |

The server works out the comparison period as `[previous start, previous start + (now − current start))`, cut at the current start. The web tiles (`frontend-js/src/pages/Stats/HeadlineTiles.tsx`, `tiles.ts`) are the reference, read at upstream commit `9c96ae4`.

## Goals / Non-Goals

**Goals:**
- The web tile rules, in pure Kotlin that is unit tested.

**Non-Goals:**
- The web's drill-in sheet.

## Decisions

### Formatting in one pure file

`feature/stats/RangeTotals.kt` turns a summary into four tile models: value, unit, badge text, badge tone and bar fraction. All the rules in the spec live there and are tested on the JVM. Numbers use `Locale.US` grouping.

### Audio-only pages

`pages_read` null means no estimate. It shows "0 pages" only when `audio_books > 0` and both `measured_books` and `unmeasured_books` are 0, as on the web.

### Listening rounds down

The web rounds hours to one decimal. Android rounds down instead, so 9 h 58 m reads "9.9 hours" and never "10.0 hours" next to the whole-hours rule.

### Lifetime has no comparison

The all-time answer's `previous` is all zeros, which would read "new" everywhere. The tile model drops the badge and bar for Lifetime, and the tile keeps a fixed minimum height so the row doesn't jump.

### Placeholders

While the range loads, each tile shows its label and a placeholder block in place of its value, with an empty badge and bar.

## Risks / Trade-offs

- [Rounding down listening differs from the web by up to 0.1 hours] → Accepted, to avoid "10.0 hours".
- [`previous` missing on older servers] → Treated as Lifetime: no badges or bars.
