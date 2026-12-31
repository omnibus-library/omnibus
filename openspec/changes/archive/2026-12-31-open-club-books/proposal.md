# Proposal

## Why

A TestFlight reader tapped a book on a club's Up next list and nothing happened. The web already opened each book's page from the club, and the iOS app has done so since a later build, but no requirement says a club's books open their pages, so nothing stops a client from dropping it again.

## What Changes

- Every book on a club's page opens its book page when tapped: the current book, each Up next suggestion and each past book, in the page's short lists and in the full lists behind "All".
- On iOS, an Up next row in Edit mode does not open its book, so dragging and deleting stay unambiguous.
- **Unchanged:** Start, Remove and reordering, which stay their own controls beside the book, and every API route and wire type. Android has no club page yet.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `club-books`: adds the requirement that a club's books open their pages.

## Impact

- **Web (`frontend-js/`):** a `ClubBooks` story asserting an Up next book links to its page. No behaviour change.
- **iOS (`omnibus-ios/`):** none. `ClubBooksTab` and `ClubLists` already open the book.
