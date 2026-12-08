# Tasks

Prerequisites:
- Figma comps for the Files & Details sync-row states and controls, and the admin Omnisync card, are signed off.
- Group 0 passes before work starts on groups 2 onward.

## 0. Go / no-go gate (Phase 0 prototype)

- [ ] 0.1 Run `prototypes/omnisync/align.py --model conformer` on one chapter of the Jekyll & Hyde fixture on a real Raspberry Pi 5 (4 GB, active cooling) and on a Pi 4. Run the int8 export as well. Record realtime factor and peak RSS in design.md's Benchmarks, replacing the projection. Pass: the Pi 5 reaches at least 10× realtime. If it doesn't, try Citrinet-512 and int8 before reopening decision 2.
- [ ] 0.2 Align two harder public-domain recordings with the prototype and score them with `compare.py` against Whisper references: one with music or several narrators, and one with unnarrated front matter. Record the results in Benchmarks. Pass: at least 95% of sentence starts within 1 s, and coverage that matches what is actually narrated.
- [ ] 0.3 Re-run the perturbation probe (`--perturb`, with and without `--skip 50`) with the Conformer at 25 fps. Re-tune the star penalty and skip cost if injected sentences land worse than 99% within 1 s or the clean book loses sentences. Update decision 3's numbers.

## 1. Fixtures and model bundle

- [ ] 1.1 Publish a `fixtures-vN` release asset per `test_data/epubs/README.md` holding:
  - two short Jekyll & Hyde chapter files (about 10 min of audio) and the Gutenberg EPUB;
  - their reference word timings as JSON;
  - the full 10-file set as an optional download for `just omnisync-bench`.
  Verify that `just fixtures` fetches it and the `db` public-domain tests still pass.
- [ ] 1.2 Write `omnisync bundle` (the subcommand lands in 2.1). It decodes the NeMo `tokenizer.model` protobuf by hand (pieces and scores) into `tokens.tsv` and writes `manifest.json` with sha256s, frame rate and feature settings. Publish `omnisync-model-v1` (`model.onnx`, `tokens.tsv`, `manifest.json`, the CC-BY-4.0 notice) as a release asset. Verify with a unit test that decodes a checked-in 3-piece `.model` sample into the expected TSV rows.

## 2. The `omnisync` crate: alignment core

- [ ] 2.1 Scaffold the `omnisync/` workspace crate (library and binary, out of default-members like `mcp`):
  - a `//!` doc on every module (rule 05);
  - a `thiserror` `OmnisyncError` for predictable failures (bad manifest, model missing or hash mismatch, ffmpeg failure);
  - `ort` with `load-dynamic`.
  Wire it into `just test`, `just lint` and CI the way `mcp` is. Verify that `cargo test -p omnisync` and clippy run clean on an empty suite.
- [ ] 2.2 Sentence splitting and speech normalization (`text/`): rule-based sentence ends, abbreviation and closing-quote handling, a 40-word soft split, and a normalized copy that maps back to original offsets. Port the cases that broke the prototype. Tests in `text/tests.rs`:
  - `split_keeps_mr_and_dr_inside_a_sentence`
  - `split_caps_curly_quoted_dialogue_at_forty_words`
  - `normalize_spells_numbers_and_maps_offsets_back`
- [ ] 2.3 Unigram tokenizer (`tokenizer.rs`): a Viterbi over `tokens.tsv` scores, with the word-boundary marker. Tests:
  - `tokenize_matches_reference_segmentation_for_fixture_words`, with expected pieces from the NeMo tokenizer checked in as data;
  - `tokenize_drops_characters_outside_the_vocabulary`.
- [ ] 2.4 Kaldi fbank features (`features.rs`): 80 bins, Povey window, 10 ms hop, pre-emphasis 0.97, no dither, `snip_edges = false`, per-chunk per-feature normalization. Test `fbank_matches_golden_frames_within_1e3` against a small golden array. The array is generated once by the prototype's torchaudio path and checked in as fixture data.
- [ ] 2.5 Inference and emission ring buffer (`model.rs`, `emissions.rs`): an ONNX session with configured threads; 30 s chunks with 2 s of context; blank moved to column 0; a star column appended; only the chunks the current window spans are kept. Tests:
  - `emissions_ring_evicts_chunks_behind_the_window` (pure);
  - `decode_transcribes_fixture_clip`, gated on the model bundle being present, asserting a word error rate under 10% against the reference text.
