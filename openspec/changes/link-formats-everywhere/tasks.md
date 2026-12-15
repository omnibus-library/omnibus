# Tasks

Each group is one PR. Groups 2, 3 and 4 don't depend on each other. "The case table" is the one in design.md.

## 1. Server: confirming again keeps the follow setting

- [ ] 1.1 In `confirm_link` (`db/src/cross_format/link.rs`), drop `follow = 1` from the `ON CONFLICT` branch, keep it on insert, and replace the comment above the query. Verify with `cargo test -p omnibus-db`: new `confirm_link_keeps_follow_off_when_the_reader_turned_it_off` (same files, and stale files) and `confirm_link_turns_follow_on_after_an_unlink` in `db/src/cross_format/tests/links.rs`; `reconfirm_keeps_follow_and_clears_anchors_only_when_the_audio_set_changed` still passes.
- [ ] 1.2 Say so in the doc comment of `post_cross_format_link` (`server/src/backend/cross_format.rs`): the first link turns following on, confirming again leaves it. Run `just openapi-gen` and verify with `cargo test -p omnibus`: `spec_matches_committed_openapi_json`.

## 2. Android: link, check and unlink from the Files tab

- [ ] 2.1 Add `FormatLinkRepository` in `data/audiobook/formatlink/`: read the alignment; confirm, unlink and set follow. Typed errors, no retry, on the application scope. Bind it in the domain's Hilt module. Verify with `./gradlew test`, `DefaultFormatLinkRepositoryTest`: the response decodes, including an unknown mode and confidence; each write sends the right method, path and body; 404, 409, 5xx, no answer and no server each map to their own error; no request is retried.
- [ ] 2.2 Add the pure preview builder in `feature/bookdetail/files/link/`. Verify with `./gradlew test`, `LinkPreviewTest`: every row of the case table.
- [ ] 2.3 Add the link row as a `BookDetailSection`, for a book with an EPUB and an audiobook. In `slots/FilesSections.kt`, replace the reserved place above the Request slots with one below them. Verify with `./gradlew test`, `LinkRowStateTest` (linked, stale, not linked, loading, failed and offline map to the three texts; a PDF and audiobook gets no row), and with a Compose test that the row sits between the Request slots and Details.
- [ ] 2.4 Add the ViewModel: load and retry, the choice, confirm, unlink, follow, offline. Verify with `./gradlew test`, `LinkSheetViewModelTest`: one save at a time; a failed confirm keeps the choice and the reason; a failed follow falls back with its reason; offline disables every write and coming back enables them with the choice kept; one audio file confirms as `sequence`; a missing saved narration selects the first file; a successful write refreshes the row.
- [ ] 2.5 Build the sheet to the approved frames: lanes, legend, choice, note, actions, the follow switch and the unlink question, with a centred dialog from 600dp. Verify with a Compose test, `LinkSheetContentTest`: the lanes read as one TalkBack item with every value; Unlink asks and says how many sync points go, or leaves that out at zero; "Keep linked" returns; a stale link has no follow switch.
- [ ] 2.6 Guard closing: ask before dropping a changed choice, close at once when unchanged, stay open while saving. Verify with `LinkSheetContentTest`: swipe, scrim, Back and ✕ each behave so.
- [ ] 2.7 Add screenshot tests for each approved Android frame in light and dark, recorded with `./gradlew updateDebugScreenshotTestDefaultTestSuite`. Verify that `./gradlew testDebugScreenshotTestDefaultTestSuite` and `./gradlew lint` pass and that the references match the Figma frames linked in design.md.
- [ ] 2.8 On an emulator against a dev server, link, change the narration, turn following off, confirm again and unlink a book with two audio files. Verify that the web sync row shows the same state after each step, and that following stays off after confirming again (needs 1.1).
- [ ] 2.9 In `site/src/docs/ebook-and-audiobook.html`, add linking, following and unlinking on Android. Verify with `just site-docs-check`.

## 3. Web: the Position sync dialog (closes #3147)

