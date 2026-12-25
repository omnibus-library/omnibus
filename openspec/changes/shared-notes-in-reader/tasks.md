# Tasks

## 1. Server: highlights up to the screen, and whose highlights show (#3372)

- [x] 1.1 Add optional `through` (CFI) and `file_id` to `GET /api/books/{uuid}/shared-notes`. Gating also unlocks highlights that end at or before `through`, compared to the character, only when `file_id` is left out or is the book's text source, and writes no progress. Verify with `db/src/shared_notes/tests/` tests:
  - `through` past a shared highlight unlocks it
  - one past `through` stays locked and counted, and one ending on its last character unlocks
  - `through` with another file's id is ignored
  - no `reading_progress` row changes

  Also verify with a REST test in `server/src/backend/shared_notes` tests.
- [x] 1.2 Update the `SharedNote.epub_cfi_range` doc in `shared/src/shared_notes.rs`, which now says it is for ordering only, to say it places the highlight in the EPUB reader. Verify by reading the regenerated OpenAPI description.
- [x] 1.3 Add migration `NNNN_users_others_highlights.sql` (rule 06, numbered after `exact-shared-note-unlock`'s), `POST /api/account/others-highlights`, and `UserSummary.others_highlights`, an enum of `none`, `clubs` and `everyone`. Verify with `server/src/backend/account` tests that it defaults to `everyone`, each value persists, `/api/auth/me` returns it, an unknown value gets a 4xx, and an unauthenticated call gets 401.
- [x] 1.4 Run `just openapi-gen` and commit `openapi/openapi.json`. Verify that the OpenAPI staleness test passes.

## 2. Web reader (#3373)

- [x] 2.1 Write `shared-highlights.js` beside the web glue: it drops highlights whose text doesn't match, joins those that overlap, or touch within a paragraph, into lines, draws one neutral dotted line for each in an `omn-shared` layer of its own, never through `rendition.annotations`, and answers a hit test with the line's notes grouped by passage. In the web glue, add `setSharedHighlights`, `clearSharedHighlights`, `openSharedHighlight` and `__omnibusOnSharedHighlightTap`, and send the page's end with each relocate. Verify with `ui_tests/playwright/tests/web_glue/shared_highlights.spec.ts` cases for:
  - partial, nested, touching and separate highlights, and two that meet at a paragraph break
  - passages three words apart, four words apart, and a single word inside a phrase
  - a highlight whose text doesn't match
  - a drag, a double-click and a click that clears a selection, none of which reports a tap on the mark
  - a mark on exactly the reader's own highlighted range, where opening and closing the list, and recolouring or deleting the highlight, leave the other in place
- [x] 2.2 Add a `useSharedHighlights` hook in `pages/Reader/`. It fetches on open and when the screen end passes the furthest fetched `through`, sends `file_id`, keeps the CFI, makes no request when the reader chose "None", keeps only club highlights for "Book clubs", and stays silent on failure. Verify with a vitest unit test of the fetch policy and the filter and a `Reader.sharing.stories.tsx` story asserting the page renders before shared highlights arrive.
- [x] 2.3 Add `SharedHighlightsPopover`. It lists the line's notes by passage, each with its author, its clubs or "Everyone", and the assistant mark. The line of names comes next, then the reader's own note. It scrolls when it is too tall and docks at the foot below 720 px, and the glue tints the whole line while it is open. Verify with Storybook `play` tests for one passage, several passages, names only, eight readers with the reader's own note, and the narrow width.
- [x] 2.4 Add the "Others' highlights" choice of None, Book clubs and Everyone: a row in `AaPanel.tsx` and a Reader card in Settings › `PreferencesSection.tsx`, both writing the account setting. Verify with stories asserting each option posts and the marks change to match.
- [x] 2.5 Add Open in book on other readers' highlights in `HighlightCard.tsx` and `pages/Club/ClubNotes.tsx`, with `api/sharedNotes.ts` keeping the anchor. Verify with stories on a clubmate's card on both tabs.
- [x] 2.6 Add a Playwright flow in `ui_tests/playwright/tests/flows/` (rule 04). A second seeded reader shares a highlight. The first reader sees the mark on its page and not before, clicks it, highlights the same words by dragging over it, chooses "None", and opens a friend's highlight from the book page, which saves no position until they turn a page. Verify that it passes under `just e2e-ci`.
- [x] 2.7 Check the change in a browser with `ui-validate` against the comps (On The Page, Partial and Nested Overlap, Several People, Eight Readers, Selecting Over A Mark, None).

## 3. iOS reader (#3374)

- [x] 3.1 Copy `shared-highlights.js` beside the iOS glue, unchanged, with a test that the two files match, and wire it in as on the web, with the dotted line below the solid line that marks the reader's own note. Verify with a `ui_tests/playwright/tests/ios_glue/` spec (rule 04b) for both lines showing on a highlight with a note, two users on the same range not colliding, a tap on a mark reporting its line with the reader's own highlight, and a hold on a mark starting a selection without reporting a tap.
- [x] 3.2 Add the shared highlights fetch in `ReaderView.swift` / `ReaderWebView.swift`, sending the screen end from the relocate payload. `file_id` is left out, since the app only opens the default EPUB. It goes through `APIClient`, never the outbox, never blocks, stores nothing, and doesn't run when the reader chose "None". "Book clubs" keeps only club highlights. Keep the CFI in `SharedNote` decoding. Verify with `omnibusTests` unit tests of the fetch policy, the filter and the decoding.
- [x] 3.3 Make `AnnotationMenu.swift` list the line's notes by passage, then the line of names, in a scroll view. Keep the reader's own note, colours and actions below it, always in view. Verify with an `omnibusTests` model test and an `ios-validate` tour of the tap states from the comps, Eight Readers and Selecting Over A Mark included.
- [x] 3.4 Add the "Others' highlights" choice of None, Book clubs and Everyone in `ReaderSettingsSheet.swift` and in `UserSettingsSection.swift`. Changing it offline fails with the usual message. Verify with `omnibusTests` tests of the setting round-trip.
- [x] 3.5 Add Open in book on other readers' highlights by dropping the own-highlights-only condition in `DetailRead.opensInBook` for EPUB CFIs, on the book page and the club page. Verify with `BookMapSharedNotesTests.swift` and `ClubNotesModelTests.swift` cases, and one asserting that opening at a passage saves no position until a page turns.
- [ ] 3.6 Run `just ios-test` and an `ios-validate` tour of the Direction A frames, both green.

## 4. Docs (#3375)

- [ ] 4.1 Update `site/src/docs/shared-notes.html` to cover the marks on the page, when they appear, what a tap lists, and the three "Others' highlights" options. Add cross-links to `highlights-and-bookmarks.html` and `clubs.html`, and say there that a shared highlight now also shows on readers' pages. Verify with `just site-docs` and `just site-docs-check`.

## 5. Wrap-up

- [ ] 5.1 Fold the chosen Figma design (Feature Proposals › "Others' Highlights in the Reader", Direction A) into Core and Account & Admin, and move its new parts into DS · Components (the omnibus-figma skill: Folding shipped work in, then Components on approval). Verify that the Figma page marks the frames as shipped.
- [ ] 5.2 Run `just lint`, `just test` and the `frontend-js` checks, all green.

## Workflow follow-up

- Build after #3395, which changes "note" to "highlight" in the shipped apps and in the current specs.
- Archive after `exact-shared-note-unlock` and #3395's change, since all three modify `shared-notes`. If #3395 renames "Locked notes show only as a count", "Club note cards keep only the actions that apply" or "Shared notes have no replies and stay out of the reader", use the new titles in this change's delta.
