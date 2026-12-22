# Proposal

## Why

A shared note stores its place in the book to a hundredth of a percent, but a reader's place is compared as a whole percent, rounded down. A note the reader read a page ago can therefore stay "ahead of you" on the book and club pages for up to one percent of the book, four pages of a 400-page novel. Once other readers' notes appear in the reader (`shared-notes-in-reader`), a note shown on the page but counted as ahead on the book page will read as a bug.

## What Changes

- A shared note unlocks as soon as the reader's saved place passes it, with that place compared to a hundredth of a percent instead of a whole percent, still rounded toward hiding.
- The saved place stays what it is today: the start of the page the reader last saved, in each format, the furthest of their formats counting. No furthest-ever mark is kept, so flipping back still locks the notes ahead of the reader's new place.
- A Kobo, KOReader or audiobook position counts only as precisely as it reports.
- Only shared notes change. Search's spoiler filter, the assistant's chapter cutoff and club members' progress keep their whole percents.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `shared-notes`: "A note unlocks once the reader passes it" compares the reader's place to a hundredth of a percent, and says what a reader who flips back sees.

## Impact

- **Database:** one additive migration giving `reading_progress` a precise place beside `progress_percent`.
- **db/:** the progress writes (`db/src/progress/state.rs`, `upsert.rs`) store it; `viewer_reach_bp` in `db/src/shared_notes/gating.rs` reads it. Kobo (`server/src/backend/kobo/state.rs`), the KOReader plugin and kosync writes store what they report.
- **Rules:** `.claude/rules/11-spoiler-boundary.md` describes the shared-notes boundary.
- **No change** to clients, `/api/*` wire types, `openapi/openapi.json`, search or MCP tools. The MCP shared-note tools gain the precision through the same gating.
- Tracked by #3371, part of epic #3370.
