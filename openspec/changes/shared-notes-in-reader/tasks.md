# Tasks

## 1. Server: notes up to the screen, and the switch (#3372)

- [ ] 1.1 Add optional `through` (CFI) and `file_id` to `GET /api/books/{uuid}/shared-notes`. Gating takes the larger of the saved reach and `through`'s floored basis points, only when `file_id` is the book's text source, and writes no progress. Verify with `db/src/shared_notes/tests/` tests:
  - `through` past a note unlocks it
  - a note past `through` stays locked and counted
  - `through` with another file's id is ignored
  - no `reading_progress` row changes

  Also verify with a REST test in `server/src/backend/shared_notes` tests.
- [ ] 1.2 Update the `SharedNote.epub_cfi_range` doc in `shared/src/shared_notes.rs`, which now says it is for ordering only, to say it places the note in the EPUB reader. Verify by reading the regenerated OpenAPI description.
- [ ] 1.3 Add migration `NNNN_users_show_others_notes.sql` (rule 06, numbered after `exact-shared-note-unlock`'s), `POST /api/account/show-others-notes`, and `UserSummary.show_others_notes`. Verify with `server/src/backend/account` tests that it defaults on, it persists off, `/api/auth/me` returns it, and an unauthenticated call gets 401.
- [ ] 1.4 Run `just openapi-gen` and commit `openapi/openapi.json`. Verify that the OpenAPI staleness test passes.

## 2. Web reader (#3373)

- [ ] 2.1 In the web glue, add `setSharedNotes` and `clearSharedNotes`. They drop notes whose text doesn't match, cut overlaps into stretches coloured by the newest note, and draw dotted `omn-shared` underlines keyed `shared:<n>`, apart from `hl-*`. Add `sharedNotesAt` and `__omnibusOnSharedNoteTap`. Verify with `pages/Reader/epubGlue.test.ts` cases for partial, nested and same-words overlaps, and for skipping a note whose text doesn't match.
- [ ] 2.2 Add a `useSharedNotes` hook in `pages/Reader/`. It fetches on open and when the screen end passes the furthest fetched `through`, sends `file_id`, keeps the CFI, makes no request when the switch is off, and stays silent on failure. Verify with a vitest unit test of the fetch policy and a `Reader.sharing.stories.tsx` story asserting the page renders before notes arrive.
- [ ] 2.3 Add `SharedNotesPopover`. It lists the notes under the tapped word with each note's author, its clubs or "Everyone", the assistant mark and the comment. It quotes passages only when they differ, tints the listed words while open, and docks at the foot below 720 px. Verify with Storybook `play` tests for nested, partial and same-words lists, and for the narrow width.
- [ ] 2.4 Add the switch: an "Others' notes" row in `AaPanel.tsx` and a Reader card in Settings › `PreferencesSection.tsx`, both writing the account setting. Verify with stories asserting the toggle posts and the marks clear.
- [ ] 2.5 Add Open in book on other readers' notes in `HighlightCard.tsx` and `pages/Club/ClubNotes.tsx`, with `api/sharedNotes.ts` keeping the anchor. Verify with stories on a clubmate's card on both tabs.
- [ ] 2.6 Add a Playwright flow in `ui_tests/playwright/tests/flows/` (rule 04). A second seeded reader shares a note. The first reader sees the mark on its page and not before, clicks it, turns the switch off, and opens a friend's note from the book page. Verify that it passes under `just e2e-ci`.
- [ ] 2.7 Check the change in a browser with `ui-validate` against the comps (On The Page, Partial and Nested Overlap, Several People, Switched Off).

## 3. iOS reader (#3374)

- [ ] 3.1 In the iOS glue, add the same `setSharedNotes`, `clearSharedNotes` and `sharedNotesAt`, and hide marks under the reader's commented highlights, keyed apart from `applyHighlights`. Verify with `ui_tests/playwright/tests/ios_glue/` specs (rule 04b) for the cut, the text match, the commented-highlight hiding, and two users on the same range not colliding.
- [ ] 3.2 Add the shared-notes fetch in `ReaderView.swift` / `ReaderWebView.swift`, sending the screen end from the relocate payload and `file_id`. It goes through `APIClient`, never the outbox, never blocks, stores nothing, and doesn't run when the switch is off. Keep the CFI in `SharedNote` decoding. Verify with `omnibusTests` unit tests of the fetch policy and the decoding.
- [ ] 3.3 Make `AnnotationMenu.swift` list the notes under the tapped word above the reader's own colours and actions, quoting passages only when they differ. Verify with an `omnibusTests` model test and an `ios-validate` tour of the tap states from the comps.
- [ ] 3.4 Add the switch: an "Others' notes" row in `ReaderSettingsSheet.swift` and in `UserSettingsSection.swift`. Changing it offline fails with the usual message. Verify with `omnibusTests` tests of the setting round-trip.
- [ ] 3.5 Add Open in book on other readers' notes by dropping the own-notes-only condition in `DetailRead.opensInBook` for EPUB CFIs, on the book page and club Notes cards. Verify with `BookMapSharedNotesTests.swift` and `ClubNotesModelTests.swift` cases.
- [ ] 3.6 Run `just ios-test` and an `ios-validate` tour of the Direction A frames, both green.

## 4. Docs (#3375)

- [ ] 4.1 Update `site/src/docs/shared-notes.html` to cover the marks on the page, when they appear, and the switch. Add cross-links to `highlights-and-bookmarks.html` and `clubs.html`, and say there that a shared note now also shows on readers' pages. Verify with `just site-docs` and `just site-docs-check`.

## 5. Wrap-up

- [ ] 5.1 Fold the chosen Figma design (Feature Proposals › "Others' Notes in the Reader", Direction A) into Core and Account & Admin, and move its new parts into DS · Components (the omnibus-figma skill: Folding shipped work in, then Components on approval). Verify that the Figma page marks the frames as shipped.
- [ ] 5.2 Run `just lint`, `just test` and the `frontend-js` checks, all green.

## Workflow follow-up

- Archive after `exact-shared-note-unlock`, since both modify `shared-notes`.
