# Tasks

Before groups 4 and 5 start, the Figma comps for the status menu, the Reread prompt and the Status filter must be signed off on #3211.

The groups map to the PR stack in design.md: group 1 is `-1`, group 2 is `-2`, group 3 is `-3`, group 4 is `-4` and group 5 is `-5`.

## 1. Reads, the rules engine and the REST contract (db, shared, server, mcp)

- [ ] 1.1 Add migration `NNNN_reading_attempts.sql` per rule 06:
  - rebuild `book_read_status` with the six-status `CHECK`;
  - create `reading_attempts` with its indexes;
  - backfill finished and reading rows as design.md describes.

  Run `UPDATE_MIGRATION_LOCK=1 cargo test -p omnibus-db migration_lock`. Tests in `db/src/read_status/tests/migration.rs` seed pre-migration rows, then migrate:
  - `migration_backfills_finished_row_as_finished_read_with_earliest_session_start`;
  - `migration_backfills_reading_row_as_open_read_with_current_percent`;
  - `migration_leaves_start_unknown_when_no_session_or_slot`;
  - `migration_leaves_journal_completions_alone`.
- [ ] 1.2 Add `ReadingStatus`, its `From` into the legacy `ReadStatus`, `ReadingAttempt`, and the new fields on `ReadStatusRecord`, `SetReadStatus` (both optional, `validate` requires one), `BookReading`, `AuthorReading` and `SeriesReading`. Serde tests in `shared/src/read_status/tests.rs`:
  - legacy mapping of every variant;
  - a body with only `status` decodes;
  - a body with both prefers `reading_status`;
  - an empty body fails `validate`.
- [ ] 1.3 Split `db/src/read_status/` into `attempts.rs`, `derive.rs` and `rules.rs`, and move its tests to `tests/{mod,derive,manual,activity,finish}.rs`. `derive` is table-tested over every derivation case in the `reading-status` spec (`derive_returns_rereading_when_open_read_follows_a_finish`, and one per case).
- [ ] 1.4 Implement `choose_tx`, with `set_read_status_tx` and `set_read_status_at_tx` as wrappers that keep the newest-wins guard. One test per scenario of these `reading-status` requirements: choosing Reading or Rereading, Finished or DNF, and Unread or Want to read. For example:
  - `choose_reading_on_finished_book_opens_reread`;
  - `choose_rereading_without_finish_opens_reading`;
  - `choose_finished_on_reread_with_no_reading_restores_earlier_finish`;
  - `choose_unread_on_read_with_no_reading_leaves_no_read`;
  - `choose_finished_twice_reuses_latest_finished_read`;
  - `choose_unread_closes_open_read_as_dnf`;
  - `choose_want_to_read_keeps_finished_reads`.
- [ ] 1.5 Implement `record_activity_tx` and `finish_tx`. Replace `mark_started` in `progress/upsert.rs`, fold in `start_unread_at_tx`, and call it from `record_session_tx` with `meaningful_session`. Raise `furthest_percent` on accepted writes. Tests:
  - `moving_position_opens_read_on_want_to_read_book`;
  - `unchanged_position_leaves_dnf`;
  - `small_forward_move_on_finished_book_opens_nothing`;
  - `highlight_jump_on_finished_book_opens_nothing`;
  - `highlight_jump_on_dnf_book_opens_nothing`;
  - `jump_away_and_back_in_one_session_opens_nothing`;
  - `meaningful_session_on_finished_book_opens_reread`;
  - `meaningful_session_on_dnf_book_opens_read`;
  - `forward_move_sets_last_activity_and_backward_move_does_not`;
  - `backlog_session_before_finish_opens_nothing`;
  - `finish_closes_open_reread`;
  - `finish_on_dnf_book_records_finished_read`;
  - `furthest_percent_tracks_high_water_mark`;
  - a statement-count test that a position write on a book with an open read adds a bounded number of queries.
- [ ] 1.6 Merge: add `reading_attempts` to `RETARGET_TABLES`, close the earlier open read as DNF on a collision, record it in `curation`, and restore it on undo. Tests in `db/src/merge/` for the two `reading-status` merge scenarios, plus `merge_with_two_open_reads_keeps_later_open`.
- [ ] 1.7 REST:
  - `PUT /api/read-status` takes either field;
  - `GET /api/read-status/{uuid}` returns `reading_status` and `has_finished_read`;
  - a new `GET /api/read-status/{uuid}/reads` with `#[utoipa::path]`, registered with `routes!`.

  Integration tests in `server/src/backend/read_status/tests.rs`: an older client's `status` round-trip for every legacy mapping; `reading_status` wins; 400 for a body with neither; 404 for an unknown book; reads listed newest first; 401 unauthenticated; 5xx on a closed pool.