- [ ] 2.6 CTC search (`search.rs`): Viterbi with a free end, star tokens, skip arcs (cost per skipped sentence, maximum 6) and `i16` backpointers. Tests on synthetic emissions:
  - `search_stops_early_when_text_outlasts_audio`
  - `search_parks_unexplained_audio_in_star`
  - `search_skips_sentences_with_no_audio`
  - `search_backpointers_handle_skips_beyond_i8`
  - `search_reports_first_frame_of_each_words_first_token`
- [ ] 2.7 Windowing, confidence and coverage (`window.rs`): 90 s windows with a 15 s margin and 1.5× slack, commit and slide rules, a 0.5 confidence floor, and coverage over narrated characters. Tests:
  - `window_commits_only_sentences_ending_before_margin`
  - `window_slides_past_audio_with_no_text`
  - `coverage_counts_dropped_sentences_as_unmatched`
  - `expanded_number_takes_start_of_its_first_spoken_word`, where `1886` maps back to one original word
- [ ] 2.8 `omnisync align` worker protocol (`cli/align.rs`):
  - reads the manifest JSON;
  - streams ffmpeg audio per chapter pair;
  - prints `progress`, `segment` (with its word offsets and starts) and `summary` JSON lines, and exits non-zero with an error line on failure.
  Tests:
  - `align_manifest_rejects_unknown_version`
  - `align_reports_model_hash_mismatch`
  - an end-to-end `align_fixture_meets_accuracy_floor`, gated on the bundle, asserting a sentence-start median at or under 0.5 s and at least 97% within 1 s, and a word-start median at or under 0.2 s and at least 97% within 0.5 s, against the fixture reference.

## 3. Tooling

- [ ] 3.1 `omnisync eval` and `omnisync decode`. `eval` matches words through `similar`'s diff and counts only runs of 3 or more, then reports median, p90, share within 1 s and drift slope, for sentence starts and for word starts. Unit tests in `cli/eval/tests.rs`:
  - `eval_ignores_matches_shorter_than_three_words`
  - `eval_reports_zero_slope_for_constant_offset`
- [ ] 3.2 `omnisync bench --manifest`: times decoding, features, inference and search, and reports realtime factors and peak RSS. Add an `omnibus-db` example, `omnisync_manifest`, that builds a manifest from any EPUB and audio files using the real walk. Add `just omnisync-model`, `just omnisync-bench <epub> <audio…>` and `just omnisync-eval`, and document them in CLAUDE.md's quick commands. Verify that `just omnisync-bench` runs on the full fixture.
- [ ] 3.3 Parity: run `just omnisync-bench` and `omnisync eval` on the full Jekyll & Hyde fixture. Pass: Rust accuracy within 0.05 s of the prototype's sentence and word medians and within 0.5 points of its within-1 s shares, and a realtime factor at least as high. Record the Rust numbers in Benchmarks. Then repeat 0.1 on the Pi 5 with the Rust binary.
- [ ] 3.4 Add `just omnisync-eval` to CI as a gating job on the short fixture: a cached model bundle, about 10 min of audio, failing on any regression past the floors in 2.8.

## 4. Data layer (db)

- [ ] 4.1 Migrations per rule 06:
  - `NNNN_omnisync.sql`: `omnisync_maps` (statuses `queued | running | ready | partial | failed`, with `requested_at`), `omnisync_segments` (`WITHOUT ROWID`, index on `(map_id, audio_start)`, a packed `words` BLOB per decision 5), and the settings columns `omnisync_enabled` and the model state;
  - `NNNN_users_can_initiate_omnisync.sql`: the column, default 0, backfilled to 1 for admins, following `0112_users_can_request.sql`.
  Run `UPDATE_MIGRATION_LOCK=1 cargo test -p omnibus-db migration_lock`. Tests:
  - `migration_creates_omnisync_tables_with_cascades`, which deletes a book and checks its maps and segments are gone;
  - `migration_grants_can_initiate_omnisync_to_existing_admins_only`.
