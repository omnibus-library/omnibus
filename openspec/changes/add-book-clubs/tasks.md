# Tasks

Each numbered group is one branch in the PR stack (`OMNI-3188/book-clubs-1` … `-9`), bottom first. Every group lands its own tests; tests are named `fn_does_x_when_y` and live where `.claude/rules/03-unit-testing.md` puts them.

## 1. Club core: schema, access, membership (server)

- [ ] 1.1 Add migrations for `clubs`, `club_members`, `club_invitations` per rule 06 (next free number, soft-refs, indexes) and the `clubs_enabled` settings key defaulting on; run `UPDATE_MIGRATION_LOCK=1 cargo test -p omnibus-db migration_lock` and verify `migration_lock` passes
- [ ] 1.2 Add `db::clubs` with the access resolver (`Owner|Member|Invitee|Admin|None`) and `ClubError` (`NotFound`, `Forbidden`, `Invalid`, `Disabled`, transparent sqlx); verify `db/src/clubs/tests` covers each role and each variant, including private-club-as-`NotFound` for outsiders
- [ ] 1.3 Implement create, edit (name/description/visibility), browse open clubs, my clubs, join open club, leave (owner refused), remove member, hand over ownership, delete club (cascade + reset club-audience highlights to private); verify one happy test and one per error variant per function in `db/src/clubs/tests`
- [ ] 1.4 Implement invitations: invite (member-only, no duplicates), list mine, accept, decline, invitee preview without chat; verify db tests for each path
- [ ] 1.5 Add `clubs_enabled` getter/setter in `db/src/settings/` and `/api/settings/clubs` (admin only); verify a roundtrip test and a 403 for non-admins
- [ ] 1.6 Add `shared/` wire types and `/api/clubs*` + `/api/club-invitations` handlers with `#[utoipa::path]`, every route returning `clubs_disabled` while off; verify `server/src/backend/clubs/tests` covers 200, 403, 404 (incl. private probe), the disabled answer, and a 5xx on a closed pool
- [ ] 1.7 Run `just openapi-gen`, commit `openapi/openapi.json`, and re-check the `add-backend-route` skill per rule 98; verify the stale-contract test passes and `just lint` is clean

## 2. Club books and progress (server)

- [ ] 2.1 Add migrations for `club_books` (partial unique index for one current book) and `club_suggestions`; update `migrations.lock`; verify a db test that a second current book is refused by the index
- [ ] 2.2 Implement start book (owner/admin, library record required via `resolve_book_id_by_uuid`, removes it from up next), finish book, history; verify db tests for wishlist-only and physical-only books, an unknown uuid, and a member-forbidden case
- [ ] 2.3 Implement up-next: suggest (unique), remove own, owner remove any, owner reorder; verify db tests for each permission branch
- [ ] 2.4 Implement member progress for the current book (furthest floored percent via `reader_position_percent`, finished from `book_read_status`, last-read time, `hide_progress`), bypassing `share_stats` and exposing no other book; verify db tests for audio-ahead-of-ebook, no position → not tracked, share_stats off still visible, hidden → hidden
- [ ] 2.5 Add the REST routes and wire types for books, suggestions, members' progress and the hide switch; run `just openapi-gen`; verify handler tests for 200/403/404 and the contract test

## 3. Club chat and live delivery (server)

- [ ] 3.1 Add the `club_messages` migration with `change_seq`, parent, kind, spoiler, edit/delete stamps; update `migrations.lock`; verify migration_lock and a db insert/read test
- [ ] 3.2 Implement post, reply (one level only), edit own, delete (own, or owner/admin) with placeholder-when-replied, backward paging, and "since `change_seq`"; verify db tests for reply-to-reply refused, non-author edit forbidden, deleted-with-replies placeholder, paging order
- [ ] 3.3 Emit event lines (book started/finished, member joined/left/removed, ownership handed over, club renamed) from the group 1–2 operations in the same transaction; verify a db test per event kind
- [ ] 3.4 Add the in-process broadcast of `(club_id, change_seq)` and `GET /api/clubs/{id}/stream` (SSE, keep-alive 15 s, `X-Accel-Buffering: no`, `Last-Event-ID` replay, per-event access re-check, per-user stream cap, `Lagged` → resend); verify server tests that a post reaches an open stream, a reconnect replays missed rows exactly once, and a removed member's stream goes quiet
- [ ] 3.5 Add message routes and wire types, document the stream as `text/event-stream`, run `just openapi-gen`; verify handler tests and the contract test

## 4. Polls (server)

- [ ] 4.1 Add migrations for `club_polls`, `club_poll_options`, `club_poll_votes`; update `migrations.lock`; verify migration_lock
- [ ] 4.2 Implement poll creation as a message (2–20 options, all text or all library books, single/multiple choice, optional end time), voting (move vote in single choice, withdraw), close by creator/owner/admin, closed computed from `closed_at`/`closes_at`; verify db tests for mixed-kind rejected, vote after end time rejected, member closing another's poll forbidden, book poll close leaving club books untouched
- [ ] 4.3 Stamp `change_seq` on votes and closes so polls update over the stream; add routes and wire types, run `just openapi-gen`; verify a stream test that a vote reaches an open chat and the contract test

## 5. Shared notes (server)

