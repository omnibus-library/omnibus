# Tasks

## 1. Store the precise place

- [ ] 1.1 Add migration `NNNN_reading_progress_bp.sql` (next free number, rule 06): nullable `progress_bp` on `reading_progress` with a 0–10000 check. Verify with a `db` test that the in-memory migrator applies it and rejects 10001.
- [ ] 1.2 Return the unfloored fraction from `percent_from_stats` and set both `progress_percent` and `progress_bp` in `scale_epub_percent`. Verify with `db/src/progress/tests/derive_percent.rs` tests: `scale_epub_percent_stores_basis_points_beside_the_floored_percent`, and a page anchor or a book without stats leaves `progress_bp` NULL.
- [ ] 1.3 Make `spawn_epub_percent_derivation` attach `progress_bp` in the same clock-neutral update as the percent. Verify with a test where a newer write lands mid-walk and keeps its own `progress_bp`.
- [ ] 1.4 Make `execute_upsert_query` write `progress_bp` on every accepted write, NULL included. Verify with `upsert_clears_progress_bp_when_a_newer_write_carries_none` (a web write at 4531 followed by a newer Kobo write at 45 leaves NULL).
- [ ] 1.5 Store `floor(percentage × 10000)` from kosync writes. Leave Kobo bookmarks and KOReader-plugin writes NULL. Verify with kosync and Kobo state tests asserting the stored `progress_bp`.

## 2. Unlock against it

- [ ] 2.1 Make `viewer_reach_bp` (`db/src/shared_notes/gating.rs`) read `progress_bp`, fall back to `progress_percent × 100`, and take audio as `floor(seconds / runtime × 10000)`, the largest format winning. Verify with `db/src/shared_notes/tests/` tests covering each spec scenario: 45.34% unlocks a note at 45.31%, 45.29% doesn't, flip-back to 30% re-locks, a Kobo-only 45% stays locked for 45.31%, no position unlocks nothing, marked read unlocks all.
- [ ] 2.2 Confirm search, club progress and the chapter cutoff are unchanged. Verify that the existing `content_fts`, `clubs::progress` and `ebooks/chapters` suites pass untouched, and that `reader_position_percent` has no new callers.
- [ ] 2.3 Add a REST test in `server/src/backend/shared_notes` tests: a web position save at a CFI just past a shared note makes `GET /api/books/{uuid}/shared-notes` return it unlocked.
- [ ] 2.4 Update `.claude/rules/11-spoiler-boundary.md`. "Shared notes round the other way" now covers the basis-point reader side and its whole-percent fallback, and "The boundary is cheap on purpose" notes that it still reads stored columns only. Verify that the rule file stays under the ~200-line cap.

## 3. Checks

- [ ] 3.1 Run `just lint` and `just test`, both green, and confirm the migration number is still free against `origin/main`.

## Workflow follow-up

- Archive after merge, before `shared-notes-in-reader` archives, since both modify `shared-notes`.
