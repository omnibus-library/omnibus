# Proposal

## Why

Omnibus is built for households, but reading together has no home in it: there is no way for a few readers on one server to share a book, see where each other are, or leave each other notes without spoiling what lies ahead. Every "share" today goes to the whole server, so a small group has nowhere private to gather.

## What Changes

- **Clubs.** Any user can create a club (name, description, open or private). Open clubs can be browsed and joined; private clubs are visible only to members and invitees. Members invite other users, who accept or decline. One owner, who can hand ownership on; server admins hold every owner power. An admin switch turns clubs on or off (on by default) without deleting anything.
- **The club's books.** One current book, a history of finished books, and an up-next list members suggest into and the owner orders. The owner starts and finishes books; there are no deadlines. A club book must already have a library record (a file, a physical copy, or a wishlist entry).
- **Club progress.** Joining a club shares your progress on its book with its members — percent read, finished, not tracked, and when you last read — regardless of the household stats setting.
- **Shared notes.** A highlight can be shared with only you, one or more of your clubs, or everyone on the server: from the EPUB reader's selection menu when it is made, or later from the book page, which also covers highlights synced in from a Kobo or KOReader. Each shared note is hidden from a reader until their own progress passes its stored place in the book. Shared notes appear on the book page and on the club page; they never reach another reader's Kobo or KOReader.
- **Assistant (MCP).** Read tools over clubs, member progress and unlocked notes, with the signed-in reader's exact view. The assistant can also act as a member on the user's behalf: join and leave clubs, answer invitations, suggest up-next books, share the user's highlights, and write a new shared note on a passage it quotes. A note the assistant writes is labelled as written by the assistant.
- **Clients and docs.** Web (a Clubs nav item) and iOS (a Clubs row under You, while in beta) ship together; v1 is not done until both do. Clubs are online-only. User docs cover clubs, shared notes and the admin switch.
- **Deferred.** Club chat and polls are planned as the follow-up changes `add-club-chat` and `add-club-polls`, which build on this one.

## Capabilities

### New Capabilities
- `book-clubs`: a club's identity, visibility, membership, invitations, ownership, moderation powers, deletion, and the admin on/off switch.
- `club-books`: a club's current book, its history, the up-next list, and members' progress on the current book.
- `shared-notes`: who can see a highlight, how its audience is set, when a shared note unlocks for a reader, where shared notes are shown, and their isolation from device sync.

### Modified Capabilities
None — `openspec/specs/` holds no capabilities yet.

## Impact

- **Database:** new migrations for clubs, members, invitations, club books and up-next suggestions; an audience, a stored book position and an assistant-written flag on `annotations`; a settings key for the admin switch.
- **Server:** new `/api/clubs/*` routes; changes to the highlight routes for audience, shared-note reads and quote-anchored notes; device annotation feeds (`db/src/kobo/annotations.rs`, `db/src/annotations/koreader.rs`, `db/src/annotations/downsync.rs`) must stay owner-only. `openapi/openapi.json` regenerates.
- **shared/:** new wire types for clubs and shared notes.
- **mcp/:** new read tools and member-level write tools.
- **frontend-js/:** Clubs pages, the reader's selection popover and highlights list, the book page's Highlights & Journal tab, an admin settings control.
- **omnibus-ios/:** a Clubs row under You, club screens, `AnnotationMenu`, the highlights list, `BookHighlightsTab`, and the offline highlight outbox carrying audience.
- **site/:** new user docs pages and nav entries.
- Tracked by epic #3188 (#3189 server, #3190 MCP, #3191 web, #3192 iOS, #3193 docs).
