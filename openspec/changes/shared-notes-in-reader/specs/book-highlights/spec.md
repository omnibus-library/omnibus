# Spec Delta

## ADDED Requirements

### Requirement: Other readers' notes open in the book
Another reader's unlocked note on the Highlights tab SHALL offer "Open in book" when its passage is in the book's EPUB. It SHALL open the EPUB reader at that passage, with the note marked. Recolour and delete SHALL stay off other readers' notes. Binds: web, iOS.

#### Scenario: Opening a clubmate's note
- **WHEN** a reader chooses "Open in book" on Jordan's note in chapter 28
- **THEN** the EPUB reader opens at Jordan's passage and marks it

#### Scenario: A note with no place in the EPUB
- **WHEN** another reader's note has no recorded place in the book's EPUB
- **THEN** it offers no "Open in book"
