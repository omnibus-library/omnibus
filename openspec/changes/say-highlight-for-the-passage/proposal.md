# Proposal

## Why

The apps call two different things a "note": the words a reader writes on a highlight, and another reader's whole highlight, even when nothing is written on it. The club page's Notes tab lists highlights, most of them with no note. This has to be settled before the EPUB reader marks other readers' highlights (`shared-notes-in-reader`), so the reader, the book page and the club page say the same thing.

## What Changes

- A **highlight** is the marked passage, the reader's own or anyone's. A **note** is the words someone wrote on it, if any.
- On web and iOS, the club page's Notes tab becomes Highlights, with its search, sorting, counts and loading text. The book page's chapter rows, map and locked count follow, as do the messages for leaving a club, removing a member and deleting a club.
- On the web, links to the old Notes tab open Highlights.
- The user docs use the same two words. "Shared notes" is retitled "Shared highlights" at the same address.
- **Unchanged:** the words that already mean what someone wrote (Note, Add note, Edit note, "Passages & notes", "With notes first", "Has a note", a review's private notes, a physical copy's edition note), who sees what and when, and every API route, wire type and MCP tool name. Android has no shared highlights yet.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `shared-notes`: adds the rule for the two words and for old Notes links, and says highlight for the passage. The folder keeps its name.
- `book-highlights`: other readers' highlights, the locked count and the map's avatars say highlight.
- `book-clubs`: what a member shared, what an invitee can't see and what the admin switch hides are highlights.

## Impact

- **Web (`frontend-js/`):** `pages/Club/` and `pages/BookDetail/`, their stories, and the club page object and spec in `ui_tests/playwright/`.
- **iOS (`omnibus-ios/`):** `Features/Clubs/` and `Features/BookDetail/`, and their unit tests.
- **Docs:** `site/src/docs/`, `docs/ios.md` and the QA flows.
- **No change** to the server, `openapi/openapi.json`, the MCP tools or Android.
- Tracked by #3395.
