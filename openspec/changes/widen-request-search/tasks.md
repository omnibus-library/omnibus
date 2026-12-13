# Tasks

## 1. The query ladder

- [x] 1.1 Add `db/src/requests/search/queries.rs` with `search_queries(title, author)` building the six steps (full, short, tail, no punctuation, numeral swap, short or full title + last name), skipping empty, repeated and under-four-character short/tail queries. Verify with unit tests in `db/src/requests/search/queries/tests.rs`:
  - `search_queries_asks_the_full_then_the_short_title_when_the_title_has_a_subtitle`
  - `search_queries_asks_a_plain_title_and_then_the_title_with_the_last_name`
  - `search_queries_skips_a_tail_shorter_than_four_characters`
  - `search_queries_keeps_a_hyphenated_word_whole`
  - `search_queries_drops_bracketed_parts_and_punctuation`
  - `search_queries_swaps_roman_numerals_for_arabic_but_leaves_i_alone`
  - `search_queries_uses_the_last_name_without_credentials`
  - `search_queries_skips_the_author_step_for_a_book_with_no_author`
  - `search_queries_never_repeats_a_query_ignoring_case`
  - `search_queries_leaves_a_numeral_joined_by_a_hyphen_alone` and `search_queries_swaps_a_numeral_beside_a_colon_or_a_bracket`
  - `search_queries_drops_dotted_and_mixed_case_credentials` and `search_queries_drops_stacked_degrees_and_generational_suffixes`
  - `search_queries_keeps_a_surname_written_in_capitals` and `search_queries_keeps_a_surname_that_spells_a_credential_in_another_case`
  - `search_queries_leaves_a_numeral_joined_by_a_dot_or_a_slash_alone`
  - `search_queries_keeps_an_unspaced_en_dash_range_whole` and `search_queries_cuts_at_an_unspaced_em_dash`
  - `search_queries_keeps_combining_marks_when_dropping_punctuation`
  - the `short_title` tests
- [x] 1.2 Keep a release in `rank.rs` when its title matches the full or the short title (the `short_title` split shared with `search_queries`); its score and the best-match badge stay on the full title. Verify with unit tests in `db/src/requests/rank/tests.rs`:
  - `keeps_a_release_that_matches_only_the_short_title`
  - `keeps_but_never_badges_a_sibling_book_that_shares_the_short_title`
  - `drops_a_release_that_matches_neither_the_full_nor_the_short_title`
  - `drops_a_release_matching_the_short_title_that_never_names_the_author`
  - `ignores_a_short_title_under_four_characters`

## 2. Running the ladder

- [x] 2.1 Rework `attempt` in `db/src/requests/search.rs`: ask each query in turn, merge by `guid`, re-rank the merged set against the full title and author after each query, and stop at the first best match. Verify with wiremock tests in `db/src/requests/search/tests/ladder.rs` that match on the `query` parameter:
  - `run_search_reaches_choose_when_only_the_short_title_finds_the_release`
  - `run_search_asks_one_query_when_the_full_title_finds_the_best_match`, with the mock's `expect(1)`
  - `run_search_offers_a_release_two_queries_returned_once`
  - `run_search_never_badges_a_sibling_book_found_by_the_short_title`
  - `run_search_searches_the_audiobook_category_with_the_same_queries`
  - `run_search_keeps_asking_for_other_versions_when_the_best_match_was_given_up`
  - `run_search_says_every_version_was_given_up_when_only_a_given_up_version_comes_back`
  - `run_search_asks_no_further_query_once_the_request_is_cancelled`
- [x] 2.2 Keep the ebook conversion check to one probe per attempt, asked only once a result names a convertible format. Verify the existing `offers_an_azw3_version_when_ebook_convert_runs` and `drops_an_azw3_version_when_ebook_convert_does_not_run` still pass, and `run_search_probes_the_converter_once_however_many_queries_name_a_convertible_format` counts the runs of a stub converter.
- [x] 2.3 Handle a failing query: with a kept result already found, stop and finish at choosing; with none, go through `search_error` as today. Verify with:
  - `run_search_reaches_choose_when_prowlarr_fails_after_a_kept_result`, whose only kept release matches the short title
  - `run_search_gets_stuck_search_failed_when_prowlarr_fails_after_only_dropped_results`
  - the existing retry and `search_failed` tests, unchanged and still passing
- [x] 2.4 Log each query at info with the request id, query, result count and kept count. A query that fails is logged with the error. Verify by reading the lines in `docker logs` / the dev server output during 4.3.

## 3. The not-found detail

- [x] 3.1 Add `Prowlarr::indexers()` for `GET /api/v1/indexer` (`id`, `name`, `enable`). Verify with a wiremock test in the Prowlarr client's tests: `indexers_reads_each_indexers_id_name_and_whether_it_is_enabled`. Every call, `indexerstatus` and `indexer` included, answers rate limited without a request while Prowlarr is cooling down after a 429 (`indexers_answers_rate_limited_and_makes_no_call_while_cooling_down`), except the connection test, which still calls Prowlarr (`still_calls_prowlarr_while_cooling_down_after_a_429`).
- [x] 3.2 Make `not_found_detail` list every query asked (each cut at 80 characters), and make `failing_indexers` say `N of M indexers off (Name until …)`. It falls back to ids when the list can't be read, and to nothing when the status can't. Update `gets_stuck_not_found_with_the_failing_indexers_when_no_result_survives` and `says_nothing_came_back_when_no_indexer_is_failing` to the new wording. Verify with new tests:
  - `run_search_names_the_indexers_that_are_off_out_of_the_enabled_ones`
  - `run_search_lists_every_query_it_asked_when_nothing_is_found`
  - `run_search_cuts_a_long_query_short_in_the_detail`
  - `run_search_names_indexers_by_id_when_the_indexer_list_cannot_be_read`
  - `run_search_leaves_out_an_indexer_missing_from_the_list` and `run_search_leaves_out_an_indexer_that_is_switched_off_in_prowlarr`

## 4. Docs and checks

- [x] 4.1 In `site/src/docs/book-requests.html`, say that Looking tries the title a few ways (short title, last name) and that Couldn't find it lists what was searched. Verify `just site-docs-check` passes.
- [ ] 4.2 Run `just lint` and `cargo nextest run -p omnibus-db requests::` and verify both pass.
- [ ] 4.3 Bring up `just dev-up` with `OMNIBUS_BOOK_REQUESTS=1` and `just mock-requests --local`. Request a book with a subtitle and verify that it reaches Choose a version and that the server log shows one line per query. Then put the mock in `empty` mode, request again, and verify the stuck detail lists each query.

## Workflow follow-up

- Implementation lands as one PR, before the `cancel-stuck-requests` implementation.
- After deploying, press Try again on the prod "Moms on Call" ebook request and confirm it reaches Choose a version with MyAnonamouse's "Moms on Call: Toddler Book" listed.
- Archive the change once the implementation PR merges.
