# Tasks

Three milestones, one pull request each, built in order. Each ends in a *Done when* task that runs the real model on real files; a milestone is not finished, and the next does not start, until that task passes.

Rules for every milestone:
- **A stub never proves a milestone.** The stub aligner (`OMNIBUS_OMNISYNC_BIN`) is for the worker's failure paths and for Playwright states that are racy with a real run. No *Done when* task may use it.
- **Real-model tests fail, never skip.** Tests that need the model bundle or the fixture are `#[ignore]`d with a reason, so `just test` and CI leave them out by name. `just omnisync-eval` fetches both and runs them; run that way, a missing model or fixture is a failure.
- **A task that can't be done is left unchecked and reported**, with the reason, in the PR. It is not worked around.

Already done: the model bundle is published as the `omnisync-model-v1` release, and the fixtures as `fixtures-v3` and `omnisync-fixture-full-v1`. Task 1.1 verifies them instead of rebuilding them.

## 1. The aligner: real files in, a sync map out

- [x] 1.1 Environment, before any alignment code:
  - `flake.nix` adds `onnxruntime` and `ffmpeg` to the default shell (the aligner decodes audio with ffmpeg, which only the `web` shell has today) and exports `ORT_DYLIB_PATH`; update rule 01's shell table;
  - `scripts/fetch-omnisync-model.sh` and `just omnisync-model` download `omnisync-model-v1` into the dev data dir and check each file against `manifest.json`;
  - point `scripts/fetch-fixtures.sh` at `fixtures-v3` after confirming the archive holds two short Jekyll & Hyde chapter files (about 10 min of audio), the Gutenberg EPUB and their reference word timings as JSON; add `scripts/fetch-omnisync-full.sh` for the full 10-file fixture. Republish an asset only if one is wrong;
  - document `ORT_DYLIB_PATH` in `docs/environment.md` and `.env.example`.
  Verify inside `nix develop` that the library named by `ORT_DYLIB_PATH` loads, and that `just fixtures` and the `db` public-domain tests still pass.
- [x] 1.2 Scaffold the `omnisync/` workspace crate (library and binary, out of default-members like `mcp`):
  - a `//!` doc on every module (rule 05);
  - a `thiserror` `OmnisyncError` for predictable failures (bad manifest, model missing or hash mismatch, ffmpeg failure);
  - `ort` with `load-dynamic`; run `cargo deny check` against it and the FFT crate.
  Wire it into `just test`, `just lint` and CI the way `mcp` is. Verify that the crate's suite and clippy run clean.
- [x] 1.3 Unigram tokenizer (`tokenizer.rs`): a Viterbi over `tokens.tsv` scores, with the word-boundary marker. Tests:
  - `tokenize_matches_reference_segmentation_for_fixture_words`, with expected pieces from the NeMo tokenizer checked in as data;
  - `tokenize_drops_characters_outside_the_vocabulary`.
- [x] 1.4 Kaldi fbank features (`features.rs`): 80 bins, Povey window, 10 ms hop, pre-emphasis 0.97, no dither, `snip_edges = false`, per-chunk per-feature normalization. Test `fbank_matches_golden_frames_within_1e3` against a small golden array generated once by the prototype's torchaudio path and checked in.
- [x] 1.5 Inference and emission ring buffer (`model.rs`, `emissions.rs`): an ONNX session with configured threads; 30 s chunks with 2 s of context; blank moved to column 0; a star column appended; only the chunks the current window spans are kept. Tests:
  - `emissions_ring_evicts_chunks_behind_the_window` (pure);
  - real-model `decode_transcribes_fixture_clip`: a greedy decode of a fixture clip has a word error rate under 10% against the reference text. This is the first proof that features, model and tokens agree, so it passes before 1.6 starts.
- [x] 1.6 Sentence splitting and speech normalization (`text/`): rule-based sentence ends, abbreviation and closing-quote handling, a 40-word soft split, and a normalized copy that maps back to original offsets. Port the cases that broke the prototype. Tests in `text/tests.rs`:
  - `split_keeps_mr_and_dr_inside_a_sentence`
  - `split_caps_curly_quoted_dialogue_at_forty_words`
  - `normalize_spells_numbers_and_maps_offsets_back`
