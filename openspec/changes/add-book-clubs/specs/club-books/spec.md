# Spec Delta

## Purpose

Tracks which book a club is reading, what it has read and what it might read next, and lets members see how far each of them has got in the current book.

## ADDED Requirements

### Requirement: A club reads one current book at a time
A club SHALL have at most one current book. Only the owner or a server admin SHALL set it, and only while the club has no current book. Binds: REST API, web, iOS.

#### Scenario: Starting a book
- **WHEN** the owner starts a book in a club with no current book
- **THEN** that book becomes the club's current book with its start time recorded

#### Scenario: Starting a second book while one is current
- **WHEN** the owner starts a book while the club already has a current book
- **THEN** the request is rejected until the current book is finished

#### Scenario: A member tries to start a book
- **WHEN** a member who is not the owner or an admin starts a book
- **THEN** the request is forbidden

### Requirement: A club book needs a library record
A club's current or suggested book SHALL be a book with a record in the library — a digital file, a physical copy, or a wishlist entry. A book with no record SHALL be refused. Binds: REST API.

#### Scenario: Picking a wishlist-only book
- **WHEN** the owner starts a book that exists only as a wishlist entry
- **THEN** it becomes the current book, and clients show that the library has no file for it

#### Scenario: Picking an unknown book
- **WHEN** a request names a book id the library does not hold
- **THEN** it is rejected as not found

### Requirement: The owner finishes a book into the club's history
Only the owner or a server admin SHALL mark the current book finished. A finished book SHALL move to the club's history with its start and finish times, and the club SHALL have no current book until the next is started. Reading the same book again later SHALL be allowed. Binds: REST API, web, iOS.

#### Scenario: Finishing the current book
- **WHEN** the owner finishes the current book
- **THEN** it appears at the top of the club's history and the club has no current book

### Requirement: Members suggest books for up next
Any member SHALL be able to add a library book to the club's up-next list; a book SHALL appear on the list at most once. A member SHALL be able to remove their own suggestions; the owner or an admin SHALL be able to remove any suggestion and set the list's order. Binds: REST API, web, iOS, MCP.

#### Scenario: Suggesting a book already on the list
- **WHEN** a member suggests a book that is already on the up-next list
- **THEN** the request is rejected and the list is unchanged

#### Scenario: Reordering up next
- **WHEN** the owner moves a suggestion to the top
- **THEN** every member sees the list in the new order

#### Scenario: A member removes someone else's suggestion
- **WHEN** a member who is not the owner or an admin removes another member's suggestion
- **THEN** the request is forbidden

### Requirement: Starting a book takes it off up next
When a book on the up-next list becomes the current book, it SHALL be removed from the list. Binds: REST API.

#### Scenario: Starting a suggested book
- **WHEN** the owner starts a book that is on the up-next list
- **THEN** it is the current book and no longer on the list

### Requirement: Members see each other's progress on the current book
Each member's entry SHALL show, for the club's current book only: their percent read from their furthest format, or "Finished" when they have marked it read, or "not tracked" when no position is known; and when they last read it. This SHALL hold whatever the member's household stats-sharing setting is, and SHALL expose nothing about other books. Binds: REST API, web, iOS, MCP.

#### Scenario: A member reading the audiobook
- **WHEN** a member has listened to 40% of the audiobook and read 25% of the ebook
- **THEN** their entry shows 40%

#### Scenario: A member reading a paper copy
- **WHEN** a member has no stored position for the current book
- **THEN** their entry shows "not tracked" and no last-read time

#### Scenario: Household sharing is off
- **WHEN** a member has turned off household stats sharing
- **THEN** club members still see their progress on the club's current book and nothing else of their reading

### Requirement: A member can hide their progress in a club
Each membership SHALL have a switch that hides the member's progress and last-read time from the rest of that club. Hidden progress SHALL show as hidden, not as "not tracked". Binds: REST API, web, iOS.

#### Scenario: Hiding progress
- **WHEN** a member turns on hide-my-progress in one club
- **THEN** other members of that club see their progress as hidden, while their other clubs are unaffected

### Requirement: The assistant reads club books and can suggest one
The MCP tools SHALL read a club's current book, history, up-next list and members' progress as the signed-in user sees them, and SHALL be able to add a suggestion to the up-next list on the user's behalf. Binds: MCP.

#### Scenario: Assistant suggests a book
- **WHEN** the assistant suggests a library book for a club the user belongs to
- **THEN** it is added to that club's up-next list as the user's suggestion
