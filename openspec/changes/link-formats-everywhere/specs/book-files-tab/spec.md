# Spec Delta

## RENAMED Requirements

- FROM: `### Requirement: [iOS] The link row opens the ebook and audiobook link`
- TO: `### Requirement: [iOS] [Android] The link row opens the ebook and audiobook link`
- FROM: `### Requirement: [Android] The tab holds only the Request slots and Details`
- TO: `### Requirement: [Android] The tab holds the Request slots, the link row and Details`

## ADDED Requirements

### Requirement: [web] The sync row opens the Position sync dialog
On web, the sync row SHALL offer one button that opens the Position sync dialog: "Link formats" when the formats are not linked, "Manage link" when they are, and "Review link" when the link is stale. It SHALL offer none while the link is loading or can't be read.

#### Scenario: Not linked
- **WHEN** a web reader opens the Files tab of a book with an EPUB and audio that are not linked
- **THEN** the sync row says positions aren't synced and offers "Link formats"

#### Scenario: Linked
- **WHEN** the formats are linked
- **THEN** the sync row offers the follow switch and "Manage link"

#### Scenario: Stale link
- **WHEN** the link is stale
- **THEN** the sync row offers "Review link" and no follow switch

#### Scenario: Alignment fails to load
- **WHEN** the alignment read fails
- **THEN** the sync row offers Retry and no button to link

## MODIFIED Requirements

### Requirement: [web] The sync row shows the ebook and audiobook link
On web, when the book holds both an EPUB and audio, the "Files" section SHALL show the link between them, read from `GET /api/books/{uuid}/alignment`: that positions aren't synced, that the audiobook files changed since they were linked and sync is paused, or that they are linked, with a switch to follow the other format. It SHALL always offer an "Immersive" link opening the reader with the audiobook loaded, and SHALL offer Retry when the link can't be read.

#### Scenario: Stale link
- **WHEN** a book's link is stale
- **THEN** the sync row says the audiobook files changed since they were linked and sync is paused

#### Scenario: Alignment fails to load
- **WHEN** the alignment read fails
- **THEN** the sync row says it couldn't load the sync status and offers Retry

### Requirement: [iOS] [Android] The link row opens the ebook and audiobook link
On iOS and Android, when the book's formats can be linked, the tab SHALL show a row reading "Book and audiobook linked" when they are linked, "Check the book and audiobook link" when the files changed since they were linked, and "Link book and audiobook" otherwise, including while the link state is unknown or the device is offline. Tapping it SHALL open the link sheet.

#### Scenario: Offline
- **WHEN** an offline reader opens the Files tab of a book with both formats
- **THEN** the row reads "Link book and audiobook"

#### Scenario: Stale link
- **WHEN** the audiobook's files changed since the reader linked the book
- **THEN** the row reads "Check the book and audiobook link"

#### Scenario: After linking
- **WHEN** a reader confirms the link in the sheet
- **THEN** the row reads "Book and audiobook linked" without the page being reopened

### Requirement: [Android] The tab holds the Request slots, the link row and Details
On Android, the tab SHALL show the "Not in the library" Request slots, then the ebook and audiobook link row when the book's formats can be linked, then "Details", and nothing else: no section of per-format rows, no downloads, and no Export or Delete. When none of these applies, the tab SHALL be blank.

#### Scenario: Book with several files
- **WHEN** an Android reader opens the Files tab of an audiobook made of three files
- **THEN** no section lists formats, and the Details Files row lists all three files

#### Scenario: Ebook and audiobook
- **WHEN** an Android reader opens the Files tab of a book holding an EPUB and an M4B
- **THEN** the link row shows above Details