- [ ] 4.2 `db/src/omnisync/` map store: enqueue (idempotent while a request is queued or running), set status and progress, finish (swap the new map in and delete the old one in one transaction), remove (delete rows and segments), list for a book. The error enum wraps `sqlx` (rule 02). Tests in `omnisync/tests/store.rs`:
  - `finish_replaces_previous_map_atomically`
  - `failed_regenerate_keeps_previous_map`
  - `enqueue_returns_existing_request_when_already_queued`
  - `remove_deletes_queued_and_ready_rows_with_segments`
  - `segment_words_round_trip_through_packed_blob`, including a word with no time
  - `unpack_words_rejects_unknown_version`
- [ ] 4.3 Default pairing, staleness and applicability (`omnisync/select.rs`): the served EPUB plus audio in timeline order; snapshots compared through the existing validator; a narrations link gets no map. Tests:
  - `applicable_map_requires_matching_ebook_file_id`
  - `map_is_stale_when_any_audio_etag_changes`
  - `narrations_link_falls_back_to_existing_tiers`
- [ ] 4.4 Permission plumbing in `db/src/auth/`: read and write `can_initiate_omnisync` with the other flags, admins passing every check. Test `can_initiate_omnisync_is_implied_for_admins`.
- [ ] 4.5 Manifest builder (`omnisync/manifest.rs`): spine texts from the `epub_spine_stats` walk, skipping non-linear, navigation and footnote documents; audio paths and offsets; chapter pairs from `anchors.rs`. Test `manifest_offsets_match_spine_stats_ruler` on a fixture EPUB, and `manifest_falls_back_to_one_stream_when_chapters_do_not_pair`.
- [ ] 4.6 Model install (`omnisync/model.rs`): download the bundle to `$OMNIBUS_DATA_DIR/omnisync/models/<id>/`, verify sha256s pinned in code, record progress and errors in settings, and accept a bundle unpacked by hand. Tests:
  - `install_rejects_bundle_with_wrong_hash`
  - `install_accepts_preplaced_bundle`
  Both use a local fixture server, never the network.
- [ ] 4.7 `Task::OmnisyncAlign` and the runner (`worker/handlers/omnisync.rs`):
  - wire `resource_key` and the semaphore of 1;
  - spawn the sibling `omnisync` binary at `nice 10` with the thread rule (debug builds honor `OMNIBUS_OMNISYNC_BIN` for tests);
  - relay progress, store segments, set `ready` / `partial` / `failed`, enforce the timeout, kill on cancel.
  Tests use a stub binary that prints canned lines:
  - `align_task_marks_partial_below_seventy_percent`
  - `align_task_fails_with_reason_on_nonzero_exit`
  - `align_task_kills_child_on_timeout`
- [ ] 4.8 Request queue runner (`worker/omnisync_queue.rs`):
  - starts the oldest `queued` row when nothing is running;
  - wakes on a new request, a finished map, and boot (where `running` resets to `queued`);
  - disabling Omnisync deletes queued rows and kills and deletes the running one, leaving ready and partial maps;
  - nothing else enqueues.
  Tests:
  - `queue_runs_requests_in_request_order_one_at_a_time`
  - `scan_adding_audiobook_queues_nothing`
  - `changed_epub_marks_map_stale_without_requeueing`
  - `disabling_drops_queue_and_kills_running_but_keeps_ready_maps`
  - `boot_resumes_running_request`
- [ ] 4.9 Re-check the `add-backend-route` skill per rule 98, because `db/migrations/`, `db/src/worker.rs` and the settings changed.

## 5. Mapping tier