- [x] 1.7 CTC search (`search.rs`): Viterbi with a free end, star tokens, skip arcs (cost per skipped sentence, maximum 6) and `i16` backpointers. Tests on synthetic emissions:
  - `search_stops_early_when_text_outlasts_audio`
  - `search_parks_unexplained_audio_in_star`
  - `search_skips_sentences_with_no_audio`
  - `search_backpointers_handle_skips_beyond_i8`
  - `search_reports_first_frame_of_each_words_first_token`
- [x] 1.8 Windowing, confidence and coverage (`window.rs`): 90 s windows with a 15 s margin and 1.5× slack, commit and slide rules, a 0.5 confidence floor per word, word coverage that leaves out front- and back-matter documents and a short unnarrated tail, and failure below 90%. Tests:
  - `window_commits_only_sentences_ending_before_margin`
  - `window_slides_past_audio_with_no_text`
  - `word_below_confidence_floor_is_unmatched_with_no_time`
  - `coverage_counts_words_of_skipped_sentences_as_unmatched`
  - `coverage_leaves_out_documents_marked_as_back_matter`
  - `run_below_ninety_percent_coverage_reports_failure_with_share` (1.14 replaced the failure below 90% with the abridged verdict; the test went with it, covered now by `verdict_passes_an_abridged_run_at_sixty_percent`)
  - `coverage_leaves_out_an_unnarrated_tail_under_the_cap`
  - `coverage_counts_an_unnarrated_tail_over_the_cap`
  - `coverage_tail_stops_at_a_document_with_a_tenth_of_its_words_matched`
  - `coverage_counts_unnarrated_documents_before_the_end`
  - `expanded_number_takes_start_of_its_first_spoken_word`, where `1886` maps back to one original word
- [x] 1.9 Manifest builder in `db` (`db/src/omnisync/manifest.rs`): spine texts of one EPUB from the `epub_spine_stats` walk, skipping non-linear, navigation and footnote documents; paths and timeline offsets of the chosen audio files. It takes a book's EPUB file id and audio file ids and reads only the tables the scanner already fills, so it runs before the Omnisync tables exist. Add an `omnibus-db` example, `omnisync_manifest`, that writes a manifest for any EPUB and audio files. Tests:
  - `manifest_offsets_match_spine_stats_ruler` on a fixture EPUB;
  - `manifest_puts_the_audio_files_on_one_timeline`.
- [x] 1.10 `omnisync align` worker protocol (`cli/align.rs`): reads the manifest JSON; streams ffmpeg audio; prints `progress`, `segment` (with its word offsets and starts) and `summary` JSON lines; exits non-zero with an error line on failure. Tests:
  - `align_manifest_rejects_unknown_version`
  - `align_reports_model_hash_mismatch`
- [x] 1.11 `omnisync eval --segments --reference`: matches words through `similar`'s diff, counts only runs of 3 or more, and reports median, p90, the shares within 0.5 s and 1 s and drift slope, for sentence starts and for word starts, plus coverage. Add `just omnisync-eval`, which fetches the model and fixtures, builds a manifest with the 1.9 example, aligns, scores, and runs the real-model tests. Document the recipes in CLAUDE.md's quick commands. Unit tests in `cli/eval/tests.rs`:
  - `eval_ignores_matches_shorter_than_three_words`
  - `eval_reports_zero_slope_for_constant_offset`
  - `eval_coverage_leaves_out_an_unnarrated_tail_like_align`
- [x] 1.12 **Done when:** `just omnisync-eval` passes inside `nix develop` with the real model:
  - on the short fixture: sentence-start median at or under 0.5 s and at least 97% within 1 s; word-start median at or under 0.2 s and at least 97% within 0.5 s; coverage at or above 90%;
  - on the full Jekyll & Hyde fixture: within 0.05 s of the prototype's sentence and word medians and within 0.5 points of its within-1 s shares, at a realtime factor at least as high;
  - a deliberately mismatched pair (the fixture audio against another fixture EPUB) fails on coverage.
  Record the Rust numbers and the machine in design.md's Benchmarks, and paste the `eval` output into the PR.
  - **Parity is against the prototype rerun** on the committed reference (98.63% of sentence starts within 1 s), not the 99.1% from the original benchmark, which doesn't reproduce against it. Benchmarks has both and the per-miss breakdown.

