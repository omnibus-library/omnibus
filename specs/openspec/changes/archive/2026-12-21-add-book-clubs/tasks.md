# Tasks

Each numbered group is one branch in the PR stack (`OMNI-3188/book-clubs-1` … `-7`), bottom first. Every group lands its own tests; tests are named `fn_does_x_when_y` and live where `.claude/rules/03-unit-testing.md` puts them.

## 1. Club core: schema, access, membership (server)

- [x] 1.1 Add migrations for `clubs`, `club_members`, `club_invitations` per rule 06 (next free number, soft-refs, indexes) and the `clubs_enabled` settings key defaulting on; run `UPDATE_MIGRATION_LOCK=1 cargo test -p omnibus-db migration_lock` and verify `migration_lock` passes
- [x] 1.2 Add `db::clubs` with the access resolver (`Owner|Member|Invitee|Admin|None`) and `ClubError` (`NotFound`, `Forbidden`, `Invalid`, `Disabled`, transparent sqlx); verify `db/src/clubs/tests` covers each role and each variant, including private-club-as-`NotFound` for outsiders
- [x] 1.3 Implement create, edit (name/description/visibility), browse open clubs, my clubs, join open club, leave (owner refused), remove member, hand over ownership, delete club (cascade + reset club-audience highlights to private); verify one happy test and one per error variant per function in `db/src/clubs/tests`
- [x] 1.4 Implement invitations: invite (member-only, no duplicates), list mine, accept, decline, invitee preview without notes; verify db tests for each path
- [x] 1.5 Add `clubs_enabled` getter/setter in `db/src/settings/` and `/api/settings/clubs` (admin only); verify a roundtrip test and a 403 for non-admins
- [x] 1.6 Add `shared/` wire types and `/api/clubs*` + `/api/club-invitations` handlers with `#[utoipa::path]`, every route returning `clubs_disabled` while off; verify `server/src/backend/clubs/tests` covers 200, 403, 404 (incl. private probe), the disabled answer, and a 5xx on a closed pool
- [x] 1.7 Run `just openapi-gen`, commit `openapi/openapi.json`, and re-check the `add-backend-route` skill per rule 98; verify the stale-contract test passes and `just lint` is clean

## 2. Club books and progress (server)

- [x] 2.1 Add migrations for `club_books` (partial unique index for one current book) and `club_suggestions`; update `migrations.lock`; verify a db test that a second current book is refused by the index
- [x] 2.2 Implement start book (owner/admin, library record required via `resolve_book_id_by_uuid`, removes it from up next), finish book, history; verify db tests for wishlist-only and physical-only books, an unknown uuid, and a member-forbidden case
- [x] 2.3 Implement up-next: suggest (unique), remove own, owner remove any, owner reorder; verify db tests for each permission branch
- [x] 2.4 Implement member progress for the current book (furthest floored percent via `reader_position_percent`, finished from `book_read_status`, last-read time), bypassing `share_stats` and exposing no other book; verify db tests for audio-ahead-of-ebook, no position → not tracked, share_stats off still visible
- [x] 2.5 Add the REST routes and wire types for books, suggestions and members' progress; run `just openapi-gen`; verify handler tests for 200/403/404 and the contract test

## 3. Shared notes (server)

