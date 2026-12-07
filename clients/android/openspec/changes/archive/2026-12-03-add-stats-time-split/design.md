# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Builds on `define-stats-page-layout`. The range summary carries:

| Field | Type | Meaning |
|---|---|---|
| `genre_share` | `[{name, books}]`, may be absent | Every genre of the range's books, with how many books have it |
| `genre_tagged_books` | int, may be absent | Books in the range with at least one genre |
| `books_active` | int, may be absent | Books read or listened to in the range |
| `reading_seconds`, `listening_seconds` | int | Already read by the page |

The web card (`frontend-js/src/pages/Stats/GenreDonut.tsx`, `donut.ts`) is the reference, read at upstream commit `9c96ae4`.

## Goals / Non-Goals

**Goals:**
- The web card's rules, including largest-remainder percentages.

**Non-Goals:**
- iOS's naive rounding, which can add up to 99% or 101%.

## Decisions

### The title stays

The donut counts books, not time, so "Where the time went" is loose for it. The split below it is time, and "N tagged" in the centre shows the donut is books. Keeping the title matches the other clients.

### Pure helpers, one drawn donut

`feature/stats/TimeSplit.kt` sorts genres by books (ties by name), folds everything past the fourth into "Other", and shares out whole percents by largest remainder. It also works out the untagged count as `max(books_active − genre_tagged_books, 0)` and the split percents. The donut is drawn with `drawBehind` on one element, with a 16dp ring.

### Colors

The four ramp colors are the accent mixed with the card surface (`bg2`) at 100%, 70%, 50% and 30%, and Other is a neutral grey, `bg2` mixed 35% toward `ink3`. The `line` color was the first choice, but on the dark `bg2` it all but disappears. These are computed from `OmnibusTheme.palette`, so they follow the light and dark themes.

### Placeholders

While the range loads, the donut is drawn as an empty ring with placeholder legend rows and split bars.

## Risks / Trade-offs

- [Light theme's lightest ramp step may be hard to tell from the surface] → Check in the screenshot tests; adjust the mix before shipping if it can't be seen.