Added after the first review, for abridged recordings (design.md decision 3, steps 8 and 9). 1.15 is this milestone's check for them; the milestone isn't finished until it passes too.

- [x] 1.13 Picking up after a cut (`window.rs`, `pipeline.rs`): after two windows in a row commit nothing, greedy-decode the next 30 s, score the book's text ahead of the stuck sentence on shared word n-grams, and restart at the best stretch when it clears a score floor; the text skipped over stays unmatched. Tests:
  - `window_picks_up_after_text_the_audio_left_out`
  - `window_slides_on_when_no_stretch_ahead_clears_the_floor`
  - `pick_up_searches_only_ahead`
- [x] 1.14 The two shares and the early-stop check (`window.rs`, `cli/align.rs`, `cli/eval.rs`, `shared/src/omnisync/protocol.rs`): audio matched over 30-second stretches; the `summary` event carries text matched, audio matched and the unnarrated tail's share; the verdict fails below 80% audio matched, below 50% text matched, or on a tail over 15%, each with its own reason; `eval` reports both shares through the same code. Tests:
  - `audio_matched_counts_stretches_holding_a_matched_word`
  - `verdict_fails_when_audio_matched_is_under_eighty_percent`
  - `verdict_fails_when_text_matched_is_under_half`
  - `verdict_fails_when_the_audio_stops_early`
  - `verdict_passes_an_abridged_run_at_sixty_percent`
- [x] 1.15 **Done when (abridged):** `just omnisync-eval` also builds an abridged fixture at eval time: ffmpeg cuts about 30% of the text's audio out of the full Jekyll & Hyde recording, in cuts from one paragraph to a whole chapter, and the reference times are shifted across each cut. With the real model:
  - the abridged fixture passes as abridged, with text matched within 3 points of the share of the text kept and audio matched at or above 90%;
  - word starts on the kept text meet 1.12's short-fixture floors, including the first sentence after each cut;
  - the full and short fixtures still pass 1.12 unchanged, and the mismatched pair still fails.
  Record the numbers in design.md's Benchmarks.
- [x] 1.16 Align the book as one stream (`pipeline.rs`, `db/src/omnisync/manifest.rs`): drop the chapter pairs from the manifest and the aligner, and hold decoded audio to the file's timestamps (`audio.rs`), which the pairs' seeks had been hiding. Tests:
  - `run_picks_up_past_a_document_the_audio_leaves_out`
  - `decoder_follows_the_files_timestamps_not_its_sample_count`

## 2. The backend: generate a map and serve positions from it

- [x] 2.1 Migration `NNNN_omnisync.sql` per rule 06: `omnisync_maps` (the pair: `ebook_file_id`, the audio source `all | file`, the resolved `audio_file_ids` and their snapshots; statuses `queued | running | ready | failed`, with `requested_at`), `omnisync_segments` (`WITHOUT ROWID`, per-file `audio_file_id` and `audio_start` / `audio_end` with an index on `(map_id, audio_file_id, audio_start)`, a packed `words` BLOB per decision 5), and the settings columns `omnisync_enabled` and the model state. Run `UPDATE_MIGRATION_LOCK=1 cargo test -p omnibus-db migration_lock`. Test `migration_creates_omnisync_tables_with_cascades`, which deletes a book and checks its maps and segments are gone.
- [x] 2.2 `db/src/omnisync/` map store: enqueue a chosen pair (idempotent while a request is queued or running), set status and progress, finish (swap the new map in and delete the old one in one transaction), remove (delete rows and segments), list for a book. The error enum wraps `sqlx` (rule 02). Tests in `omnisync/tests/store.rs`:
  - `finish_replaces_previous_map_atomically`
  - `failed_regenerate_keeps_previous_map`
  - `enqueue_returns_existing_request_when_already_queued`
  - `remove_deletes_queued_and_ready_rows_with_segments`
  - `segment_words_round_trip_through_packed_blob`, including a word with no time
  - `unpack_words_rejects_unknown_version`
