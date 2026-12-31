# Design

## Context

- **The note's side is already precise.** `note_positions_bp` (`db/src/shared_notes/position.rs`) stores a shared note's place as basis points of the book (0 to 10000), rounded up. It measures on the spine-stats scale, `chars_before + offset` over the summed `visible_chars`.
- **The reader's side is a whole percent.** `viewer_reach_bp` (`db/src/shared_notes/gating.rs`) calls `content_fts::reader_position_percent`, which returns the largest stored `reading_progress.progress_percent` (an INTEGER) across formats, with audio worked out from seconds, each floored. `viewer_reach_bp` then multiplies it by 100.
- **The server computes the precise place and then drops it.** Every EPUB position save from web, iOS and Android runs `scale_epub_percent` (`db/src/progress/state.rs`). It walks one spine document to place the saved CFI on the same scale, then floors the result with `epub_structure::percent_at`. `epub_structure::fraction_at` returns the unfloored fraction from the same inputs. A save with no percent gets one later from `spawn_epub_percent_derivation`.
- **What devices report:**
  - Kobo bookmarks store the device's integer percent unchanged (`server/src/backend/kobo/state.rs::persist_bookmark`).
  - The KOReader plugin sends a floored integer percent.
  - kosync stores KOReader's float `percentage` in `koreader_percentage` and floors it into `progress_percent`.
- **The saved place is not a high-water mark.** `execute_upsert_query` (`db/src/progress/upsert.rs`) keeps the write with the newest `client_updated_at`, so the place moves backwards when a reader goes back. This change keeps that.

## Goals / Non-Goals

**Goals:**
- Compare the reader's place to a basis point for shared notes, rounded down, with no extra file reads when saving a position or reading notes.

**Non-Goals:**
- Search's spoiler filter, `?stop_at_progress`, club member progress and stats keep whole percents. Rule 11's "sub-percent precision buys nothing" still holds for search, which places hits at chapter starts.
- Any client change, or any change to what a position save sends.
- Placing a Kobo or KOReader-plugin position more precisely than its device reports, for example by walking the CFI derived from a Kobo span.

## Decisions

### Store a precise place beside the percent

The migration adds `reading_progress.progress_bp INTEGER NULL` with `CHECK (progress_bp BETWEEN 0 AND 10000)`. It holds the saved place in basis points, floored. It stays NULL on audio rows, as `progress_percent` does.

Where the value comes from:
- **EPUB saves the server can place:** `scale_epub_percent` and `spawn_epub_percent_derivation` compute the fraction once and store both `floor(f × 100)`, as today, and `floor(f × 10000)`.
- **kosync:** `floor(percentage × 10000)`.
- **Everything else:** NULL. That covers Kobo, the KOReader plugin, a client percent the server couldn't place, and page anchors.

*Alternatives:*
- Make `progress_percent` a REAL. Rejected because every other consumer relies on an integer percent, and SQLite can't change a column's type without rebuilding the table.
- Compute basis points at read time from the stored CFI. Rejected because it opens the EPUB on every shared-notes read, and rule 11 keeps the boundary to stored columns.

### Reading it

`viewer_reach_bp` reads `progress_bp` and falls back to `progress_percent × 100` when it is NULL. The fallback gives today's figure, so old rows need no backfill and nothing regresses. Audio reach becomes `floor(seconds / runtime × 10000)`, and the largest format still wins. A book marked read is still `BOOK_END_BP`, and an unknown position is still `None`, which unlocks nothing. Only `viewer_reach_bp` changes. `reader_position_percent` keeps serving search and club progress unchanged.

### A write without a precise place clears it

The upsert writes `progress_bp` on every accepted write, NULL included. A newer write without basis points, such as a Kobo page turn after a web session, must not leave the older web figure in place, since that figure may be further on. If it did, a reader who moved back on their Kobo would keep the notes they had moved back past.

The deferred derivation sets `progress_bp` in the same clock-neutral update as the percent. Its guard checks that `client_updated_at` hasn't changed, so it never overwrites a newer write.

## Risks / Trade-offs

- **[Risk]** A newer write can arrive between `scale_epub_percent` and the upsert. Both are written by one statement, so its newest-wins rule keeps or drops them together. `ProgressUpdate` itself stays as it is, since it is a wire type and no client sends basis points.
- **[Risk]** A reader's formats can differ in precision, for example a Kobo at 45 and web at 45.31. The larger wins, as it does today, and each format unlocks only as far as its device reports. The spec's Kobo scenario covers this.
- **[Trade-off]** The book page now unlocks a note within a page of the reader passing it, while search still withholds hits by whole chapter. They answer different questions, and rule 11 will say why.
- **[Risk]** Another open branch can take the same migration number. `just lint` checks numbers against `origin/main`, so renumber before merging if it fails (rule 06).

## Migration Plan

The migration is additive and forward-only. The column fills as readers save positions, and rows nobody re-saves keep today's whole-percent behaviour. Rolling back the code leaves an unused nullable column.
