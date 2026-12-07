# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`. Builds on `define-stats-page-layout`. The range summary carries:

| Field | Type | Meaning |
|---|---|---|
| `hour_of_day` | `[{hour 0–23, seconds}]`, all 24, may be absent | Time by hour, on the clock where each session was recorded |
| `day_of_week` | `[{weekday 0=Mon, label, seconds}]`, all 7, may be absent | Time by weekday, same clock |
| `unzoned_seconds` | int, may be absent | Time with no recorded offset, left out of both lists |

The web card (`frontend-js/src/pages/Stats/ReadingClock.tsx`, `clock.ts`) is the reference, read at upstream commit `9c96ae4`. iOS has a different clock with other bands and copy. Android follows the web.

## Goals / Non-Goals

**Goals:**
- The web clock's rules and copy, with the spaced duration format the page uses.

**Non-Goals:**
- iOS's 6-hour bands.

## Decisions

### Pure helpers, one canvas

`feature/stats/ReadingClock.kt` finds the peak hour, the leading part of the day with its rounded-down share, each tick's length and tone, and each weekday's fraction. The dial is one `Canvas`: 24 rounded ticks on a ring, 5dp minimum and 40dp maximum reach, with the peak label composed in its centre.

### Weekday labels are fixed

The rows use "Mon" to "Sun" from the app, not the server's `label`, so they stay English and Monday-first like the rest of the page.

### Layout threshold

At 520dp the card has room for a 160dp dial beside the sentence and bars. Under it, the dial stacks above them, as the web does on narrow windows.

### Footnote floor

The web shows the note for any unzoned time, which prints "0m" for under a minute. Android requires 60 seconds, so the note never reads "0 m".

## Risks / Trade-offs

- [`hour_of_day` absent on older servers] → Treated as no local time, so the card shows its empty text.