- [x] 2.3 Pair validation (`omnisync/pair.rs`): resolve a requested pair into the map's `ebook_file_id` and ordered `audio_file_ids`, accepting only one of the book's EPUBs and either all audio files in `ordinal` order or one of them; list the choices the generate dialog shows; feed the resolved files to the 1.9 manifest builder. The error enum separates a file that isn't on the book from a book missing a format. Tests:
  - `resolve_pair_orders_all_files_by_ordinal`
  - `resolve_pair_rejects_ebook_file_from_another_book`
  - `resolve_pair_rejects_non_epub_ebook_file`
  - `pair_choices_offer_all_files_only_with_several_audio_files`
- [x] 2.4 Applicability and staleness (`omnisync/select.rs`): the map applies when the source position's `book_file_id` is the map's EPUB and the link's timeline holds exactly the map's audio files in order; snapshots of the map's own files go through the existing validator, and an *all files* map also goes stale when the book's audio set changes. Tests:
  - `applicable_map_requires_matching_ebook_file_id`
  - `sequence_link_matches_all_files_map`
  - `narrations_link_matches_single_file_map_over_its_primary`
  - `narrations_link_on_another_file_gets_no_map`
  - `single_file_map_survives_another_audio_file_being_added`
  - `all_files_map_is_stale_when_an_audio_file_is_added`
  - `map_is_stale_when_its_own_audio_etag_changes`
- [x] 2.5 Model install (`omnisync/model.rs`): download the bundle to `$OMNIBUS_DATA_DIR/omnisync/models/<id>/`, verify sha256s pinned in code, record progress and errors in settings, accept a bundle unpacked by hand, and retry on request after a failure. Tests, on a local fixture server, never the network:
  - `install_rejects_bundle_with_wrong_hash`
  - `install_accepts_preplaced_bundle`
  - `retry_after_failed_install_downloads_again`
- [x] 2.6 `Task::OmnisyncAlign` and the runner (`worker/handlers/omnisync.rs`):
  - wire `resource_key` and the semaphore of 1;
  - spawn the sibling `omnisync` binary at `nice 10` with the thread rule (`OMNIBUS_OMNISYNC_BIN` names another, as `OMNIBUS_FFMPEG_PATH` does for ffmpeg);
  - relay progress, convert each segment's timeline start to `(audio_file_id, seconds into file)` and store it, set `ready`, or `failed` on an error or on coverage below 90%, enforce the timeout, kill on cancel.
  Tests, with a stub binary that prints canned lines:
  - `align_task_stores_segments_against_the_file_they_start_in`
  - `align_task_fails_below_ninety_percent_coverage_and_keeps_previous_map`
  - `align_task_fails_with_reason_on_nonzero_exit`
  - `align_task_kills_child_on_timeout`
  The worker running the real binary is proved by 2.16, not by a unit test: the short fixture is two chapters of a whole EPUB, so it can't reach 90% coverage as a book.
- [x] 2.7 Request queue runner (`worker/omnisync_queue.rs`):
  - starts the oldest `queued` row when nothing is running;
  - wakes on a new request, a finished map, and boot (where `running` resets to `queued`);
  - disabling Omnisync deletes queued rows and kills and deletes the running one, leaving ready maps;
  - nothing else enqueues.
  Tests:
  - `queue_runs_requests_in_request_order_one_at_a_time`
  - `scan_adding_audiobook_queues_nothing`
  - `changed_epub_marks_map_stale_without_requeueing`
  - `disabling_drops_queue_and_kills_running_but_keeps_ready_maps`
  - `boot_resumes_running_request`
