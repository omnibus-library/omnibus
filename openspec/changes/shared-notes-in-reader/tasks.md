# Tasks

## 1. Server: notes up to the screen, and the switch (#3372)

- [ ] 1.1 Add optional `through` (CFI) and `file_id` to `GET /api/books/{uuid}/shared-notes`. Gating takes the larger of the saved reach and `through`'s floored basis points, only when `file_id` is the book's text source, and writes no progress. Verify with `db/src/shared_notes/tests/` tests:
  - `through` past a note unlocks it
  - a note past `through` stays locked and counted
  - `through` with another file's id is ignored
  - no `reading_progress` row changes

  Also verify with a REST test in `server/src/backend/shared_notes` tests.
- [ ] 1.2 Update the `SharedNote.epub_cfi_range` doc in `shared/src/shared_notes.rs`, which now says ordering only, to say it places the note in the reader. Verify by reading the regenerated OpenAPI description.
- [ ] 1.3 Add migration `NNNN_users_show_others_notes.sql` (rule 06, after `exact-shared-note-unlock`'s), `POST /api/account/show-others-notes`, and `UserSummary.show_others_notes`. Verify with `server/src/backend/account` tests: it defaults on, it persists off, `/api/auth/me` returns it, and an unauthenticated call is 401.
- [ ] 1.4 Run `just openapi-gen` and commit `openapi/openapi.json`. Verify that the OpenAPI staleness test passes.

## 2. Web reader (#3373)

- [ ] 2.1 In the web glue, add `setSharedNotes` and `clearSharedNotes`: text-match filter, overlap cut into stretches with the newest colour, dotted `omn-shared` underlines keyed `shared:<n>`, separate from `hl-*`. Add `sharedNotesAt` and `__omnibusOnSharedNoteTap`. Verify with `pages/Reader/epubGlue.test.ts` cases for the cut (partial, nested, same words) and the text-match skip.
- [ ] 2.2 Add a `useSharedNotes` hook in `pages/Reader/`. It fetches on open and when the screen end passes the furthest fetched `through`, sends `file_id`, keeps the CFI, skips when the switch is off, and stays silent on failure. Verify with a vitest unit test of the fetch policy and a `Reader.sharing.stories.tsx` story asserting the page renders before notes arrive.
- [ ] 2.3 Add `SharedNotesPopover`: notes under the tapped word, author, clubs or "Everyone", the assistant mark, the comment, quotes only when passages differ, a tint while open, and docking at the foot below 720 px. Verify with Storybook `play` tests for nested, partial and same-words lists, plus the narrow width.
- [ ] 2.4 Add the switch: an "Others' notes" row in `AaPanel.tsx` and a Reader card in Settings › `PreferencesSection.tsx`, both writing the account setting. Verify with stories asserting the toggle posts and the marks clear.
- [ ] 2.5 Add Open in book on other readers' notes in `HighlightCard.tsx` and `pages/Club/ClubNotes.tsx` (anchor kept in `api/sharedNotes.ts`). Verify with stories on a clubmate's card on both tabs.
- [ ] 2.6 Add a Playwright flow in `ui_tests/playwright/tests/flows/` (rule 04): a second seeded reader shares a note, the first reader sees the mark on its page and not before, clicks it, turns the switch off, and opens a friend's note from the book page. Verify that it passes under `just e2e-ci`.
- [ ] 2.7 Check the change in a browser with `ui-validate` against the comps (On The Page, Partial and Nested Overlap, Several People, Switched Off).

## 3. iOS reader (#3374)

- [ ] 3.1 In the iOS glue, add the same `setSharedNotes`, `clearSharedNotes` and `sharedNotesAt`, plus hiding marks under the reader's commented highlights, keyed apart from `applyHighlights`. Verify with `ui_tests/playwright/tests/ios_glue/` specs (rule 04b) for the cut, the text match, the commented-highlight hiding, and two users on the same range not colliding.
- [ ] 3.2 Add the shared-notes fetch in `ReaderView.swift` / `ReaderWebView.swift`, sending the screen end from the relocate payload and `file_id`. It goes through `APIClient`, never the outbox, never blocks, stores nothing, and is skipped when the switch is off. Keep the CFI in `SharedNote` decoding. Verify with `omnibusTests` unit tests of the fetch policy and the decoding.
- [ ] 3.3 Make `AnnotationMenu.swift` list the notes under the tapped word above the reader's own colours and actions, with quotes only when passages differ. Verify with an `omnibusTests` model test and an `ios-validate` tour of the tap states from the comps.
- [ ] 3.4 Add the switch: an "Others' notes" row in `ReaderSettingsSheet.swift` and in `UserSettingsSection.swift`, with an offline change failing with the usual message. Verify with `omnibusTests` tests of the setting round-trip.
- [ ] 3.5 Add Open in book on other readers' notes: drop the own-notes-only condition in `DetailRead.opensInBook` for EPUB CFIs, on the book page and club Notes cards. Verify with `BookMapSharedNotesTests.swift` and `ClubNotesModelTests.swift` cases.
- [ ] 3.6 Run `just ios-test` and an `ios-validate` tour of the Direction A frames, both green.

## 4. Docs (#3375)

- [ ] 4.1 Update `site/src/docs/shared-notes.html` (notes marked on the page, when they appear, the switch), and `highlights-and-bookmarks.html` and `clubs.html` (cross-links; a shared note now also shows on readers' pages). Verify with `just site-docs` and `just site-docs-check`.

## 5. Wrap-up

- [ ] 5.1 Fold the chosen Figma design (Feature Proposals → "Others' Notes in the Reader", Direction A) into Core and Account & Admin, and move its new parts into DS · Components (the omnibus-figma skill: Folding shipped work in, then Components on approval). Verify that the frames are marked shipped on the Figma page.
- [ ] 5.2 Run `just lint`, `just test` and the `frontend-js` checks, all green.

## Workflow follow-up

- Archive after `exact-shared-note-unlock`, since both modify `shared-notes`.
