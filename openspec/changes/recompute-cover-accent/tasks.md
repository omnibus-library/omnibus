# Tasks

## 1. Recompute the color from the shown cover

- [x] 1.1 Add `refresh_accent(pool, book_id)` beside `get_cover` in `db/src/covers.rs` and verify with db tests that it writes the shown cover's color, prefers the override cover, and writes NULL when the book has no cover
- [ ] 1.2 Call it from `upsert_metadata_overrides` (when `has_cover_override` ends set), `clear_cover_override` and `delete_metadata_overrides`, and verify with db tests that uploading an override sets its color and that clearing it restores the original cover's color
- [ ] 1.3 Give a book created with no file the color of its cover (`db/src/physical/fileless.rs`), and verify with a db test that a fileless book created with a cover has a non-NULL accent
- [ ] 1.4 Refresh the kept book's color after a merge adopts the other book's cover (`db/src/merge/transaction.rs`), and verify with a db test

## 2. Scans

- [ ] 2.1 Keep an override's color in the ebook and audiobook sync updates, and verify with a sync test that a changed file under an active override keeps the override's accent
- [ ] 2.2 Add `backfill_accents` after `backfill_covers` on the worker's cover backfill task, and verify with a backfill test that a book with `has_cover = 1` and a NULL accent gets one

## 3. Integration

- [ ] 3.1 Run `just test` and `just lint` and verify both exit 0

## Workflow follow-up

- Archive the change after the PR merges.
