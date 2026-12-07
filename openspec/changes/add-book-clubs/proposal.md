# Proposal

## Why

Omnibus is built for households, but reading together has no home in it: there is no way for a few readers on one server to share a book, see where each other are, talk about it, or leave each other notes without spoiling what lies ahead. Every "share" today goes to the whole server, so a small group has nowhere private to gather.

## What Changes

- **Clubs.** Any user can create a club (name, description, open or private). Open clubs can be browsed and joined; private clubs are visible only to members and invitees. Members invite other users, who accept or decline. One owner, who can hand ownership on; server admins hold every owner power. An admin switch turns clubs on or off (on by default) without deleting anything.
- **The club's books.** One current book, a history of finished books, and an up-next list members suggest into and the owner orders. The owner starts and finishes books; there are no deadlines. A club book must already have a library record (a file, a physical copy, or a wishlist entry).
- **Club progress.** Joining a club shares your progress on its book with its members — percent read, finished, not tracked, and when you last read — regardless of the household stats setting, with a per-club switch to hide it.
- **Club chat.** One Slack-style chat per club across all its books: newest at the bottom, one level of threads, formatted text, a spoiler blur, edit and delete, event lines for club happenings, and live delivery over server-sent events.
- **Polls.** Polls are chat messages: text or library-book options, single or multiple choice, named votes that can change until the poll closes by hand or at an optional end time.
- **Shared notes.** A highlight in the EPUB reader can be shared with only you, a club, or everyone on the server. Each shared note is hidden from a reader until their own progress passes its stored place in the book. Shared notes appear on the book page and on the club page; they never reach another reader's Kobo or KOReader.
- **Assistant (MCP).** Read tools over clubs, chat, polls, member progress and unlocked notes, with the signed-in reader's exact view, plus suggesting an up-next book.
- **Clients and docs.** Web (a Clubs nav item) and iOS (a fourth Clubs tab) ship together; v1 is not done until both do. Clubs are online-only. User docs cover clubs, shared notes and the admin switch.

## Capabilities

### New Capabilities
- `book-clubs`: a club's identity, visibility, membership, invitations, ownership, moderation powers, deletion, and the admin on/off switch.
- `club-books`: a club's current book, its history, the up-next list, and members' progress on the current book.
- `club-chat`: the club's conversation — messages, threads, spoiler blur, editing and deletion, event lines, and live delivery.
- `club-polls`: polls posted in a club's chat — options, choice modes, votes, and closing.
- `shared-notes`: who can see a highlight, when a shared note unlocks for a reader, where shared notes are shown, and their isolation from device sync.

### Modified Capabilities
None — `openspec/specs/` holds no capabilities yet.

## Impact

- **Database:** new migrations for clubs, members, invitations, club books, up-next suggestions, messages, polls and votes; an audience and a stored book position on `annotations`; a settings key for the admin switch.
- **Server:** new `/api/clubs/*` routes and an SSE stream; changes to the highlight routes for audience and shared-note reads; device annotation feeds (`db/src/kobo/annotations.rs`, `db/src/annotations/koreader.rs`, `db/src/annotations/downsync.rs`) must stay owner-only. `openapi/openapi.json` regenerates.
- **shared/:** new wire types for clubs, messages, polls and shared notes.
- **mcp/:** new read tools and one write tool.
- **frontend-js/:** Clubs pages, chat, polls, the reader's selection popover and highlights list, the book page's Highlights & Journal tab, an admin settings control.
- **omnibus-ios/:** a fourth tab, club screens, chat, polls, `AnnotationMenu`, the highlights list, `BookHighlightsTab`, and the offline highlight outbox carrying audience.
- **site/:** new user docs pages and nav entries.
- Tracked by epic #3188 (#3189 server, #3190 MCP, #3191 web, #3192 iOS, #3193 docs).