- [ ] 5.1 Add the Omnisync tier to `anchor_context`, `audio_candidate` and `epub_candidate` in `db/src/cross_format/resume.rs`:
  - snap to sentence starts in both directions;
  - next-matched-sentence rules for unnarrated text and audio with no text;
  - the existing anchors for gaps longer than a chapter;
  - `confidence: user_anchored` with `sentence_matched: true`;
  - for `derive=cfi`, the CFI built straight from `(spine_index, char_start)`.
  Tests in `cross_format/tests/omnisync.rs`:
  - `ebook_to_audio_snaps_to_sentence_start_mid_sentence`
  - `ebook_position_on_sentence_boundary_maps_to_that_sentence`
  - `audio_in_pause_maps_to_following_sentence`
  - `unnarrated_front_matter_maps_to_next_matched_sentence`
  - `appendix_after_last_sentence_maps_to_end_of_audio`
  - `credits_map_to_first_narrated_sentence`
  - `long_unmatched_gap_falls_back_to_chapter_tier`
  - `map_outranks_user_anchors_and_restores_them_when_stale`
  - `unlinked_book_with_map_offers_nothing`
  - `ready_map_stays_in_use_while_omnisync_is_off`
  - `regenerating_map_keeps_previous_map_in_use`
- [ ] 5.2 Kobo and KOReader follow on the new tier. Tests:
  - in `server/src/backend/kobo/`'s suite, `follow_link_span_uses_sentence_matched_position`;
  - in the kosync suite, `kosync_pull_returns_xpointer_of_matched_sentence`.
  Re-check the `kobo-validate` and `koreader-validate` skills per rule 98.

## 6. Wire types and REST API (shared, server)

- [ ] 6.1 `shared/`:
  - `sentence_matched: Option<bool>` on `CrossFormatCandidate` and on the alignment view;
  - `can_initiate_omnisync` on `UserPermissions`, `AdminUserRow` and the user create/update bodies;
  - new `OmnisyncStatus` (status, coverage, progress, queue position, reason, model id) and `OmnisyncSettings` (enabled, model state, running book, queue length) wire types with utoipa schemas.
  Serde tests in `shared/src/cross_format/tests.rs` and `shared/src/auth.rs`:
  - `candidate_without_sentence_matched_decodes`
  - `confidence_serializes_only_three_values`
  - `permissions_without_can_initiate_omnisync_decode_as_false`
  Confirm with the Android repo that its decoder ignores unknown keys on `UserPermissions` and `CrossFormatCandidate`; file an issue there if not.
