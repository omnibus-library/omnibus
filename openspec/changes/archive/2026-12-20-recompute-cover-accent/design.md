# Design

## Context

`books.accent_color` is written by the ebook and audiobook sync from the color `extract_accent` pulls out of the file's embedded cover. The cover a book shows is resolved by `get_cover` (`db/src/covers.rs`): the uploaded override cover when `metadata_overrides.has_cover_override` is set, else `covers/<uuid>.<ext>`. The other cover writers (`write_override_cover` with the override upsert, `clear_cover_override`, the cover of a book created with no file in `db/src/physical/fileless.rs`, and the merge cover adoption in `db/src/merge/transaction.rs`) never touch the color.

## Goals / Non-Goals

**Goals:**
- One way to compute a book's color: `extract_accent` over the bytes `get_cover` returns.
- Every path that changes which cover a book shows recomputes it.

**Non-Goals:**
- Changing the extraction algorithm or the clients' title-hue fallback.
- Bumping `last_modified` for a color change. Clients reload book lists, and Kobo sync would re-push books for nothing.

## Decisions

- **One db helper, `refresh_accent(pool, book_id)`**, next to `get_cover`: it reads the shown cover through `get_cover`, runs `extract_accent` on the blocking pool, and writes the result through `sanitize_accent_color` (NULL when there's no cover, or no color in it). Reusing `get_cover` means the color can't disagree with the served cover. The alternative, computing the color at each writer from the bytes it has in hand, duplicates the override-precedence rule at every writer and breaks on a clear, where the writer has no bytes at all.
- **Call it from the db functions that change which cover is shown**, not from server handlers: `upsert_metadata_overrides` on every call (dropping the flag changes the shown cover too), `clear_cover_override`, `delete_metadata_overrides`, `create_fileless_book`'s cover write (both callers of `CreatedFileless::write_cover`), and the merge's post-commit cover adoption. Every server path (the upload handler, the upload review rollback, merge override moves) goes through these, so no handler has to remember to call it. The in-transaction joiners (`upsert_one_in_tx`, `delete_one_in_tx`) don't refresh themselves: the cleanup apply and scan resolve never change the cover, and the cleanup undo of a title rename, which can drop or reset the uploaded-cover flag, refreshes after its commit. The rollback restores the cover file before the override row, because the row write is what recomputes the color from the file. A failed refresh is logged, never fails the write it follows: the color is cosmetic and the cover is already saved.
- **Sync updates keep the override's color.** The ebook and audiobook `UPDATE books … accent_color = ?` becomes `accent_color = CASE WHEN <book has an active cover override> THEN accent_color ELSE ? END`, so a rescan of a changed file leaves an uploaded cover's color alone.
- **A backfill pass `backfill_accents`**, beside `refresh_accent` in `db/src/covers.rs`, runs after the cover backfill on the same worker task, and after an audiobook scan (an install with only audiobook libraries never posts the cover backfill, and a failure there is logged without failing the scan): every book that shows a cover but has `accent_color IS NULL` gets `refresh_accent`, and so does every book whose uploaded-cover flag is set, whatever its color (an upload made before this change left the scanned cover's color, and a flagged override whose file is missing falls back to the scanned cover). A book with no cover in its file shows only its uploaded one. It sweeps every library, not just the one scanned, because fileless books live under a pseudo-root no scan matches. `backfill_covers` no longer writes a color itself, only `has_cover`, so a book shown by an uploaded cover never takes its file's color. This is what heals books that are already broken, and anything a future writer misses.

## Risks / Trade-offs

- [A cover with no color (greyscale art) stays NULL, so each scan decodes it again] → It's one thumbnail-sized decode per such book per scan. That's cheap next to a scan, and caching a "no color" marker would need a schema change.
- [`backfill_accents` recomputes every uploaded cover's color on each scan] → One thumbnail-sized decode per book with an uploaded cover, which is cheap next to a scan and is what lets a stale color heal without a marker column.
- [`upsert_metadata_overrides` also runs for text-only edits] → It refreshes on every call, so a rollback that drops the cover flag is covered too. A text edit re-decodes one thumbnail-sized cover, which is fine.
- [The merge adoption runs after commit] → The refresh is best-effort there, and the backfill catches a miss on the next scan.

## Migration Plan

No schema change. On deploy, the first scan's `backfill_accents` fills any NULL colors and recomputes the uploaded covers'. Rolling back leaves the computed colors in place, which is harmless.