- [ ] 3.1 In `frontend-js/src/api/reading.ts`, have `toAlignment` keep each file's label and chapter starts, the link's mode, primary file and sync-point count, the match and the audio mark count; add `confirmLink` and `unlink`. Verify with `pnpm test` in `frontend-js/`: the mapper and both calls.
- [ ] 3.2 Add the pure preview builder beside `SyncLine.tsx`, reusing `linkedAudioAt`'s maths where it overlaps. Verify with `pnpm test`, `linkPreview.test.ts`: every row of the case table.
- [ ] 3.3 Add `LinkDialog.tsx` on `ConfirmModal`, to the approved frame, with the `Loading` line while it loads, a retry on failure, and the unlink question in place of the body. Use the test ids the parked Playwright component expects (`alignment-modal`, `alignment-lanes`, `alignment-choice`, `alignment-confirm`, `alignment-unlink`, `alignment-cancel`). Read DESIGN.md first. Verify with Storybook stories whose `play` asserts them: not linked; saving; linked; stale; three files in sequence; a narration chosen (estimate note); no places; load failure and retry; confirm failure; unlink with and without sync points; unlink failure. At 390px wide nothing scrolls sideways.
- [ ] 3.4 Add the "Link formats", "Manage link" and "Review link" button to `SyncLine.tsx` (`sync-link-open` when not linked, `sync-link-manage` otherwise). Drop the one-file "press Synced here" hint. Refetch the alignment after every write. Verify with stories for each state in `FilesDetails.stories.tsx`, including no button while loading or after a failed load.
- [ ] 3.5 Unpark the "linking" tests in `ui_tests/playwright/tests/flows/cross_format_link.spec.ts`, update them and `AlignmentModalComponent.ts` to the new copy, and add the unlink question. Correct `docs/qa/agentic_exploration/flows/merging_books.md`, which calls **Link Formats** a merge of two books; it links the formats of one. Re-check the `add-playwright-flow` and `ui-validate` skills. Verify with `just e2e-ci tests/flows/cross_format_link.spec.ts` and `just lint-ts`.
- [ ] 3.6 In `site/src/docs/ebook-and-audiobook.html`, replace the steps that send web readers to the iPhone app with the dialog: linking several files, re-linking after a change, unlinking. Verify with `just site-docs-check`.
- [ ] 3.7 Run `/ui-validate` on a two-format book, light and dark, at 1440 and 390 wide. Verify against the Figma frames [Sync Row · each state](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=129-645) and [Linked · several files](https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=129-667).

## 4. iOS: make the sheet match the spec (needs a Mac)

- [ ] 4.1 Move the preview maths out of `AlignmentSheet.swift` into a pure builder that takes the choice on screen. Verify with `just ios-test`, `CrossFormatTests`: every row of the case table. The unsaved-choice, sync-points and missing-narration rows fail against today's logic first.
- [ ] 4.2 Draw from it: a dashed mapped marker in the lane and the legend, file names instead of paths, the linked introduction, the "Nothing to compare yet" line, the offline line, and the lanes as one VoiceOver item. Offer a retry when loading fails, with no confirm button. Verify with `just ios-test` for the copy and label choices.
- [ ] 4.3 Ask before unlinking with the system alert, "Keep linked" and "Unlink", saying how many sync points go. Verify with `just ios-test` for the message at 0, 1 and 3 sync points.
- [ ] 4.4 Run `/ios-validate`. Verify with screenshots of the sheet not linked, linked, with a narration chosen but not saved, stale, offline, and asking to unlink.

## 5. Wrap-up, with the last client to ship

- [ ] 5.1 Check parity: link a three-file book on one client, then open it on the other two. Verify that the choice, note, follow setting and sync-point count agree on all three.
- [ ] 5.2 Fold the approved frames into Core's `Book Details (Web)` and `Book Details (Mobile)` pages, set the proposal page to Shipped, and move Lane Track, Lane Marker, Audio Choice, Narration Row and Link Row into DS · Components (the omnibus-figma skill: Folding shipped work in, then Components on approval). Verify with the skill's page-root sweep, and that no `Local Parts` remain in use.

## Workflow follow-up

- Archive `list-every-file-in-details` before this change; both edit the same Android requirement in `book-files-tab`.
- Archive with `/openspec-archive-change` once groups 1 to 5 have merged.
