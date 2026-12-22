# Design

## Context

- **The note's side is already precise.** `note_positions_bp` (`db/src/shared_notes/position.rs`) stores a shared note's place as basis points of the book (0–10000), rounded up, on the spine-stats ruler: `chars_before + offset` over the summed `visible_chars`.
- **The reader's side is a whole percent.** `viewer_reach_bp` (`db/src/shared_notes/gating.rs`) reads `content_fts::reader_position_percent`: the largest of the stored `reading_progress.progress_percent` (an INTEGER) per format, with audio worked out from seconds, each floored. It then multiplies by 100.
- **The precision is computed and then dropped.** Every EPUB position save from web, iOS and Android runs `scale_epub_percent` (`db/src/progress/state.rs`), which walks one spine document to place the saved CFI on that same ruler, then floors it with `epub_structure::percent_at`. `epub_structure::fraction_at` returns the unfloored fraction from the same inputs. A save with no percent gets one later from `spawn_epub_percent_derivation`.
- **What devices report:**
  - Kobo bookmarks store the device's integer percent unchanged (`server/src/backend/kobo/state.rs::persist_bookmark`).
  - The KOReader plugin sends a floored integer percent.
  - kosync stores KOReader's float `percentage` in `koreader_percentage` and floors it into `progress_percent`.
- **The saved place is not a high-water mark.** `execute_upsert_query` (`db/src/progress/upsert.rs`) keeps the write with the newest `client_updated_at`, so the place moves backwards when a reader does. This change keeps that.

## Goals / Non-Goals

**Goals:**
- Compare the reader's place to a basis point for shared notes, rounded toward hiding, with no extra file reads on either the save path or the read path.

**Non-Goals:**
- Search's spoiler filter, `?stop_at_progress`, club member progress and stats keep whole percents. Rule 11's "sub-percent precision buys nothing" still holds for hits placed at chapter starts.
- Any client change, or any change to what a position save sends.
- Placing a Kobo or KOReader-plugin position more precisely than its device reports, for example by walking the CFI derived from a Kobo span.

## Decisions

### A precise place stored beside the percent

The migration adds `reading_progress.progress_bp INTEGER NULL` with `CHECK (progress_bp BETWEEN 0 AND 10000)`. It is the saved place in basis points, floored, and stays NULL on audio rows, just as `progress_percent` does.

Where it comes from:
- **EPUB saves the server can place:** `scale_epub_percent` and `spawn_epub_percent_derivation` compute the fraction once and store both `floor(f × 100)` (unchanged) and `floor(f × 10000)`.
- **kosync:** `floor(percentage × 10000)`.
- **Everything else:** NULL. That covers Kobo, the KOReader plugin, a client percent the server couldn't place, and page anchors.

*Alternatives:*
- Make `progress_percent` a REAL. Rejected: every other consumer relies on an integer percent, and SQLite can't change a column's type without rebuilding the table.
- Compute basis points at read time from the stored CFI. Rejected: that opens the EPUB on every shared-notes read, which rule 11's cheap-boundary principle forbids.

### Reading it

`viewer_reach_bp` reads `progress_bp` and falls back to `progress_percent × 100` when it is NULL. That fallback is today's figure, so no backfill is needed and nothing regresses. Audio reach becomes `floor(seconds / runtime × 10000)`, and the largest across formats still wins. A book marked read is still `BOOK_END_BP`, and an unknown position is still `None`, which unlocks nothing. Only `viewer_reach_bp` changes. `reader_position_percent` keeps its other callers (search, club progress) as they are.

### A write that carries no precise place clears it

The upsert writes `progress_bp` on every accepted write, NULL included. A newer write without basis points, such as a Kobo page turn after a web session, must not leave the older and possibly further web figure in place. If it did, a reader who moved back on their Kobo would keep the notes they had moved back past.

The deferred derivation attaches `progress_bp` in the same clock-neutral update as the percent. Its guard (`client_updated_at` unchanged) already keeps it from overwriting a newer write.

## Risks / Trade-offs

- **[Risk]** A newer write can land between `scale_epub_percent` and the upsert. → Both fields travel together in one `ProgressUpdate`, and the upsert's newest-wins rule covers them as one.
- **[Risk]** Mixed precision across a reader's formats, for example a Kobo at 45 and web at 45.31. → The larger wins, as it does today, and each format is only as generous as it reports. The spec's Kobo scenario states this.
- **[Trade-off]** The book page now unlocks a note within a page of the reader passing it, while search still withholds hits at whole-chapter granularity. These are different questions, and rule 11 will say why they differ.
- **[Risk]** Migration-number collision with another open branch. → `just lint` checks numbers against `origin/main`. Renumber before merging if needed (rule 06).

## Migration Plan

The migration is additive and forward-only. The column fills as readers save positions, and rows that are never re-saved keep today's whole-percent behaviour. Rolling back the code leaves an unused nullable column.
