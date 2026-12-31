# Proposal

## Why

Clubs keep asking the group small questions — which night, which book next — and a reply thread is a poor way to count answers. Polls let a member ask, everyone answer, and the club see who chose what.

## What Changes

- **Polls in the chat.** Any member posts a poll as a chat message with two or more options, which take a thread like any message.
- **Options and choice.** Options are all text or all library books (shown with cover and title); the creator picks single or multiple choice.
- **Votes.** Named votes that can change or be withdrawn until the poll closes, by its creator, the owner or an admin, or at an optional end time. Closing a book poll never changes the club's books.
- **Assistant (MCP).** Reads polls and results, and votes or starts a poll for the user once they confirm.
- **Clients and docs.** Polls in the chat on web and iOS, shipping together; a docs section on polls.
- Depends on `add-book-clubs` and `add-club-chat`.

## Capabilities

### New Capabilities
- `club-polls`: polls posted in a club's chat — options, choice modes, votes, closing, and the assistant's part.

### Modified Capabilities
None — `club-chat` is not yet archived; this change only adds `club-polls`.

## Impact

- **Database:** migrations for `club_polls`, `club_poll_options`, `club_poll_votes`.
- **Server:** poll and vote routes under `/api/clubs/{id}/polls`; votes and closes stamp `change_seq` so they travel the chat stream. `openapi/openapi.json` regenerates.
- **shared/:** poll wire types.
- **mcp/:** `vote_in_poll`, `start_club_poll`; polls appear inline in the chat read tools.
- **frontend-js/** and **omnibus-ios/:** poll composer, poll card with voters, close control.
- **site/:** a polls section in the chat docs.
