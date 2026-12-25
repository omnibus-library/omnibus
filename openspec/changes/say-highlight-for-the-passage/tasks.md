# Tasks

## 1. Web

- [x] 1.1 Reword the club page (`frontend-js/src/pages/Club/`): the Highlights tab, its search, sorting, counts, loading, error and members-only text, Overview's "Latest highlight", and the leave, remove and delete dialogs. Verify with the `Club`, `ClubNotes`, `ClubNotes.map` and `ClubTabs` stories.
- [x] 1.2 Keep `?tab=notes` opening the tab. Verify with the `ALinkToTheOldNotesTabOpensHighlights` story and the `clubTabOf` test in `clubView.test.ts`.
- [x] 1.3 Reword the book page (`frontend-js/src/pages/BookDetail/`): chapter rows, map avatars, the locked count, and its loading and error text. Verify with the `Highlights.clubs` and `Highlights.search` stories.
- [x] 1.4 Update the club page object and `book_clubs.spec.ts` in `ui_tests/playwright/`. Verify with `just e2e-ci tests/flows/book_clubs.spec.ts` and `just lint-ts`.

## 2. iOS

- [x] 2.1 Reword the club page and the Book Map (`omnibus-ios/omnibus/Features/Clubs/` and `Features/BookDetail/`): the tab, search, counts, avatars, confirmations and the offline line. Verify with `NoteAudienceChoiceTests` and `BookMapSharedNotesTests`.
- [x] 2.2 Keep the debug link's `notes` opening the tab. Verify with `clubMayNameTheTabItsPageOpensOn` in `DebugScreenLinkTests`.

## 3. Docs

- [x] 3.1 Retitle `site/src/docs/shared-notes.html` to "Shared highlights" at the same address, and reword every page that says "note" for someone's highlight, keeping heading ids. Verify with `just site-docs-check`.
- [x] 3.2 Reword the club and highlight flows in `docs/qa/agentic_exploration/flows/`, `docs/ios.md` and the `ios-validate` skill. Verify with `just explore-test`.

## 4. Wrap-up

- [ ] 4.1 Change the same words in the shipped club page and book page designs in Core (the omnibus-figma skill: Folding shipped work in). Verify that no frame there says "note" for a highlight.

## Workflow follow-up

- Archive after `exact-shared-note-unlock` and before `shared-notes-in-reader`.
- If `highlights-density-ribbon` is still open when this archives, change its `shared-notes` and `book-highlights` deltas to the new titles and words. If it archived first, redo the requirements both changes modify from its text before archiving this one.
- "A note unlocks once the reader passes it" and "A shared note stores its place in the book" still say "note" for a highlight after all three archive. Reword them once `exact-shared-note-unlock` is archived.
- `account-deletion` also says "shared notes" and is outside this change.
