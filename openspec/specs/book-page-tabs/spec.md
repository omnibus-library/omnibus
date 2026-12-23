# book-page-tabs Specification

## Purpose

Sets the book page's tabs on every client: how many there are, their order and labels, and which tab holds the household journal and which holds the reader's highlights.

## Requirements

### Requirement: The book page has four tabs in a fixed order
The book page SHALL have exactly four tabs, in this order: overview, reviews and journal, highlights, files and details. On a wide web layout they SHALL read "Overview", "Reviews & Journal", "Highlights" and "Files & Details". On the web at 720px and under, and on iOS and Android, they SHALL read "Overview", "Reviews", "Highlights" and "Files". Binds: web, iOS, Android.

#### Scenario: Wide web tab strip
- **WHEN** a reader opens a book in a 1440-pixel-wide browser
- **THEN** the tab strip reads Overview, Reviews & Journal, Highlights, Files & Details

#### Scenario: Phone tab strip fits
- **WHEN** the web book page is 390 pixels wide
- **THEN** the strip reads Overview, Reviews, Highlights, Files and does not scroll sideways

#### Scenario: Native labels
- **WHEN** a reader opens a book on iOS or Android
- **THEN** the tabs read Overview, Reviews, Highlights, Files

### Requirement: The web reviews tab keeps its full accessible name
On the web the reviews tab SHALL be announced to assistive technology as "Reviews & Journal" at every width, including when only "Reviews" is shown. Binds: web.

#### Scenario: Screen reader on a phone
- **WHEN** a screen reader reaches the reviews tab on a 390-pixel-wide web page
- **THEN** it announces "Reviews & Journal"

### Requirement: The journal lives in the reviews tab
The household journal SHALL appear in the reviews tab and SHALL NOT appear in the highlights tab. Binds: web, iOS, Android.

#### Scenario: Opening the highlights tab
- **WHEN** a reader opens the highlights tab of a book that has journal entries
- **THEN** no journal entry and no "New entry" action appear there

#### Scenario: Opening the reviews tab
- **WHEN** a reader opens the reviews tab of the same book
- **THEN** its journal entries and the "New entry" action appear there

### Requirement: The highlights tab holds no journal
The highlights tab SHALL hold no journal content, SHALL span the full width of the tab's panel, and when the reader has no highlights SHALL show an empty state about highlights, not about the journal. Binds: web, iOS, Android.

#### Scenario: A book with journal entries but no highlights
- **WHEN** a reader opens the highlights tab of a book that has journal entries but no highlights
- **THEN** the tab says there are no highlights yet and shows no journal entry or journal action

#### Scenario: Highlights on a wide screen
- **WHEN** a reader with highlights opens the tab in a 1440-pixel-wide browser
- **THEN** the highlights span the whole panel, with no journal column beside them