- [ ] 6.2 Book routes, each with `#[utoipa::path]` and registered with `routes!`:
  - `GET /api/books/{uuid}/omnisync`: status, for anyone who can see the book;
  - `POST /api/books/{uuid}/omnisync`: generate or regenerate, 202 (`can_initiate_omnisync`; 409 while disabled or the model isn't installed; 422 without both formats or for a non-English book);
  - `DELETE /api/books/{uuid}/omnisync`: remove, 204, cancelling a queued or running request (`can_initiate_omnisync`).
  Integration tests in `server/src/backend/omnisync/tests.rs`:
  - 200 with each status;
  - 403 for generate and remove without the permission, with nothing queued;
  - 202 for an admin who doesn't hold the flag;
  - 409 while disabled;
  - 422 for a French book and for an ebook-only book;
  - 404 for an unknown book;
  - 401 unauthenticated;
  - 5xx on a closed pool.
- [ ] 6.3 Admin user routes accept and return `can_initiate_omnisync`. Extend the existing admin-users tests for create, update and list.
- [ ] 6.4 `GET` and `PUT /api/admin/omnisync` (admin only). Turning it on starts the model install. Turning it off drops the queue and keeps maps. Tests:
  - 403 for non-admins;
  - `put_enabled_starts_model_install`;
  - `put_disabled_drops_queue_and_keeps_maps`;
  - `get_reports_running_book_and_queue_length`.
- [ ] 6.5 Run `just openapi-gen` and commit `openapi/openapi.json`. Verify that the stale-contract test passes.

## 7. Build, packaging and docs

- [ ] 7.1 `flake.nix`: add `onnxruntime` to the default shell and export `ORT_DYLIB_PATH` in the shellHook. Update rule 01's shell table. Verify that `nix develop --command cargo test -p omnisync` loads the library.
- [ ] 7.2 Dockerfile: build `omnisync` next to `omnibus`, and install the pinned official ONNX Runtime shared library for amd64 and arm64. Verify both architectures build and that `omnisync decode` on the fixture clip works inside the image.
- [ ] 7.3 Run `cargo deny check` against `ort`, `similar` and the FFT crate. Add `ORT_DYLIB_PATH` and the debug-only `OMNIBUS_OMNISYNC_BIN` to `docs/environment.md` and `.env.example`. Add the `omnisync/` crate and the worker-to-binary flow to `docs/architecture.md`, and link the crate from CLAUDE.md's architecture paragraph.
- [ ] 7.4 User docs: add an Omnisync page under `site/src/docs/` through `site/docs-nav.json` and `just site-docs`. It covers what it does, turning it on, granting the permission, generating a map from Files & Details, Pi expectations, that the mobile apps don't support it yet, air-gapped model install, and the CC-BY-4.0 model attribution. Verify with `just site-docs-check`.

## 8. Web client (frontend-js)

- [ ] 8.1 Regenerate the API client. Add an `omnisyncQuery` (polling while queued or running) and a pure `omnisyncLine(status)` copy helper. It has vitest cases for every status: ready, partial, waiting with position, matching with percent, out of date, failed, unsupported language, and never matched.
- [ ] 8.2 In `pages/BookDetail/FilesDetails.tsx`, add the status line to `SyncRow` / `SyncLine`. Add the *Generate sentence sync* / *Regenerate* and *Remove* controls, shown only while Omnisync is enabled with its model installed and the viewer holds `can_initiate_omnisync` (or is admin). *Remove* confirms through `ConfirmDialog`, and loading follows rule 12. Storybook `play` tests in `FilesDetails.stories.tsx`:
  - each status's copy;
  - the controls send their requests;
  - the controls are absent without the permission, while disabled, and while the model is installing.
- [ ] 8.3 Add an `OmnisyncCard` to `pages/Admin/`: the switch, model download progress and errors, attribution, the running book and queue length, and recent failures. Use a pure `omnisync.ts` with vitest cases, and an `OmnisyncCard.stories.tsx` play test for turning it on and off.
- [ ] 8.4 Add the *Start sentence sync* grant to `UserModals.tsx`, listed only while Omnisync is enabled, like the request grants. Extend `users.test.ts` and the `UserModals` stories.
- [ ] 8.5 Immersive reading starts the docked audio at the mapped sentence. Extend the immersive-open path's test to assert it uses the candidate's `audio_position_seconds` when `sentence_matched`.
- [ ] 8.6 Playwright. Specs drive maps through the stub aligner (`OMNIBUS_OMNISYNC_BIN`):
  - a Files & Details spec: generate, the waiting and progress states, regenerate, remove, and absent controls for a user without the permission;
  - an admin card spec: on, then off with a queued book;
  - a cross-format spec where reading to a seeded sentence then opening the player lands on that sentence's time.
  Run `just e2e-ci` on them. Update `docs/qa/agentic_exploration/flows/` for the sync row, and re-check `ui-validate` per rule 98.

## 9. iOS and Android

- [ ] 9.1 No app work in version 1. Confirm on a Mac that the current iOS build, unchanged, signs in against a dev server with this change and resumes a linked, mapped book online at the matched sentence (an `ios-validate` tour). Record the result in the PR.

## 10. Integration checks

- [ ] 10.1 Run `just check` and `just e2e-ci`, then a hands-on run on a dev server with the full fixture:
  - turn Omnisync on, grant a reader the permission, and generate two books from Files & Details;
  - turn it off mid-queue and confirm the finished map stays in use;
  - read to a sentence on the web and open the player;
  - listen and sync a mock Kobo (`kobo-validate`) and KOReader (`koreader-validate`).
  Record any sharp edges in the flow docs.
- [ ] 10.2 Once 3.3 has passed, remove `prototypes/omnisync/`, since the Rust benchmarks are now the record.

## Workflow follow-up

- Archive the change once the PRs land and the Pi 5 numbers are recorded.
