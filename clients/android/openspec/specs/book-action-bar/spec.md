# book-action-bar Specification

## Purpose

Describes the book page's action bar: the main button that reads or listens, the round buttons beside it, and the glyph and spoken label of each, so a reader can tell the buttons apart.

## Requirements

### Requirement: Round buttons
When the main button reads or listens to a book that has both an ebook and an audiobook, the bar MUST show two round buttons, 52 dp across, after the main button: first Listen when the main button reads, or Read when it listens, then Read along. A book with only one of the two MUST show no round buttons.

#### Scenario: Reading a book with both
- **WHEN** the main button reads a book that has an ebook and an audiobook
- **THEN** the bar shows the main button, Listen and Read along, in that order

#### Scenario: Listening to a book with both
- **WHEN** the main button listens to a book that has an ebook and an audiobook
- **THEN** the bar shows the main button, Read and Read along, in that order

#### Scenario: A book with one format
- **WHEN** the book has only an ebook, or only an audiobook
- **THEN** the bar shows no round buttons

### Requirement: Main button glyph
The main button MUST show the open book while it reads and the headphones while it listens.

#### Scenario: Continue reading
- **WHEN** the main button reads
- **THEN** the open book shows beside the label

#### Scenario: Continue listening
- **WHEN** the main button listens
- **THEN** the headphones show beside the label

### Requirement: Listen button
Listen MUST show the headphones, and a screen reader MUST call it "Listen". When the audiobook can't be opened offline, Listen MUST be dimmed, do nothing on a tap, and be called "Listen. The audiobook needs a connection."

#### Scenario: Listen shows headphones
- **WHEN** the main button reads
- **THEN** the Listen button shows the headphones

#### Scenario: Offline
- **WHEN** the audiobook can't be opened offline
- **THEN** Listen is dimmed, a tap does nothing, and a screen reader calls it "Listen. The audiobook needs a connection."

### Requirement: Read button
Read MUST show the open book, and a screen reader MUST call it "Read".

#### Scenario: Listening
- **WHEN** the main button listens
- **THEN** Read shows the open book and a screen reader calls it "Read"

### Requirement: Read along button
Read along MUST show the open book with a small headphones badge in its bottom-trailing corner, the badge sitting in a circular cut-out through the book so the button's fill shows around it. A screen reader MUST call it "Read along". A tap MUST start the audiobook and open the reader; when the audiobook can't be opened offline it MUST open the reader only.

#### Scenario: Called Read along
- **WHEN** a screen reader reaches the button
- **THEN** it says "Read along", as a button

#### Scenario: Glyph
- **WHEN** the bar shows Read along, whether the main button reads or listens
- **THEN** the button shows the book with a headphones badge

#### Scenario: Tap
- **WHEN** the reader taps Read along
- **THEN** the audiobook loads, then the reader opens

#### Scenario: Offline tap
- **WHEN** the reader taps Read along and the audiobook can't be opened offline
- **THEN** the reader opens and no audio loads