- [ ] 1.8 MCP: `book_read_status`, and `get_book` with `include=read_status`, return `reading_status`, `has_finished_read` and `reads`, with `furthest_percent` on DNF reads. Tests in `mcp/src/tools/read/tests.rs` for a book read twice and being reread.
- [ ] 1.9 Run `just openapi-gen` and commit `openapi/openapi.json`. Re-check the `add-backend-route` skill per rule 98 (`db/migrations/` and `shared/src/lib.rs` changed). Run `cargo test -p omnibus-db -p omnibus -p omnibus-shared -p omnibus-mcp`; all must be green.

## 2. Device sync (server, koreader plugin, mock-kobo)

- [ ] 2.1 Kobo going out: map the full status in `kobo_status`. Tests in `server/src/backend/kobo/` assert the sync item status for every one of the six statuses.
- [ ] 2.2 Kobo coming in:
  - `apply_status_info` calls `finish_tx` only for `Finished`;
  - parse `TimesStartedReading` and store the last count seen;
  - pass `device_reread` on a higher count, or on `Reading` dated after the latest finish.

  Tests: `kobo_reading_want_to_read_book_opens_read`, `kobo_meaningful_session_on_dnf_book_opens_read`, `kobo_reading_echo_leaves_dnf`, `kobo_ready_to_read_leaves_want_to_read`, `kobo_ready_to_read_leaves_finished`, `kobo_finished_closes_reread`, `kobo_higher_times_started_opens_reread`, `kobo_stale_reading_before_finish_opens_nothing`.
- [ ] 2.3 Add `TimesStartedReading` to `mock-kobo`'s state and control API. Test in the mock-kobo crate. Update the `kobo-validate` skill per rule 98.
- [ ] 2.4 KOReader: in `server/src/backend/koreader/state.rs`, map `abandoned` to DNF in both directions, and send no status for Want to read. In `omnibussync.lua`, stop dropping `abandoned`. Tests: Rust tests in `koreader/` for each mapping, and for reading a Want to read book opening a read; `just koreader-plugin-test` covers the plugin's sending and receiving `abandoned`.
- [ ] 2.5 Update `docs/kobo.md` (the mapping table, and ReadyToRead no longer setting unread) and `docs/koreader.md` (the On hold ↔ DNF line). Re-check the `koreader-validate` skill.
- [ ] 2.6 Hands-on: run `kobo-validate` and `koreader-validate` against a dev server, covering DNF, Want to read, finishing a reread on the device, and a reread from the beginning reaching each device.

## 3. Filters, series, Continue and stats (db, shared, server)

- [ ] 3.1 Smart shelves: make `status_condition` take `Is` and `IsNot` over all six statuses with the new meaning of unread, and change `RuleField::Status`'s operators. Update the MCP rule text in `mcp/src/tools/shelves.rs`. Tests in `db/src/shelves/rules.rs`'s tests for every scenario in the `reading-status-filters` smart-shelf requirement.
- [ ] 3.2 Add `FilterField::Status` to `shared/src/view_filters.rs` and compile it in `db/src/shelves/filter.rs` and the books-page clauses, for the asking reader. Tests in `db/src/books/page/tests/filters.rs`: include, exclude, and per-reader isolation.
- [ ] 3.3 Series and authors:
  - `reading_sql` counts rereading as read and DNF apart;
  - `row_if_in_progress` ignores DNF-only series;
  - `next_book` skips DNF, and returns the next book whatever its status when the starting book is Rereading.

  Tests in `db/src/browse/` and `db/src/series_progress/` for every scenario in `series-reading-progress`.
- [ ] 3.4 Continue: the resume query keeps `reading` and `rereading` (and rows with no status). Tests in `db/src/progress/` for a DNF book with a position and a reread.
- [ ] 3.5 Stats:
  - `FINISHED_EVENTS` reads finished reads;
  - `StatsSummary.dnf_reads` lists windowed DNF reads.

  Tests in `db/src/stats/tests/`: `reread_in_same_year_counts_twice`, `unread_after_finish_still_counts`, `undated_finished_read_not_counted`, `dnf_read_not_counted_but_time_kept`, `dnf_reads_carry_furthest_percent`, and the household-viewer case.
- [ ] 3.6 Run `just openapi-gen` and `just test`.

## 4. Web client (frontend-js)