- [ ] 5.1 Add the migration adding `audience`, `audience_club_id`, `book_position_bp` to `annotations` (default private); update `migrations.lock`; verify existing highlights read back private
- [ ] 5.2 Implement the position computation (kobo_position walk to the range end, ceil to basis points; chapter-end then book-end fallbacks; Kobo-only highlights via `annotation_cfis`); verify db tests with a fixture EPUB for an exact in-chapter position, the chapter-end fallback, and the book-end fallback
- [ ] 5.3 Implement setting audience (single and bulk; club must hold the book current or in history; EPUB only; writes never touch `updated_at`) and the offline-sync downgrade to private for non-members; verify db tests for each rejection and for the downgrade
- [ ] 5.4 Implement the one gating function: unlocked notes and locked count for (viewer, book) and (viewer, club), comparing floored reader percent × 100 to `book_position_bp`, finished = 10000, null position unlocks nothing, club notes hidden while `clubs_enabled` is off; verify boundary tests (45% vs 4500/4501 bp), null position, finished, removed member, author-left, clubs off
- [ ] 5.5 Pin device isolation: Kobo `served_kobo_annotations`/`changed_book_uuids`, `downsync`, and KOReader `koreader_annotations_since` never return another user's shared highlight, and an audience change produces no device change; verify tests in `db/src/kobo/` and `db/src/annotations/` and run the `kobo-validate` skill against the branch
- [ ] 5.6 Add `/api/highlights/{id}/audience`, bulk `/api/highlights/audience`, the optional audience on highlight create, `/api/books/{uuid}/shared-notes`, and club notes; run `just openapi-gen`; verify handler tests (200/400/403/404) and the contract test

## 6. Assistant tools (MCP)

- [ ] 6.1 Add `list_clubs`, `get_club`, `read_club_chat`, `read_club_thread`, `book_shared_notes`, `club_shared_notes` and `suggest_club_book` in `mcp/src/tools/`; verify `cargo test -p omnibus-mcp` covers each tool, a private club absent for an outsider, locked notes returned only as a count, and that no tool posts or votes
- [ ] 6.2 Update the MCP server instructions text for the new tools and the site's MCP tool count where it is stated; verify the instructions test and `just site-docs-check`

## 7. Web client

- [ ] 7.1 Regenerate the API client; add the Clubs top-bar link and `/clubs` (my clubs, invitations with accept/decline, browse open, create) hidden on `clubs_disabled`, with loading states from `components/Loading/`; verify Storybook `play` tests for each state and vitest for pure helpers
- [ ] 7.2 Build the club page (current book tinted by its accent, history, up next with owner ordering, members with percent/Finished/not tracked/hidden and last read, owner controls, notes section, join copy stating progress sharing); verify Storybook stories with `play` assertions
- [ ] 7.3 Build the chat (newest at bottom, scroll-up paging, thread side panel, Markdown, spoiler blur, edit/delete, event lines, polls with voting and close) over `EventSource`; verify Storybook stories and vitest for the stream reducer (dedupe by `change_seq`, edits, deletes)
- [ ] 7.4 Add the audience control to `SelectionPopover` (club default during a club read, club picker when several, EPUB only), multi-select sharing in `HighlightsDrawer`/`AnnotationsSheet`, and the shared-notes section with locked count in `HighlightsJournal`; verify Storybook stories
- [ ] 7.5 Add the admin clubs switch to Settings; verify a story asserting the toggle
- [ ] 7.6 Add Playwright flows under `ui_tests/playwright/tests/flows/` (create/invite/accept, start book, chat + thread live between two users, poll, share a note and see it unlock) per rules 04/04d, plus a flow doc under `docs/qa/agentic_exploration/flows/`; verify `just e2e-ci` for the new specs and `just lint-ts`; validate with the `ui-validate` skill

## 8. iOS client

- [ ] 8.1 Mirror the club, message, poll and shared-note wire types in `Models/`; verify codec tests in the `ScanCodecTests` style pinning keys and every enum case
- [ ] 8.2 Add `AppTab.clubs` and the Clubs index (invitations, my clubs, browse, create), hidden on `clubs_disabled`, online-only with the instant offline state from `APIClient`'s backoff; verify unit tests for the view models and the offline path with `--uitest-offline`
- [ ] 8.3 Build the club page, members/progress, up next, owner controls and notes section; verify view-model unit tests
- [ ] 8.4 Build the chat with a line-parsing SSE client over `URLSession.bytes` (bearer header, `Last-Event-ID` reconnect), threads as a pushed screen, spoiler blur, edit/delete, event lines and polls; verify unit tests for the SSE parser and the dedupe/merge reducer
- [ ] 8.5 Add the audience choice to `Reader/AnnotationMenu.swift`, multi-select sharing in the highlights list, shared notes in `BookHighlightsTab.swift`, and audience in `OpKind.highlight`; verify `OfflineSyncTests` covers an offline club highlight syncing shared
- [ ] 8.6 Add DEBUG screen links for the new screens and update the `ios-validate` skill per rule 98; verify `just ios-test`, `just ios-release-guard`, and an `ios-validate` tour of every club screen

## 9. User docs

- [ ] 9.1 Add `site/src/docs/` pages for clubs (joining, invitations, books, progress sharing and hiding, chat, polls) and shared notes (audiences, unlocking, devices), plus an admin note on the switch and SSE behind proxies; add them to `site/docs-nav.json`; verify `just site-docs` and `just site-docs-check`

## 10. Integration

- [ ] 10.1 Run the two-user scenario end to end on web and iOS against one dev server (create, invite, accept, start a book, chat live across clients, poll, share a note and unlock it by reading); verify by `ui-validate` and `ios-validate` screenshots
- [ ] 10.2 Run the rule 99 checklist (`just check`, docs sync, skill freshness, line-count cap); verify every command passes

## Workflow follow-up

- Open each stacked branch's PR with the `open-pr` skill as it becomes code complete; the bottom PR carries `minor version`.
- Archive the change with `/openspec-archive-change` after the stack merges.
