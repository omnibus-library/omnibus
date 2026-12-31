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

### Requirement: A Kobo reread needs that Kobo's own evidence
For a finished book with no open read, the system SHALL open a reread only on that Kobo's own evidence: its `TimesStartedReading` rising past the count the same Kobo sent before, or a `LastTimeStartedReading` later than the latest finished read's end. Counts SHALL be kept per Kobo. When the same report says `Finished`, the system SHALL record one finished read instead. A reread opened this way SHALL have no reading in it yet.

#### Scenario: Restarting a finished book on the Kobo
- **WHEN** a Kobo reports a higher `TimesStartedReading` than it sent before for a finished book
- **THEN** a new read opens and the status is `rereading`

#### Scenario: Opening a finished book on the Kobo by mistake
- **WHEN** a Kobo opens a reread on a finished book, the reader turns no page, and then marks the book Finished on the web
- **THEN** the book has its one finished read and no other

#### Scenario: Two Kobos count separately
- **WHEN** one Kobo has started a book three times, and a second Kobo that had started it once rereads it offline and syncs `Finished` with a count of two
- **THEN** the book has two finished reads

#### Scenario: A whole reread in one report
- **WHEN** a Kobo sends `Finished` with a count above the one it sent before for a finished book
- **THEN** one finished read is recorded, ending at the Kobo's time, and the status is `finished`

### Requirement: A dated Reading counts only from a Kobo that had the finish
When a Kobo sends neither a count to compare nor `LastTimeStartedReading`, the system SHALL treat a `Reading` dated after the latest finish as a reread only if that Kobo had already been sent the finish. A Kobo that hasn't synced since the finish SHALL open nothing by status.

#### Scenario: Reading on before the Kobo syncs a web finish
- **WHEN** a reader finishes a book on the web, and their Kobo, not yet synced, sends `Reading` dated after the finish
- **THEN** the status stays `finished`

#### Scenario: Reopening a finished book the Kobo was sent
- **WHEN** a Kobo that was sent the finish sends `Reading` dated after it, with no count or start time
- **THEN** a new read opens and the status is `rereading`

### Requirement: A Kobo reading on goes through the common rules
A Kobo's positions and `LeaveContent` sessions SHALL open reads under the `reading-status` rules, as any device's do: on a finished book, five minutes with a move after the finish, or a point gained after it; on a DNF book, five minutes or a point gained.

#### Scenario: A short session that gains a point on a DNF book
- **WHEN** a reader reads a DNF book on their Kobo for two minutes and gains two points, and it syncs
- **THEN** a new read opens and the status is `reading`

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
