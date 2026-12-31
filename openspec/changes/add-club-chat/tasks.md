# Tasks

Lands after the `add-book-clubs` stack. Each numbered group is one branch, bottom first; every group lands its own tests per `.claude/rules/03-unit-testing.md`.

## 1. Messages and event lines (server)

- [ ] 1.1 Add the `club_messages` migration with `change_seq`, parent, kind, spoiler, `by_assistant`, edit/delete stamps; update `migrations.lock`; verify migration_lock and a db insert/read test
- [ ] 1.2 Implement post, reply (one level only), edit own, delete (own, or owner/admin) with placeholder-when-replied, backward paging, and "since `change_seq`"; verify db tests for reply-to-reply refused, non-author edit forbidden, deleted-with-replies placeholder, paging order
- [ ] 1.3 Emit event lines (book started/finished, member joined/left/removed, ownership handed over, club renamed) from the `add-book-clubs` operations in the same transaction; verify a db test per event kind
- [ ] 1.4 Add message routes and wire types; run `just openapi-gen`; verify handler tests (200/400/403/404, invitee refused) and the contract test

## 2. Live delivery (server)

- [ ] 2.1 Add the in-process broadcast of `(club_id, change_seq)` and `GET /api/clubs/{id}/stream` (SSE, keep-alive 15 s, `X-Accel-Buffering: no`, `Last-Event-ID` replay, per-event access re-check, per-user stream cap, `Lagged` → resend), documented as `text/event-stream`; run `just openapi-gen`; verify server tests that a post reaches an open stream, a reconnect replays missed rows exactly once, and a removed member's stream goes quiet

## 3. Assistant tools (MCP)

- [ ] 3.1 Add `read_club_chat` (paged), `read_club_thread`, and `post_club_message` refusing without `confirm: true`; verify `cargo test -p omnibus-mcp` covers each, the refusal, the label on a posted message, and that no tool edits or deletes
- [ ] 3.2 Update the MCP server instructions text and the site's MCP tool count; verify the instructions test and `just site-docs-check`

## 4. Web client

- [ ] 4.1 Build the chat tab (newest at bottom, scroll-up paging, thread side panel, Markdown, spoiler blur, edit/delete, event lines, "via assistant" mark) over `EventSource`; verify Storybook stories and vitest for the stream reducer (dedupe by `change_seq`, edits, deletes)
- [ ] 4.2 Add a Playwright flow for chat and a thread live between two users per rules 04/04d; verify `just e2e-ci` for the spec and `just lint-ts`; validate with `ui-validate`

## 5. iOS client

- [ ] 5.1 Mirror message and event wire types in `Models/`; verify codec tests pinning keys and every enum case
- [ ] 5.2 Build the chat with a line-parsing SSE client over `URLSession.bytes` (bearer header, `Last-Event-ID` reconnect), threads as a pushed screen, spoiler blur, edit/delete, event lines; verify unit tests for the SSE parser and the dedupe/merge reducer, and an `ios-validate` tour

## 6. Docs and integration

- [ ] 6.1 Add chat docs under `site/src/docs/` and an admin note on SSE behind proxies; verify `just site-docs` and `just site-docs-check`
- [ ] 6.2 Run two users chatting live across web and iOS plus an assistant post; then the rule 99 checklist; verify every command passes