- [ ] 4.1 Regenerate the API client. Then:
  - `ReadStatus.tsx` lists the six statuses in order, lists Rereading only with a finished read, and shows the derived status after a write; DNF's accessible name is "Did not finish";
  - the book page shows "Finished <month year>" or "Started <month year>" next to the status;
  - `autoReadStatus.ts` sends `reading_status`, finishes when the reader turns onto the end (not when the book opens there), and leaves want_to_read and DNF alone on open.

  Tests: `autoReadStatus.test.ts` covers each status turning onto the end, opening at the end, and not at the end; `ReadStatus` story `play`s cover Reading on a finished book showing Rereading after the prompt, and the date line.
- [ ] 4.2 Reread action: the prompt from the spec, opened by the Reread button and by Reading or Rereading in the menu on a finished book, the checkbox ticked by default, and the status write followed by start-position writes for each format with a position. The story `play` asserts both requests when ticked and only the status request when unticked.
- [ ] 4.3 FilterBar: add a Status field with the six values, including in "Save as shelf". Update the `ShelfForm` `STATUS_VALUES` and allow "is not". Update `filters.test.ts` and the `FilterBar` and `ShelfForm` stories.
- [ ] 4.4 Use the derived status in the rest of the app:
  - `bookStates.ts` and `seriesInProgress.ts` take on the new tallies;
  - `ReviewsTab.tsx` unlocks on `has_finished_read`;
  - the stats goal shows "Rereads count toward it.";
  - the drill-in lists DNF reads as "DNF at N%".

  Unit tests and stories for each.
- [ ] 4.5 Playwright: specs for the status menu, the Reread prompt, the Status filter, and the smart-shelf "is not" rule. Run `just e2e-ci` on them. Update the affected flow docs under `docs/qa/agentic_exploration/flows/` and `site/src/docs/`, and re-check `ui-validate` and `add-playwright-flow` per rule 98.

## 5. iOS client (omnibus-ios)

- [ ] 5.1 Models:
  - add `ReadingStatus` alongside `ReadStatus`;
  - decode `reading_status` as optional, falling back to the legacy `status` against an older server;
  - send both fields from `UserDataService.setReadStatus`.

  Tests in `omnibusTests` for decoding against new and old servers, and for the outbox coalescing the new field.
- [ ] 5.2 `ReadStatusAuto.transition` mirrors the web rules, finishing only when the reader turns onto the end. Update its tests to cover each status turning onto the end, opening at the end, and not at the end.
- [ ] 5.3 In `BookStage.swift`, the picker lists the six statuses with the DNF accessibility label, lists Rereading only with a finished read, and opens the Reread prompt for Reading or Rereading on a finished book. The book page shows the "Finished" or "Started" date. "Read again" / "Listen again" becomes the Reread prompt, queuing the status write and then the start positions through the outbox, so it works offline. Tests in `BookDetail` model tests for both checkbox states, and for the offline queue order. Update `.claude/rules/08-offline-writes.md`'s inventory row.
- [ ] 5.4 Add a Status field to the library filter. Update the smart-shelf rule editor. Make the Continue rail (`UserDataService.resumePoints`), the series tallies, the review spoiler gate (`ReviewViews.swift`), the stats goal copy and the drill-in's DNF reads, and `SiriLibrary.swift` follow the specs. Add a unit test for each derivation.
- [ ] 5.5 Run `just ios-test`, then an `ios-validate` tour covering the picker, Reread online and offline, the Status filter, and a DNF book leaving the Continue rail.

## 6. Integration

- [ ] 6.1 Run `just check` and the `frontend-js` checks (biome, tsc, vitest). All must be green.
- [ ] 6.2 Upgrade check: start a dev server on a copy of a pre-change database with finished, reading and unread books, sessions and journal completions. Confirm that each status, the finished counts and the goal are unchanged on web and iOS, and that each finished book now has one read.
- [ ] 6.3 File the GitHub issue to retire the legacy `status` field and `ReadStatus` from the wire (`ReadStatusRecord`, `SetReadStatus`, `BookReading`), listing the clients that must update first. Link it from #3211.

## Workflow follow-up

- Archive the change once the stack merges, and confirm that the five specs are created under `openspec/specs/` with their Purposes.
- Propose how rereads show in stats: a rereads count, marking rereads in lists, and whether rereads count toward the goal.
- Write the reading-log proposal: editing, deleting and adding reads, and typed dates. It also decides what happens when deleting an open read leaves a DNF read as the latest (for example, whether the book becomes DNF).
