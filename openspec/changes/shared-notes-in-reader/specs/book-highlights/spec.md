# Spec Delta

## ADDED Requirements

### Requirement: Other readers' highlights open in the book
Another reader's unlocked highlight on the Highlights tab SHALL offer "Open in book" when its passage is in the book's EPUB. It SHALL open the EPUB reader at that passage, with the highlight marked. Opening it SHALL NOT move the reader's saved position, which moves once they turn a page there, as anywhere in the book. Recolour and delete SHALL stay off other readers' highlights. Binds: web, iOS.

#### Scenario: Opening a clubmate's highlight
- **WHEN** a reader chooses "Open in book" on Jordan's highlight in chapter 28
- **THEN** the EPUB reader opens at Jordan's passage and marks it

#### Scenario: Looking back at a passage
- **WHEN** a reader whose saved position is 60% opens a highlight at 40% and leaves without turning a page
- **THEN** their saved position is still 60%, and highlights between 40% and 60% stay unlocked

#### Scenario: Reading on from a passage
- **WHEN** a reader whose saved position is 60% opens a highlight at 40% and turns the page
- **THEN** their saved position is the page they turned to

#### Scenario: A highlight with no place in the EPUB
- **WHEN** another reader's highlight has no recorded place in the book's EPUB
- **THEN** it offers no "Open in book"
