# shelf-favorites Specification

## Purpose

Lets each reader choose, privately, which shelves appear on the Library page's shelf row, so the row carries the shelves they use rather than every shelf they are allowed to see.

## Requirements

### Requirement: A reader can favorite any shelf they can see
The REST API SHALL let a signed-in reader favorite and unfavorite any shelf they can view: their own shelves, another reader's public shelf, and, for an admin, another account's private shelf. A shelf the reader cannot view SHALL answer as not found. Setting and clearing SHALL be idempotent.

#### Scenario: Favoriting another reader's public shelf
- **WHEN** a reader sends `PUT /api/shelves/{id}/favorite` for another reader's public shelf
- **THEN** the call succeeds and that shelf reads `favorite: true` for the reader

#### Scenario: Admin favorites a private shelf
- **WHEN** an admin favorites another account's private shelf
- **THEN** the call succeeds and the shelf reads `favorite: true` for the admin

#### Scenario: Non-admin targets someone else's private shelf
- **WHEN** a non-admin sends `PUT /api/shelves/{id}/favorite` for another account's private shelf
- **THEN** the API answers 404 and nothing is stored

#### Scenario: Repeating a set or clear
- **WHEN** a reader favorites a shelf already favorited, or unfavorites one that is not
- **THEN** the call succeeds and the favorite state is unchanged

### Requirement: Favorites are private to the reader
A favorite SHALL belong to the reader who set it alone. No response SHALL reveal to a shelf's owner, or to any other reader, who favorited a shelf or how many readers did.

#### Scenario: Owner reads a shelf someone else favorited
- **WHEN** reader B favorites reader A's public shelf and reader A then lists shelves
- **THEN** that shelf reads `favorite: false` for A, and no field names B or counts favorites

### Requirement: Shelf responses carry the asking reader's favorite state
Every shelf returned by `GET /api/shelves` and `GET /api/shelves/{id}` SHALL carry `favorite`, true exactly when the asking reader has favorited that shelf.

#### Scenario: Listing mixes favorited and unfavorited shelves
- **WHEN** a reader who favorited one of their two shelves lists shelves
- **THEN** that shelf reads `favorite: true` and the other `favorite: false`

### Requirement: A favorite outlives lost access but not deletion
A favorite on a shelf the reader can no longer view SHALL be kept but SHALL have no effect while access is lost, and SHALL apply again if access returns. Deleting a shelf SHALL remove every favorite on it.

#### Scenario: Owner makes a favorited shelf private, then public again
- **WHEN** reader B has favorited reader A's public shelf, A makes it private, and later makes it public again
- **THEN** the shelf is absent from B's row while private, and is back on B's row, still favorited, once public

#### Scenario: Owner deletes a favorited shelf
- **WHEN** a favorited shelf is deleted and its owner later creates a shelf with the same name
- **THEN** the new shelf is not favorited by the readers who favorited the old one, unless they favorite it again

### Requirement: New shelves are favorited by default
`POST /api/shelves` SHALL accept an optional `favorite`. When it is omitted or true, the new shelf SHALL be favorited by its creator; when it is false, it SHALL not be.

#### Scenario: Older client omits the field
- **WHEN** a client that predates this change creates a shelf without `favorite`
- **THEN** the shelf is favorited by its creator and appears on their Library row

#### Scenario: Creator opts out
- **WHEN** a shelf is created with `favorite: false`
- **THEN** it is not favorited and does not appear on the creator's Library row

### Requirement: Existing readers keep their own shelves on upgrade
Upgrading to this change SHALL favorite, for every existing reader, each shelf they own, including empty shelves. It SHALL NOT favorite any shelf a reader does not own. A reader created after the upgrade SHALL start with no favorites.

#### Scenario: Upgrade with own, empty and shared shelves
- **WHEN** a reader owning a non-empty shelf and an empty shelf, who can also see another reader's public shelf, upgrades
- **THEN** the non-empty and empty shelves are favorited, and the other reader's shelf is not

#### Scenario: New account after upgrade
- **WHEN** an account is created after the upgrade
- **THEN** it has no favorites and its Library row shows "All Books" alone

### Requirement: The Library row lists only the reader's favorites
On web and iOS, the Library page's shelf row SHALL show "All Books" first, then only the shelves the reader has favorited and can view, in the existing order (the reader's own shelves first, then by shelf position). A favorited shelf SHALL show even when it is empty. A reader with no visible favorites SHALL see "All Books" alone, with no hint.

