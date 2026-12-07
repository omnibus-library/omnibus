# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Builds on `define-stats-page-layout`. The range summary carries:

| Field | Type | Meaning |
|---|---|---|
| `superlatives.longest_book`, `.shortest_book`, `.longest_sit`, `.fastest_read` | `{book_uuid, title, author?, value}`, each may be absent | `value` is pages, pages, seconds and days |
| `superlatives.biggest_day` | `{day, seconds}`, may be absent | The day with the most time |
| `busiest_week_start`, `busiest_week_seconds` | `YYYY-MM-DD` or null, int | The busiest Monday-first week. It can start before the range does. |
| `top_authors`, `top_tags` | `[{name, seconds}]`, at most 8 each | Ranked by time. Only the first of each is used. |

The server applies the record rules: it drops Shortest book when it matches Longest book, requires 60 seconds for Biggest day and Longest sitting, uses lifetime sessions and a 30-minute floor for Fastest read, and breaks ties by the earliest day or sitting, then title. The web (`frontend-js/src/pages/Stats/Standouts.tsx`, `superlatives.ts`) is the reference, read at upstream commit `9c96ae4`.

## Goals / Non-Goals

**Goals:**
- The web's eight standouts and its lead treatment, as tiles in the page grid.

**Non-Goals:**
- Navigation from a standout.

## Decisions

### The app re-checks the visible rules

The server already applies them, but `feature/stats/Standouts.kt` also hides Busiest week, author and subject at 0 seconds and Biggest day under 60 seconds, as the web does, so an older server can't show "0 m".

### Tiles, two-line headlines

Standouts are tiles in the grid (160dp minimum), so a phone shows two per row. Headlines use `DisplayFontFamily` with `maxLines = 2` and `TextOverflow.Ellipsis`. A tile grows to two lines, and `fillMaxRowHeight` keeps its row even.

### Lead treatment

The lead tile's surface is a 150° gradient from the accent at 18% over `bg2` to `bg2`, with a 1dp border of the accent at 40%, as on the web. The label is `accentText`, so it reads in the light theme.

## Risks / Trade-offs

- [A title too long for two lines is cut] → Accepted. Tiles stay tile-sized.