- [x] 3.1 Add the migration adding `audience`, `book_position_bp` and `by_assistant` to `annotations` (default private, 0) and the `annotation_clubs` link table holding a club highlight's one or more clubs; update `migrations.lock`; verify existing highlights read back private and not by the assistant
- [x] 3.2 Implement the position computation (kobo_position walk to the range end, ceil to basis points; chapter-end then book-end fallbacks; Kobo-only highlights via `annotation_cfis`); verify db tests with a fixture EPUB for an exact in-chapter position, a Kobo-synced highlight, the chapter-end fallback, and the book-end fallback
- [x] 3.3 Implement setting audience (single and bulk, on any of the author's highlights whatever device made it; club must hold the book current or in history; EPUB only; writes never touch `updated_at`) and the offline-sync downgrade to private for non-members; verify db tests for each rejection, a KOReader-synced highlight shared, and the downgrade
- [x] 3.4 Implement the quote-anchored note: find the quote once in the spine document's visible text, build the range CFI, store with `by_assistant = 1`; verify db tests for a unique match, no match, two matches, and a non-EPUB book
- [x] 3.5 Implement the one gating function: unlocked notes and locked count for (viewer, book) and (viewer, club), comparing floored reader percent × 100 to `book_position_bp`, finished = 10000, null position unlocks nothing, club notes hidden while `clubs_enabled` is off; verify boundary tests (45% vs 4500/4501 bp), null position, finished, removed member, author-left, clubs off
- [x] 3.6 Pin device isolation: Kobo `served_kobo_annotations`/`changed_book_uuids`, `downsync`, and KOReader `koreader_annotations_since` never return another user's shared highlight, and an audience change on a device-made highlight produces no device change; verify tests in `db/src/kobo/` and `db/src/annotations/` and run the `kobo-validate` and `koreader-validate` skills against the branch
- [x] 3.7 Add `/api/highlights/{id}/audience`, bulk `/api/highlights/audience`, the optional audience on highlight create, `/api/books/{uuid}/shared-notes`, `/api/books/{uuid}/notes/quoted`, and club notes, with `by_assistant` on every note payload; run `just openapi-gen`; verify handler tests (200/400/403/404) and the contract test

## 4. Assistant tools (MCP)

- [x] 4.1 Add the read tools `list_clubs`, `get_club`, `book_shared_notes`, `club_shared_notes` in `mcp/src/tools/`; verify `cargo test -p omnibus-mcp` covers each, a private club absent for an outsider, and locked notes returned only as a count
- [x] 4.2 Add the member writes `join_club`, `leave_club`, `answer_club_invitation`, `suggest_club_book`, `remove_club_suggestion`; verify tests for each happy path and a rule the REST route refuses (joining a private club, the owner leaving, withdrawing someone else's suggestion)
- [x] 4.3 Add `share_highlights` and `write_shared_note`, both refusing a non-private audience without `confirm: true`; verify tests for the refusal, a confirmed share, a rejected quote, and that no tool exists for owner or admin powers
- [x] 4.4 Update the MCP server instructions text for the new tools and the confirm rule, and the site's MCP tool count where it is stated; verify the instructions test and `just site-docs-check`

## 5. Web client

- [x] 5.1 Regenerate the API client; add the Clubs top-bar link and `/clubs` (my clubs, invitations with accept/decline, browse open, create) hidden on `clubs_disabled`, with loading states from `components/Loading/`; verify Storybook `play` tests for each state and vitest for pure helpers
- [x] 5.2 Build the club page (stage and tabs Overview / Notes / Books, tinted by the current book's accent; members with percent/Finished/not tracked and last read; history as Past books; up next with owner ordering; owner controls; join copy stating progress sharing); verify Storybook stories with `play` assertions
- [x] 5.3 Add the audience control to `SelectionPopover` (club default during a club read, club picker when several, EPUB only) and multi-select sharing in `HighlightsDrawer`/`AnnotationsSheet`; verify Storybook stories
- [x] 5.4 Moved to `highlights-book-map` (its group 6), which supersedes it, and done by its 6.4: the web book page's select-and-share, shared notes, locked count and "via assistant" mark ship with the Book Map, and the club page's Share highlights opens the book's Highlights tab in select mode.
- [x] 5.5 Add the admin clubs switch to Settings; verify a story asserting the toggle
- [x] 5.6 Add Playwright flows under `ui_tests/playwright/tests/flows/` (create/invite/accept, start book, share a note from the reader and see it unlock; the book-page flow ships with `highlights-book-map`) per rules 04/04d, plus a flow doc under `docs/qa/agentic_exploration/flows/`; verify `just e2e-ci` for the new specs and `just lint-ts`; validate with the `ui-validate` skill

## 6. iOS client

- [x] 6.1 Mirror the club and shared-note wire types in `Models/`; verify codec tests in the `ScanCodecTests` style pinning keys and every enum case
- [x] 6.2 Add the Clubs index under You › Library (a row, not a tab, while clubs are in beta) (invitations, my clubs, browse, create), hidden on `clubs_disabled`, online-only with the instant offline state from `APIClient`'s backoff; verify unit tests for the view models and the offline path with `--uitest-offline`
- [x] 6.3 Build the club page (two-thirds hero, tabs, member lanes, Past books, up next, owner controls, notes); verify view-model unit tests
- [x] 6.4 Add the audience choice to `Reader/AnnotationMenu.swift`, and multi-select sharing, shared notes and the "via assistant" mark to `BookHighlightsTab.swift`; carry audience in `OpKind.highlight`; verify `OfflineSyncTests` covers an offline club highlight syncing shared
- [x] 6.5 Add DEBUG screen links for the new screens and update the `ios-validate` skill per rule 98; verify `just ios-test`, `just ios-release-guard`, and an `ios-validate` tour of every club screen

## 7. User docs

- [x] 7.1 Add `site/src/docs/` pages for clubs (joining, invitations, books, progress sharing) and shared notes (audiences, sharing device highlights from the book page, unlocking, devices, assistant-written notes), plus an admin note on the switch; add them to `site/docs-nav.json`; verify `just site-docs` and `just site-docs-check`

## 8. Integration

- [x] 8.1 Run the two-user scenario end to end on web and iOS against one dev server (create, invite, accept, start a book, share a Kobo highlight from the book page, unlock it by reading, write a note through MCP); verify by `ui-validate` and `ios-validate` screenshots
- [x] 8.2 Run the rule 99 checklist (`just check`, docs sync, skill freshness, line-count cap); verify every command passes

## 9. Club Notes tab on the Book Map

- [x] 9.1 Web: lay the club Notes tab out with the Book Map's map, chapter rows, open rule, By chapter / All with sorts, colour filters, search with marking, and card actions, without the audience tag or select mode; verify vitest for the pure modules and Storybook `play` stories at 1440px and 390px. Now built on the Book Map `highlights-book-map` shipped in `pages/BookDetail/` (`HighlightsBrowse`, `HighlightCard`, `bookMap`, `highlightList`), generalized for other readers' notes, rather than a copy of it
- [x] 9.2 iOS: lay `ClubNotesTab` out the same way in SwiftUI from the Book Map's phone design (map with "Jump to chapter", search with scope and summary, colour filters, By chapter / All with sorts, chapter rows, card menu); verify unit tests for the pure grouping, filtering and map maths, `just ios-test`, and an `ios-validate` tour. Now built on the Book Map `highlights-book-map` shipped in `Features/BookDetail/` (`HighlightsBrowser`, `BookMap`, `HighlightList`, `KeptLineRow`), generalized for other readers' notes, rather than a copy of it
- [x] 9.3 Update the club Notes comps in Figma for both platforms, the shared-notes user docs, and the `ios-validate` skill's identifiers; verify `just site-docs-check`

## Workflow follow-up

- Open each stacked branch's PR with the `open-pr` skill as it becomes code complete; the bottom PR carries `minor version`.
- Archive the change with `/openspec-archive-change` after the stack merges.
- Club chat and polls follow as `add-club-chat` and `add-club-polls`.
