## RENAMED Requirements

- FROM: `### Requirement: [iOS] [Android] The File row names only the primary file`
- TO: `### Requirement: [iOS] [Android] The Files row lists every file`

## ADDED Requirements

### Requirement: [iOS] [Android] A long Files list starts collapsed
On iOS and Android, a Files row for a book with more than four files SHALL show the first four, followed by a "View all <count> files" button that expands the row in place to every file. Expanded, the button SHALL read "Show fewer" and collapse the row again. The row SHALL start collapsed each time the book's page is opened. Copying the value and reading the row with VoiceOver or TalkBack SHALL cover every file, collapsed or not.

#### Scenario: Audiobook in thirteen files
- **WHEN** a reader opens the Files tab of a book holding an EPUB and twelve MP3 parts
- **THEN** the Files row shows four filenames and a "View all 13 files" button

#### Scenario: Expanding and collapsing
- **WHEN** the reader presses "View all 13 files", then "Show fewer"
- **THEN** the row first shows all thirteen filenames with a "Show fewer" button, then shows four again

#### Scenario: Four files or fewer
- **WHEN** a book holds four files
- **THEN** the Files row shows all four and no button

#### Scenario: Reopening the page
- **WHEN** a reader expands the Files row, leaves the book's page, and opens it again
- **THEN** the row is collapsed

#### Scenario: Screen reader on a collapsed row
- **WHEN** VoiceOver or TalkBack reaches a collapsed Files row of a book with thirteen files
- **THEN** it reads all thirteen filenames

## MODIFIED Requirements

### Requirement: [iOS] [Android] The Details list shows only the fields the record holds
On iOS and Android, Details SHALL list, in order, Publisher, Published, Series, Language, ISBN, Added and Files, leaving out every row whose value is missing or blank. ISBN SHALL be the ISBN-13. Each value SHALL be selectable, span at most two lines, and be cut in the middle when it does not fit; in the Files row, that holds for each file's line on its own.

#### Scenario: Missing ISBN
- **WHEN** a book has no ISBN-13
- **THEN** Details has no ISBN row

#### Scenario: Book with no file
- **WHEN** a reader opens the Files tab of a book that has only a physical copy
- **THEN** Details has no Files row

### Requirement: [iOS] [Android] The Files row lists every file
On iOS and Android, the Details "Files" row SHALL list every file the book holds, one per line, each as its filename with its format's extension. Files SHALL be grouped by format, in alphabetical order of format, and keep their part order within a format. Each file SHALL wrap onto at most two lines and be cut in the middle on its own beyond that.

#### Scenario: Ebook and audiobook in one record
- **WHEN** a reader opens the Files tab of a book holding "Piranesi.epub" and "Piranesi.m4b"
- **THEN** the Files row reads "Piranesi.epub" on one line and "Piranesi.m4b" on the next

#### Scenario: Audiobook in several files
- **WHEN** a reader opens the Files tab of an audiobook made of three M4B files
- **THEN** the Files row lists three filenames, one per file, in part order

#### Scenario: Book with one file
- **WHEN** a reader opens the Files tab of a book holding a single EPUB
- **THEN** the Files row shows that EPUB's filename on one line

#### Scenario: Long filename
- **WHEN** one of a book's filenames is too long for one line of the row
- **THEN** that filename wraps onto a second line, and only a name too long for two lines is cut in the middle

### Requirement: [Android] A copied or spoken detail is the whole value
On Android, copying a Details value that was cut in the middle SHALL copy the whole value, and TalkBack SHALL read each row as one item, its label then its whole value. Copying the Files value SHALL copy every filename, one per line. When no row has a value, the "Details" heading SHALL be hidden too.

#### Scenario: Copying a long filename
- **WHEN** an Android reader copies a collapsed Files value with a filename shown cut in the middle
- **THEN** the clipboard holds every filename in full, one per line

#### Scenario: TalkBack on the Files row
- **WHEN** TalkBack reaches the Files row of a book holding an EPUB and an M4B
- **THEN** it reads "Files", then both filenames

### Requirement: [Android] The tab holds only the Request slots and Details
On Android, the tab SHALL show the "Not in the library" Request slots, then "Details", and nothing else: no section of per-format rows, no downloads, and no Export or Delete. When neither section applies, the tab SHALL be blank.

#### Scenario: Book with several files
- **WHEN** an Android reader opens the Files tab of an audiobook made of three files
- **THEN** no section lists formats, and the Details Files row lists all three files
