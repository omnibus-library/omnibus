# Tasks

## 1. Store the precise place

- [x] 1.1 Add migration `NNNN_reading_progress_bp.sql` (next free number, rule 06): nullable `progress_bp` on `reading_progress` with a 0 to 10000 check. Verify with a `db` test that the in-memory migrator applies it and rejects 10001.
- [x] 1.2 Measure the unfloored fraction in `fraction_from_stats`, and have `scale_epub_percent` set `progress_percent` and return the basis points for `upsert_progress_at`. Verify with `scale_epub_percent_stores_basis_points_beside_the_floored_percent` in `db/src/progress/tests/derive_percent.rs`, plus a test that a page anchor or a book without stats leaves `progress_bp` NULL.
- [x] 1.3 Make `spawn_epub_percent_derivation` set `progress_bp` in the same clock-neutral update as the percent. Verify with a test where a newer write arrives mid-walk and keeps its own `progress_bp`.
- [x] 1.4 Make `execute_upsert_query` write `progress_bp` on every accepted write, NULL included. Verify with `upsert_clears_progress_bp_when_a_newer_write_carries_none`, where a web write at 4531 followed by a newer Kobo write at 45 leaves NULL.
- [x] 1.5 Store `floor(percentage × 10000)` from kosync writes. Leave Kobo bookmarks and KOReader-plugin writes NULL. Verify with kosync and Kobo state tests that assert the stored `progress_bp`.

## 2. Unlock against it

- [x] 2.1 Make `viewer_reach_bp` (`db/src/shared_notes/gating.rs`) read `progress_bp`, fall back to `progress_percent × 100`, and take audio as `floor(seconds / runtime × 10000)`, with the largest format winning. Verify with `db/src/shared_notes/tests/` tests for each spec scenario: 45.34% unlocks a note at 45.31%, 45.29% doesn't, flipping back to 30% locks it again, a Kobo-only 45% leaves a 45.31% note locked, no position unlocks nothing, and marked read unlocks every note.
- [x] 2.2 Confirm search, club progress and the chapter cutoff are unchanged. Verify that the existing `content_fts`, `clubs::progress` and `ebooks/chapters` suites pass untouched, and that `reader_position_percent` has no new callers.
- [x] 2.3 Add a REST test in `server/src/backend/shared_notes` tests: a web position save at a CFI just past a shared note makes `GET /api/books/{uuid}/shared-notes` return it unlocked.
- [x] 2.4 Update `.claude/rules/11-spoiler-boundary.md`. Its "Shared notes round the other way" section gains the reader's basis-point place and its whole-percent fallback, and "The boundary is cheap on purpose" says the boundary still reads stored columns only. Verify that the rule file stays under the ~200-line cap.

## 3. Checks

- [x] 3.1 Run `just lint` and `just test`, both green, and confirm the migration number is still free against `origin/main`.

## Workflow follow-up

- Archive after merge, before `shared-notes-in-reader` archives, since both modify `shared-notes`.