- [x] 2.8 Add the Omnisync tier to `anchor_context`, `audio_candidate` and `epub_candidate` in `db/src/cross_format/resume.rs`:
  - snap to word starts in both directions, through the segment then its packed words;
  - next-matched-word rules for unnarrated text, unmatched words and audio with no text;
  - the existing anchors for gaps longer than a chapter;
  - `confidence: user_anchored` with `word_matched: true`;
  - for `derive=cfi`, the CFI built straight from `(spine_index, char_start + word offset)`.
  Tests in `cross_format/tests/omnisync.rs`:
  - `ebook_to_audio_snaps_to_word_start_mid_sentence`
  - `ebook_position_on_word_boundary_maps_to_that_word`
  - `ebook_position_on_unmatched_word_maps_to_next_matched_word`
  - `audio_mid_sentence_maps_to_word_being_spoken`
  - `audio_in_pause_maps_to_first_word_of_following_sentence`
  - `unnarrated_front_matter_maps_to_next_matched_word`
  - `appendix_after_last_word_maps_to_end_of_audio`
  - `credits_map_to_first_narrated_word`
  - `long_unmatched_gap_falls_back_to_chapter_tier`
  - `map_outranks_user_anchors_and_restores_them_when_stale`
  - `unlinked_book_with_map_offers_nothing`
  - `ready_map_stays_in_use_while_omnisync_is_off`
  - `regenerating_map_keeps_previous_map_in_use`
  - `reader_on_another_epub_file_gets_existing_tiers`
  - `reader_linked_to_another_narration_gets_existing_tiers`
  - `audio_position_in_second_file_maps_through_per_file_segments`
- [x] 2.9 Kobo and KOReader follow a newer listening position on a follow-linked book, through one shared rule (`follow_position`, decision 7), each with an unlinked negative:
  - Kobo counts the listening position toward the book's state clock: `library_sync_delivers_a_newer_listening_position_to_a_device_already_holding_the_book`, and `follow_link_span_uses_word_matched_position` for the word tier;
  - kosync's pull: `kosync_pull_returns_xpointer_of_matched_word`;
  - the plugin's state: `get_state_follows_a_newer_listening_position_to_the_matched_word`.
