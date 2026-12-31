# Tasks

Lands after `add-club-chat`. Each numbered group is one branch, bottom first; every group lands its own tests per `.claude/rules/03-unit-testing.md`.

## 1. Polls (server)

- [ ] 1.1 Add migrations for `club_polls`, `club_poll_options`, `club_poll_votes`; update `migrations.lock`; verify migration_lock
- [ ] 1.2 Implement poll creation as a message (2–20 options, all text or all library books, single/multiple choice, optional end time), voting (move vote in single choice, withdraw), close by creator/owner/admin, closed computed from `closed_at`/`closes_at`; verify db tests for mixed-kind rejected, vote after end time rejected, member closing another's poll forbidden, book poll close leaving club books untouched
- [ ] 1.3 Stamp `change_seq` on votes and closes; add routes and wire types, run `just openapi-gen`; verify a stream test that a vote reaches an open chat, handler tests, and the contract test

## 2. Assistant tools (MCP)

- [ ] 2.1 Include polls inline in `read_club_chat`/`read_club_thread`; add `vote_in_poll` and `start_club_poll`, both refusing without `confirm: true`; verify `cargo test -p omnibus-mcp` covers each, the refusal, and that no tool closes or edits a poll
- [ ] 2.2 Update the MCP server instructions text and the site's MCP tool count; verify the instructions test and `just site-docs-check`

## 3. Clients

- [ ] 3.1 Web: poll composer, poll card with voters by name, vote/withdraw, close control, closed state; verify Storybook stories with `play` assertions and a Playwright flow for a two-user poll
- [ ] 3.2 iOS: mirror poll wire types with codec tests; poll composer and card in the chat; verify view-model unit tests and an `ios-validate` tour

## 4. Docs and integration

- [ ] 4.1 Add a polls section to the chat docs; verify `just site-docs-check`
- [ ] 4.2 Run a two-user poll across web and iOS plus an assistant vote; then the rule 99 checklist; verify every command passes
