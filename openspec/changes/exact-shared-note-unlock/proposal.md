# Proposal

## Why

A shared note stores its place in the book to a hundredth of a percent, but the server compares a reader's place as a whole percent, rounded down. A note the reader passed a page ago can stay "ahead of you" on the book and club pages for up to one percent of the book, which is four pages of a 400-page novel. Once the EPUB reader marks other readers' notes (`shared-notes-in-reader`), a note marked on the page but counted as ahead on the book page will look like a bug.

## What Changes

- A shared note unlocks as soon as the reader's saved place passes it. The server compares that place to a hundredth of a percent instead of a whole percent, and still rounds it down.
- The saved place is still the start of the page the reader last saved in each format, and the furthest format counts. The server keeps no furthest-ever mark, so flipping back still locks the notes ahead of the reader's new place.
- A Kobo, KOReader or audiobook position is only as precise as the device or player reports it.
- Only shared notes change. Search's spoiler filter, the assistant's chapter cutoff and club members' progress keep their whole percents.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `shared-notes`: "A note unlocks once the reader passes it" compares the reader's place to a hundredth of a percent, and says what a reader who flips back sees.

## Impact

- **Database:** one additive migration that gives `reading_progress` a precise place beside `progress_percent`.
- **db/:** the progress writes (`db/src/progress/state.rs`, `upsert.rs`) store the precise place, and `viewer_reach_bp` in `db/src/shared_notes/gating.rs` reads it. Kobo (`server/src/backend/kobo/state.rs`), KOReader plugin and kosync writes store as much precision as their device reports.
- **Rules:** `.claude/rules/11-spoiler-boundary.md` gains the basis-point boundary for shared notes.
- **No change** to clients, `/api/*` wire types, `openapi/openapi.json`, search or MCP tools. The MCP shared-note tools use the same gating, so they unlock at the same place.
- Tracked by #3371, part of epic #3370.
