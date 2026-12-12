# Proposal

## Why

`add-book-clubs` gives a club its books, its members' progress and shared notes, but nowhere to talk. Members fall back to a group text that knows nothing about the book or how far each of them has read. A club needs one running conversation of its own, and a member's assistant should be able to join in.

## What Changes

- **Club chat.** One Slack-style chat per club across all its books: newest at the bottom with older messages on scroll, formatted text with no images, one level of threads, a spoiler blur, and edit and delete.
- **Event lines.** Small lines in the chat when a book is started or finished, a member joins, leaves or is removed, ownership is handed over, or the club is renamed.
- **Live delivery.** New activity reaches an open chat over server-sent events, and a reconnecting client catches up with nothing shown twice.
- **Assistant (MCP).** Reads the chat and threads, and posts a message or reply for the user once they confirm it, labelled as written by their assistant.
- **Clients and docs.** A Chat tab on the club page on web and iOS, shipping together; user docs for chat and an admin note on SSE behind proxies.
- Depends on `add-book-clubs`; `add-club-polls` builds on this change.

## Capabilities

### New Capabilities
- `club-chat`: the club's conversation — messages, threads, spoiler blur, editing and deletion, event lines, live delivery, and the assistant's part in it.

### Modified Capabilities
None — `book-clubs` is not yet archived; this change only adds `club-chat`.

## Impact

- **Database:** a `club_messages` migration with a global `change_seq`.
- **Server:** message routes under `/api/clubs/{id}/messages` and an SSE stream at `/api/clubs/{id}/stream`; the club operations from `add-book-clubs` emit event lines. `openapi/openapi.json` regenerates.
- **shared/:** message and event wire types.
- **mcp/:** `read_club_chat`, `read_club_thread`, `post_club_message`.
- **frontend-js/:** the chat, its thread side panel, and an `EventSource` reducer.
- **omnibus-ios/:** the chat, threads as a pushed screen, and a line-parsing SSE client.
- **site/:** chat docs and the proxy note.