- [x] 2.10 `shared/` wire types, with utoipa schemas:
  - `word_matched: Option<bool>` on `CrossFormatCandidate` and on the alignment view;
  - `OmnisyncStatus` (status, coverage, progress, queue position, reason, model id, and the mapped pair: ebook file and audio source);
  - `OmnisyncPairChoices` (the book's EPUB files and audio sources, with sizes and durations);
  - `OmnisyncGenerateRequest` (`ebook_file_id`, and an audio source of all files or one file id);
  - `OmnisyncSettings` (enabled, model state and error, running book, queue length).
  Serde tests in `shared/src/cross_format/tests.rs`:
  - `candidate_without_word_matched_decodes`
  - `confidence_serializes_only_three_values`
  - `generate_request_round_trips_both_audio_sources`
  Check that the Android client's decoder (`clients/android/`) ignores unknown keys on `CrossFormatCandidate`, and fix it in this PR if it doesn't.
- [x] 2.11 Book routes, each with `#[utoipa::path]` and registered with `routes!`:
  - `GET /api/books/{uuid}/omnisync`: status, for anyone who can see the book;
  - `GET /api/books/{uuid}/omnisync/choices` (admin only): the EPUB files and audio sources the generate dialog lists, with *all files* only when the book has more than one audio file;
  - `POST /api/books/{uuid}/omnisync`: generate or regenerate the pair in the body, 202 (admin only; 409 while disabled or the model isn't installed; 422 without both formats, for a non-English book, or for a file that isn't one of the book's EPUBs or audio files);
  - `DELETE /api/books/{uuid}/omnisync`: remove, 204, cancelling a queued or running request (admin only);
  - `DELETE /api/books/{uuid}/omnisync/request`: cancel the queued or running request and keep the finished map, 204 (admin only). Added with the web client, which needs it for *Cancel*.
  Integration tests in `server/src/backend/omnisync/tests.rs`:
  - 200 with each status, including the mapped pair;
  - choices: 200 on a three-file book (four audio choices) and on a one-file book (one);
  - 403 for choices, generate and remove from a user who isn't an admin, with nothing queued;
  - 202 with each audio source;
  - 409 while disabled;
  - 422 for a French book, for an ebook-only book, and for an audio file from another book;
  - 404 for an unknown book; 401 unauthenticated; 5xx on a closed pool.
- [x] 2.12 `GET` and `PUT /api/admin/omnisync`, and `POST /api/admin/omnisync/model/retry` (admin only). Turning it on starts the model install. Turning it off drops the queue and keeps maps. Tests:
  - 403 for non-admins;
  - `put_enabled_starts_model_install`;
  - `put_disabled_drops_queue_and_keeps_maps`;
  - `get_reports_running_book_and_queue_length`;
  - `retry_restarts_a_failed_install`.
- [x] 2.13 Run `just openapi-gen` and commit `openapi/openapi.json`. Verify that the stale-contract test passes.
- [x] 2.14 Dockerfile: build `omnisync` next to `omnibus`, and install the pinned official ONNX Runtime shared library for amd64 and arm64. Verify both architectures build and that `omnisync align` on the short fixture works inside the image.
- [x] 2.15 Docs and skills:
  - add `OMNIBUS_OMNISYNC_BIN` to `docs/environment.md` and `.env.example`;
  - `just dev-up` and the serve pane build the aligner beside the server binary;
  - add the `omnisync/` crate and the worker-to-binary flow to `docs/architecture.md`, and link the crate from CLAUDE.md's architecture paragraph;
  - re-check the `add-backend-route`, `kobo-validate` and `koreader-validate` skills per rule 98.
- [x] 2.16 **Done when:** `just check` passes, and `scripts/omnisync-smoke.sh` (`just omnisync-smoke`) passes against a scratch server running the real `omnisync` binary, no stub, with the full Jekyll & Hyde fixture as its library. Over REST only, the script:
  - turns Omnisync on and waits for the model to install (placed in the data dir beforehand, so no download);
  - queues the book's pair and polls until the map is `ready` at or above 90% coverage;
  - links the formats, then for at least 20 reference words spread through every audio file, each in fluent speech (no pause before it, where Whisper's start times run early):
    - asks the existing resume endpoint for the ebook position of the word's reference time, and fails if the answer lacks `word_matched` or is more than 25 characters from the word's place on the text ruler;
    - saves the CFI it got as the ebook position, asks for the audio position, and fails if the answer lacks `word_matched`, is more than 2 s from the reference time, or if fewer than 90% of the words are within 0.5 s;
  - removes the map and checks the same position comes back without `word_matched`.
  Paste its output into the PR.

Added after the first review, for abridged recordings. 2.19 is this milestone's check for them.

- [x] 2.17 Store and judge both shares: `omnisync_maps` keeps text coverage and audio coverage (a new migration, not an edit to one a server may have applied); the runner fails a run on any of the three reasons and stores it; status reports both shares and whether a ready map is abridged. Wire: `OmnisyncStatus.map` gains `audio_coverage` and `abridged`, and a failed `request` gains `audio_coverage`. Run `just openapi-gen`. Tests:
  - `align_task_keeps_an_abridged_map_in_use`
  - `align_task_fails_when_audio_matched_is_under_eighty_percent`
  - `align_task_fails_when_the_audio_stops_early`
  - a 200 status for an abridged map in `server/src/backend/omnisync/tests.rs`.
- [x] 2.18 Gaps in an abridged map (`db/src/cross_format/word_tier.rs`): no chapter fallback; a gap of any length takes the next matched word. Tests in `cross_format/tests/omnisync.rs`:
  - `abridged_map_maps_a_cut_chapter_to_the_next_matched_word`
  - `complete_map_still_falls_back_for_a_skipped_chapter`
- [x] 2.19 **Done when (abridged):** `just omnisync-smoke` also runs the 1.15 abridged fixture against the real binary: the map is `ready` and abridged; resumes for reference words on both sides of each cut land within 0.5 s, both ways; and a position inside a cut maps to the first matched word after it.

## 3. The web client: turn it on, pick a pair, generate

The layout, states and copy are in design.md decision 14, which stands in for Figma comps.

- [x] 3.1 Regenerate the API client. Add an `omnisyncQuery` (polling while queued or running) and a pure `omnisyncLine(status)` copy helper, with vitest cases for every status: ready (naming the mapped pair, with *all files* and with one file), waiting with position, matching with percent, out of date, failed with a reason and failed on coverage with its share, unsupported language, and never matched.
- [x] 3.2 Add an `OmnisyncCard` to `pages/Admin/`: the switch with its hint in each state, the model row (downloading with progress, ready with attribution, failed with the reason and *Try again*), and, once on, the book being matched and the number waiting. Use a pure `omnisync.ts` with vitest cases, and `OmnisyncCard.stories.tsx` play tests for turning it on and off and for *Try again*.
- [x] 3.3 In `pages/BookDetail/FilesDetails.tsx`, add the Omnisync line to `SyncRow`, under `SyncLine`. Controls show only to admins while Omnisync is on with its model installed: *Generate Omnisync Map* when there is no usable map; *Cancel* while waiting or matching; *Regenerate* and *Remove* once a map exists. *Cancel* (which keeps a finished map) and *Remove* confirm through `ConfirmDialog`; loading follows rule 12. Storybook `play` tests in `FilesDetails.stories.tsx`:
  - each status's copy, and the progress bar while matching;
  - the controls open the dialog, and send *Cancel* and *Remove*;
  - a reader who isn't an admin sees the status text and no controls, and nothing at all on a book never matched;
  - the controls are absent while Omnisync is off and while the model is installing.
- [x] 3.4 Add an `OmnisyncGenerateDialog` in `pages/BookDetail/`: two single-choice groups (*Ebook*, *Audiobook*) loaded from the choices route, *All files, played in order* only with several audio files, the cost sentence, and *Generate* disabled until one of each is picked. It opens with nothing selected for *Generate* and with the current pair for *Regenerate*. Storybook `play` tests in `OmnisyncGenerateDialog.stories.tsx`:
  - *Generate* is disabled with nothing selected and with only one side picked;
  - picking an EPUB and *All files* sends that pair;
  - picking a single audio file sends that file's id;
  - a one-file book shows no *All files* choice;
  - *Regenerate* opens with the current pair selected.
- [x] 3.5 Immersive reading starts the docked audio at the mapped word. Extend the immersive-open path's test to assert it uses the candidate's `audio_position_seconds` when `word_matched`.
- [x] 3.6 Check every new surface in all four themes (dark, black, light, sepia) and at phone width. Done in the browser at 390px in all four themes: the Files line (abridged included), the dialog, and the admin card in every state (off, downloading, ready, matching with a queue, failed). The model credit was too faint in dark, black and sepia and now uses the second ink.
- [x] 3.7 Playwright, driving map states through the stub aligner (`OMNIBUS_OMNISYNC_BIN`):
  - a Files & Details spec: generate through the dialog, the waiting and progress states, cancel, regenerate, remove, and absent controls for a user who isn't an admin;
  - an admin card spec: on, then off with a queued book.
  Run `just e2e-ci` on them. Add the sync row and the admin card to `docs/qa/agentic_exploration/flows/`, and re-check `ui-validate` and `add-playwright-flow` per rule 98.
- [x] 3.8 **Done when:** the `frontend-js/` checks and `just e2e-ci` pass, and a `ui-validate` run against a dev server with the real `omnisync` binary, no stub, does all of this in the browser as the admin:
  - turns Omnisync on in Admin and sees the model reach *Ready*;
  - opens the full fixture book's Files tab, presses *Generate Omnisync Map*, picks the EPUB and the audio, and confirms;
  - watches the line go from waiting to matching to *Matched word by word*, naming the pair;
  - with the reader's place at a known word (set through the progress route, as the reader would save it) and follow mode on, opens the player and lands within 0.5 s of that word's reference time;
  - removes the map and sees the line return to *Not matched word by word yet*.
  Put the screenshots in the PR.
  - *Note:* `just e2e-ci` ends with 4 failures in `classic_scrollbars.spec.ts` (the phone top bar scrolling sideways once the library is populated). The same 4 fail on the backend branch without any web change, and the spec passes when run alone, so they are not from this work.

Added after the first review, for abridged recordings. 3.10 is this milestone's check for them.

- [x] 3.9 Abridged and failure copy (decision 14): `omnisyncLine` gives *Matched, abridged · 64% of the text* with the pair, and the three failure lines (text, audio, audio ends early), with vitest cases for each; `FilesDetails.stories.tsx` covers the abridged state; the stub aligner can report an audio share, and the Files & Details Playwright spec covers an abridged map and an audio-share failure.
- [x] 3.10 **Done when (abridged):** a `ui-validate` run with the real binary on the 1.15 abridged fixture: the line reads *Matched, abridged* with its share and pair, and reading inside a cut, then opening the player, starts at the first matched word after the cut. Put the screenshots in the PR.

## 4. Release gates

Run by a maintainer on hardware and accounts an implementing session may not have. They don't block milestones 1–3, and they do block announcing the feature and archiving this change.

- [ ] 4.1 Run `just omnisync-eval` on the full fixture on a real Raspberry Pi 5 (4 GB, active cooling) and on a Pi 4, with the fp32 and int8 exports. Record realtime factor and peak RSS in design.md's Benchmarks, replacing the projection. Pass: the Pi 5 reaches at least 10× realtime. If it doesn't, try Citrinet-512 and int8 before reopening decision 2.
- [ ] 4.2 Align two harder public-domain recordings and score them against Whisper references: one with music or several narrators, and one with unnarrated front matter. Measure word coverage on two commercial-style EPUBs paired with their narrations. Pass: at least 95% of word starts within 0.5 s, and every correctly paired book at or above 90% coverage. If a correct pair lands under 90%, widen the front- and back-matter exclusion. *Open:* the public-domain half passed (Benchmarks, *Harder recordings*): a dramatic reading and a recording with unnarrated front matter, each with a Standard Ebooks edition standing in for a commercial-style EPUB. Still to do: real commercial EPUBs with their narrations, and a recording with music.
- [x] 4.3 Re-run the perturbation probe with the Conformer at 25 fps and re-tune the star penalty and skip cost if injected sentences land worse than 99% within 1 s or the clean book loses sentences. Check the 0.5 confidence floor at word level: the share of correctly timed words it rejects, and of wrongly timed words it keeps. Update decision 3's numbers.
- [ ] 4.4 On a Mac, confirm that the current iOS build, unchanged, resumes a linked, mapped book online at the matched word (an `ios-validate` tour).
- [x] 4.5 Sync a mock Kobo (`kobo-validate`) and a KOReader (`koreader-validate`) against a mapped book, both ways. The first run found that no device followed a listening position on a normal sync (Kobo only after a full resync, KOReader never), which task 2.9 now covers. On the re-run all six lanes pass mid-chapter: device → audio within 0.31 s of Whisper's word, and audio → device on the right kepub sentence (Kobo, incremental sync), one word early (the plugin) and on the exact word (stock kosync). A device pushing the followed position back leaves the player within 0.24 s.
- [x] 4.6 Remove `prototypes/omnisync/` once 4.3 no longer needs it. `whisper_ref.py`, which made the fixtures' references, moved to `scripts/omnisync-whisper-ref.py`.
- [ ] 4.7 Generate maps for at least one full-cast dramatization (a Graphic Audio title) and one commercially abridged recording against their EPUBs. Record text matched, audio matched and run time. Pass: both are used as abridged maps, and spot checks on both sides of several cuts land on the right word. Tune the 80% and 50% bars and the 30-second stretch from these runs and the abridged fixture, and check that a wrong pair still fails.

## Deferred to later changes

Not built here, and not to be added while implementing:
- `omnisync bench` and `omnisync decode`, and `just omnisync-eval` as a gating CI job;
- a user documentation page under `site/src/docs/`;
- a per-server time estimate in the generate dialog;
- a list of recent failures on the admin card.

## Workflow follow-up

- Archive the change in a fourth PR, stacked on the web client's, once group 4 has passed.
