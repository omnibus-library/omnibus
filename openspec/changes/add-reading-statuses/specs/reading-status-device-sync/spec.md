# Spec Delta

## Purpose

Carries reading statuses between Omnibus and the reader's Kobo and KOReader devices. Each device has its own smaller set of statuses, and its status echoes must never undo a status the reader chose in Omnibus.

## ADDED Requirements

### Requirement: Kobo receives each status in its own vocabulary
On sync, the Kobo SHALL receive `ReadyToRead` for Unread and Want to read, `Reading` for Reading, Rereading and DNF, and `Finished` for Finished. DNF is sent as `Reading` so the device keeps the reader's bookmark.

#### Scenario: Want to read on the Kobo
- **WHEN** a reader marks a book Want to read and their Kobo syncs
- **THEN** the Kobo shows the book as `ReadyToRead`

#### Scenario: DNF on the Kobo
- **WHEN** a reader marks a book DNF and their Kobo syncs
- **THEN** the Kobo shows the book as `Reading` and keeps its bookmark

### Requirement: Only a Kobo's Finished changes a status
When a Kobo sends `Finished`, the system SHALL apply the Finished rule from `reading-status`. A Kobo's `ReadyToRead` or `Reading` SHALL NOT set a status. Position changes the Kobo sends SHALL still open reads under the `reading-status` position rules.

#### Scenario: Kobo echoes Reading for a DNF book
- **WHEN** a Kobo sends `Reading` with an unchanged position for a book that is DNF in Omnibus
- **THEN** the status stays `dnf`

#### Scenario: Kobo echoes ReadyToRead for a Want to read book
- **WHEN** a Kobo sends `ReadyToRead` for a book that is Want to read in Omnibus
- **THEN** the status stays `want_to_read`

#### Scenario: Reading a Want to read book on the Kobo
- **WHEN** a reader starts reading a Want to read book on their Kobo and it syncs
- **THEN** a new read opens and the status is `reading`

#### Scenario: Reading a DNF book on the Kobo
- **WHEN** a reader reads a DNF book for five minutes on their Kobo and it syncs
- **THEN** a new read opens and the status is `reading`

#### Scenario: Finishing on the Kobo
- **WHEN** a Kobo sends `Finished` for a book the reader is Rereading
- **THEN** the open read closes as finished and the status is `finished`

#### Scenario: Marking unread on the Kobo
- **WHEN** a Kobo sends `ReadyToRead` for a book that is Finished in Omnibus
- **THEN** the status stays `finished`

### Requirement: A Kobo reread counts as real reading
For a finished book with no open read, the system SHALL treat either of these as a reread: the Kobo's count of times the book was started going up, or its status changing from `Finished` to `Reading`.

#### Scenario: Restarting a finished book on the Kobo
- **WHEN** a Kobo reports a higher `TimesStartedReading` for a finished book
- **THEN** a new read opens and the status is `rereading`

### Requirement: KOReader receives and sends the statuses
The KOReader plugin SHALL receive:
- no status for Unread and Want to read;
- `reading` for Reading and Rereading;
- `complete` for Finished;
- `abandoned` for DNF.

From KOReader, `reading` SHALL apply the Reading rule, `complete` the Finished rule and `abandoned` the DNF rule. The newer of the two changes wins, as today.

#### Scenario: DNF reaches KOReader
- **WHEN** a reader marks a book DNF and KOReader syncs
- **THEN** KOReader shows the book on hold (`abandoned`)

#### Scenario: Putting a book on hold in KOReader
- **WHEN** a reader sets a book they are Reading to "On hold" in KOReader, and it syncs
- **THEN** the open read closes as DNF and the status is `dnf`

#### Scenario: Reading a Want to read book in KOReader
- **WHEN** a reader starts reading a Want to read book in KOReader and it syncs
- **THEN** a new read opens and the status is `reading`

#### Scenario: Want to read stays off KOReader
- **WHEN** a book is Want to read and KOReader syncs before the reader opens it
- **THEN** KOReader receives no status for it, and the status stays `want_to_read`

### Requirement: A reread from the beginning reaches every device
When the Reread action moves the position to the start, Kobo, KOReader and kosync SHALL receive the start position on their next sync, as with any newer position.

#### Scenario: Reread then sync a Kobo
- **WHEN** a reader confirms Reread from the beginning on the web, then syncs their Kobo
- **THEN** the Kobo opens the book at its start
