# Spec Delta

## MODIFIED Requirements

### Requirement: A note unlocks once the reader passes it
Another reader SHALL see a shared note only when their saved position in the book, measured to a hundredth of a percent and rounded down, is at or past the note's stored position, or when they have marked the book read. Their saved position is the latest one saved in each format, and the furthest format counts. A reader whose position is unknown SHALL see no other readers' notes. The author SHALL always see their own. Binds: REST API, web, iOS, MCP.

#### Scenario: Reader behind the note
- **WHEN** a reader at 30% views a book with a shared note stored at 45%
- **THEN** the note's text, passage and author are withheld from them

#### Scenario: Reader past the note
- **WHEN** a reader at 46% views the same book
- **THEN** the note is shown to them

#### Scenario: Reader a few lines past the note
- **WHEN** a reader whose saved position is 45.34% views a book with a shared note stored at 45.31%
- **THEN** the note is shown to them

#### Scenario: Reader a few lines short of the note
- **WHEN** a reader whose saved position is 45.29% views the same book
- **THEN** the note is withheld from them

#### Scenario: Reader who flips back
- **WHEN** a reader who had read to 50% turns back and saves a position at 30%
- **THEN** notes stored past 30% are withheld again, each until the reader's saved position passes it

#### Scenario: Position from a device that reports whole percents
- **WHEN** a reader's only position comes from a Kobo reporting 45%, and a note is stored at 45.31%
- **THEN** the note is withheld until the Kobo reports 46% or another format saves a position past it

#### Scenario: Reader with no known position
- **WHEN** a reader with no stored position views a book with shared notes
- **THEN** none of the notes are shown

#### Scenario: Reader who finished the book
- **WHEN** a reader who has marked the book read views it
- **THEN** every note shared with them is shown
