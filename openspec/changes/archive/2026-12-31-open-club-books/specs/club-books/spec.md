# Spec Delta

## ADDED Requirements

### Requirement: A club's books open their pages
Tapping any book a club's page shows SHALL open that book's page: the current book, each up-next suggestion and each past book, including in the full lists behind All. Start, Remove and reordering SHALL stay separate controls beside the book, so tapping them never opens it. Binds: web, iOS.

#### Scenario: Opening a suggested book
- **WHEN** a member taps a book on the club's up-next list
- **THEN** that book's page opens

#### Scenario: Starting a suggested book
- **WHEN** the owner taps Start beside a suggestion
- **THEN** the book becomes the current book and its page does not open

### Requirement: Editing up next does not open its books
While the owner is editing the full up-next list, tapping a row SHALL NOT open its book. Binds: iOS.

#### Scenario: Tapping a row in Edit mode
- **WHEN** the owner taps an up-next row while editing the list
- **THEN** the book's page does not open