#### Scenario: Unfavorited shelves are left off
- **WHEN** a reader owns three shelves and has favorited one
- **THEN** the row shows "All Books" and that one shelf only

#### Scenario: Empty favorite still shows
- **WHEN** a reader favorites a shelf with no books
- **THEN** that shelf appears on the row

#### Scenario: No favorites
- **WHEN** a reader with visible shelves has favorited none
- **THEN** the row shows "All Books" alone and no prompt to favorite

### Requirement: Unfavoriting the shelf being viewed returns the web Library to All Books
On web, when the Library page is showing a shelf's books and that shelf stops being a favorite, the page SHALL fall back to "All Books".

#### Scenario: Unfavorite the selected shelf elsewhere
- **WHEN** the Library page is showing shelf X and the reader unfavorites X
- **THEN** the next Library render shows "All Books" selected and the library's books

### Requirement: Favorites are toggled from shelf surfaces
Web and iOS SHALL offer a star toggle, labelled "Favorite" when off and "Favorited" when on, on each shelf card of the "All shelves" page and in the header of a shelf's own page, for every shelf the reader can view. iOS SHALL also offer it in the long-press menu shared by "All shelves" cards and Library row cards. No row entry SHALL carry a visible star.

#### Scenario: Favorite from the All shelves page
- **WHEN** a reader taps the star on an unfavorited shelf card on the "All shelves" page
- **THEN** the star reads "Favorited" and the shelf appears on their Library row

#### Scenario: Unfavorite from a shelf page
- **WHEN** a reader taps "Favorited" in a shelf page's header
- **THEN** it reads "Favorite" and the shelf leaves their Library row

#### Scenario: Unfavorite from the iOS row's long-press menu
- **WHEN** an iOS reader long-presses a card on the Library row and chooses "Favorited"
- **THEN** the menu closes and that card leaves the row

### Requirement: A refused favorite toggle reverts and says why
When the server refuses a favorite toggle on web or iOS, the toggle SHALL return to the state the server holds, and the reader SHALL be told which shelf failed and why, even if that shelf is no longer on screen. Web SHALL say it in a toast and iOS in an alert, which names a shelf deleted or no longer shared as such.

#### Scenario: Server error while unfavoriting on the web
- **WHEN** a web reader unfavorites a shelf and the server answers with an error
- **THEN** the star reads "Favorited" again and a toast names the shelf and the error

#### Scenario: Shelf deleted before an iOS toggle lands
- **WHEN** an iOS reader toggles the star on a shelf that was deleted or unshared meanwhile
- **THEN** the star returns to its stored state and an alert says the shelf was deleted or is no longer shared

### Requirement: The iOS favorite toggle needs a connection
On iOS, the favorite toggle SHALL be disabled while offline, and SHALL NOT queue a change for later. The Library row SHALL keep showing the favorites last read from the server while offline.

#### Scenario: Offline reader opens a shelf's long-press menu
- **WHEN** an iOS reader is offline and long-presses a shelf card
- **THEN** the Favorite item is disabled and the row still shows the last-known favorites

### Requirement: Every shelf-creation path offers Favorite, ticked by default
The web Create Shelf form, the web "Save as shelf" action and the iOS Create Shelf sheet SHALL each carry a Favorite checkbox, ticked by default, whose state is sent as the new shelf's `favorite`.

#### Scenario: Create with the default
- **WHEN** a reader creates a shelf without touching the checkbox
- **THEN** the shelf is favorited and appears on their Library row

#### Scenario: Save a filter as a shelf, unticked
- **WHEN** a reader uses "Save as shelf" and unticks Favorite
- **THEN** the shelf is created, is not favorited, and does not appear on their Library row

### Requirement: Favorites change only the Library row
Favoriting SHALL NOT change Kobo or KOReader sync, the contents or order of the "All shelves" page, search results, or which shelves the library filter offers as clauses.

#### Scenario: Unfavorited shelf still syncs
- **WHEN** a reader unfavorites a shelf that has sync to Kobo turned on
- **THEN** the shelf's books keep syncing to their devices

### Requirement: MCP exposes favorite state and accepts it at creation
The MCP shelf listing SHALL carry each shelf's `favorite` for the signed-in reader, and `create_shelf` SHALL accept an optional `favorite` defaulting to true. No MCP tool SHALL favorite or unfavorite an existing shelf.

#### Scenario: Agent creates a shelf without the parameter
- **WHEN** an agent calls `create_shelf` without `favorite`
- **THEN** the shelf is favorited by the signed-in reader
