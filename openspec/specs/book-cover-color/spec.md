# book-cover-color Specification

## Purpose

Each book is drawn in a color taken from the cover it shows, on [web], [iOS] and [Android], so its detail page, plate and series band match its cover art.

## Requirements

### Requirement: A book's color follows the cover it shows
A book's color SHALL be taken from the cover the book currently shows. Whenever that cover changes, the color SHALL change with it the next time the book is loaded.

#### Scenario: Uploading a cover
- **WHEN** a reader uploads a new cover for a book
- **THEN** the book's color is taken from the uploaded cover

#### Scenario: Clearing an uploaded cover
- **WHEN** a reader removes a book's uploaded cover so it shows its original cover again
- **THEN** the book's color is taken from the original cover

#### Scenario: Adding a book with no file
- **WHEN** a book with no file is added with a cover found by a metadata lookup, as a wishlist entry or a physical copy
- **THEN** the book has a color taken from that cover

#### Scenario: Merging books
- **WHEN** a merge gives the kept book the other book's cover
- **THEN** the kept book's color is taken from that cover

### Requirement: A scan fills a missing color
A library scan SHALL give a color to every book that shows a cover but has none, so a book never falls back to a color made up from its title while it shows a cover that has color in it.

#### Scenario: A book with a cover but no color
- **GIVEN** a book that shows a cover with color in it but has no color of its own
- **WHEN** the library is scanned
- **THEN** the book has a color taken from that cover

### Requirement: A rescan keeps an uploaded cover's color
A scan SHALL NOT replace the color of a book that shows an uploaded cover with the color of the cover inside its file.

#### Scenario: Rescanning a book with an uploaded cover
- **GIVEN** a book whose uploaded cover gave it its color
- **WHEN** the book's file changes and the library is scanned
- **THEN** the book's color is still taken from the uploaded cover
