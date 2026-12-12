# Spec Delta

## Purpose

Records where each reader is with each book, and every time they have read it: want to read, reading, rereading, finished or did not finish. A book's status is always worked out from that history of reads.

## ADDED Requirements

### Requirement: A book has one of six statuses per reader
Each reader SHALL have one status per book: `unread`, `want_to_read`, `reading`, `rereading`, `finished` or `dnf`. A book the reader has never touched SHALL read as `unread`. Web and iOS SHALL label them Unread, Want to read, Reading, Rereading, Finished and DNF, and SHALL give DNF the accessible name "Did not finish".

#### Scenario: Untouched book
- **WHEN** a reader asks for the status of a book they never marked, opened or synced
- **THEN** the status is `unread`

#### Scenario: Statuses are per reader
- **WHEN** reader A marks a book `want_to_read`
- **THEN** reader B's status for that book is unchanged

#### Scenario: DNF is announced in words
- **WHEN** a screen reader reaches a book whose status is DNF on web or iOS
- **THEN** it announces "Did not finish"

### Requirement: Every read of a book is recorded
The system SHALL keep, for each reader and book, a history of reads. Each read SHALL have a start time, an end time and an outcome: open, finished or DNF. Either time MAY be unknown. A reader SHALL have at most one open read per book. An open read SHALL have no end time and no outcome.

#### Scenario: Reading a book twice
- **WHEN** a reader finishes a book, starts a reread and finishes it again
- **THEN** the book has two finished reads, each with its own start and end times

#### Scenario: Only one read is open
- **WHEN** a book already has an open read and something would open another
- **THEN** no second read is opened and the existing read stays open

### Requirement: The status is worked out from the reads
A book's status SHALL be derived from the reader's reads, in this order:
- a read is open and a finished read exists → `rereading`;
- a read is open → `reading`;
- otherwise the `unread` or `want_to_read` the reader last chose, if they chose one after the latest remaining read closed;
- otherwise the latest read's outcome (`finished` or `dnf`);
- otherwise `unread`.

#### Scenario: Open read after a finish
- **WHEN** a book has one finished read and one open read
- **THEN** its status is `rereading`

#### Scenario: Latest read ended DNF
- **WHEN** a book has no open read and its latest read ended DNF
- **THEN** its status is `dnf`

#### Scenario: Unread chosen after a finish
- **WHEN** a reader marks a finished book `unread`
- **THEN** its status is `unread` and its finished read is kept

### Requirement: Choosing Reading or Rereading opens a read
Choosing `reading` or `rereading` SHALL open a read starting now when none is open, and leave an open read alone. When the book has a finished read, the result SHALL be `rereading` even if `reading` was chosen. Choosing `rereading` on a book with no finished read SHALL be treated as choosing `reading`.

#### Scenario: Reading chosen on a finished book
- **WHEN** a client chooses `reading` on a book whose status is Finished
- **THEN** a new read opens and the status is `rereading`

#### Scenario: Rereading chosen on a book never finished
- **WHEN** a client chooses `rereading` on an Unread book with no reads
- **THEN** a new read opens, no finished read is recorded, and the status is `reading`

#### Scenario: Reading chosen while a read is open
- **WHEN** a reader chooses Reading on a book that is already Reading
- **THEN** no read is added

### Requirement: Choosing Finished or DNF closes the open read
Choosing `finished` or `dnf` SHALL close the open read with that outcome and end it now, except that Finished first removes an open read with no reading in it. With no open read, it SHALL record a closed read with that outcome, no start time and an end of now, unless the latest read already has that outcome, in which case nothing is added.

#### Scenario: Finishing the open read
- **WHEN** a reader with an open read chooses Finished
- **THEN** that read closes as finished, ending now, and the status is `finished`

#### Scenario: Finished, then Unread, then Finished
- **WHEN** a reader marks a book Finished, then Unread, then Finished again
- **THEN** the book has one finished read, and its end time is the one from the first time

#### Scenario: DNF on a book never opened
- **WHEN** a reader chooses DNF on an Unread book with no reads
- **THEN** a DNF read with no start time and an end of now is recorded, and the status is `dnf`

### Requirement: Choosing Unread or Want to read closes an open read as DNF
Choosing `unread` or `want_to_read` SHALL close any open read as DNF, ending now, unless the read has no reading in it (see below). It SHALL NOT remove or change any closed read. While the status is `unread` or `want_to_read`, the book SHALL report no start or finish time.

#### Scenario: Reading, then Unread
- **WHEN** a reader chooses Unread on a book they have been reading
- **THEN** that read closes as DNF and the status is `unread`

#### Scenario: Want to read on a finished book
- **WHEN** a reader marks a finished book Want to read
- **THEN** its finished read is kept, and the book reports no finish time while it is Want to read

### Requirement: Switching away from a read with no reading in it removes the read
Before choosing `finished`, `unread` or `want_to_read`, the system SHALL remove an open read with no reading in it, as if it had never opened, and then apply the choice. An open read has reading in it once it holds a sitting of at least 60 seconds, or once the position moves forward in it. Moving the position backward, including the Reread action's move to the start, SHALL NOT count as reading.

#### Scenario: Undoing a reread started by mistake
- **WHEN** a reader starts a reread of a finished book by mistake and, without reading, chooses Finished
- **THEN** the open read is removed, the book has only its earlier finished read with its original end time, and the status is `finished`

#### Scenario: Reading picked by mistake, then Unread
- **WHEN** a reader picks Reading on an Unread book and, without reading, switches back to Unread
- **THEN** the book has no reads and the status is `unread`

#### Scenario: Unread after some reading
- **WHEN** a reader reads a book for ten minutes and then chooses Unread
- **THEN** the read closes as DNF and is kept

#### Scenario: A twenty-second session
- **WHEN** a reader picks Reading on an Unread book, has the book open for twenty seconds without moving forward, and switches back to Unread
- **THEN** the book has no reads and the status is `unread`, because a sitting shorter than a minute, which the reading log doesn't show either, is not reading

### Requirement: A moving position opens a read on an Unread or Want to read book
When a reader's saved position in an `unread` or `want_to_read` book moves and the book has no open read, the system SHALL open a read starting at that position's time. A position re-sent unchanged SHALL NOT count as moving. A DNF or finished book SHALL open a read only on real reading.

#### Scenario: Starting a Want to read book
- **WHEN** a reader's position moves in a book whose status is Want to read
- **THEN** a new read opens and the status is `reading`

#### Scenario: A device re-sends an unchanged position
- **WHEN** a device re-sends the same position for a DNF book
- **THEN** no read opens and the status stays `dnf`

### Requirement: Real reading reopens a DNF or finished book
When a DNF or finished book has no open read, the system SHALL open a read on real reading: a reading session of at least five minutes, at least one percentage point of progress made after the book's latest close, or, for a finished book, a device reporting a reread (see `reading-status-device-sync`). A finished book SHALL become `rereading`. Opening the book, or jumping to another place in it, SHALL NOT count on its own.

#### Scenario: Progress made before the finish
- **WHEN** a reader turns onto the last page, marks the book Finished, and the app's last session row for that sitting arrives just after the finish
- **THEN** no read opens and the status stays `finished`

#### Scenario: Opening a finished book by accident
- **WHEN** a reader opens a finished book and closes it without reading
- **THEN** no read opens and the status stays `finished`

#### Scenario: Jumping to a highlight in a finished book
- **WHEN** a reader opens a highlight in a finished book, which moves the position back, and reads no further
- **THEN** no read opens and the status stays `finished`

#### Scenario: Jumping away and back
- **WHEN**, in one session shorter than five minutes, a reader jumps from the end of a finished book to a highlight and back to the end
- **THEN** no read opens and no finish is recorded

#### Scenario: Jumping to a highlight in a DNF book
- **WHEN** a reader opens a highlight in a DNF book, which moves the position, and reads no further
- **THEN** no read opens and the status stays `dnf`

#### Scenario: Giving a DNF book another go
- **WHEN** a reader reads a DNF book for five minutes
- **THEN** a new read opens and the status is `reading`

### Requirement: Five minutes in a finished book count only after a move
On a finished book, a five-minute session SHALL count as real reading only when the reader's position also moved after the finish, by a page turn or an audio seek, during or close to that session. A position re-sent unchanged SHALL NOT count as a move. A DNF book SHALL reopen on five minutes alone.

#### Scenario: Reading a finished book again
- **WHEN** a reader goes back to the start of a finished book and reads for five minutes
- **THEN** a new read opens and the status is `rereading`

#### Scenario: Leaving the last page open after finishing
- **WHEN** a reader finishes a book and leaves it open on the last page for an hour without turning a page
- **THEN** no read opens and the status stays `finished`


### Requirement: Late activity joins the read it belongs to
Activity dated before the latest finished read ended SHALL join that read, and SHALL NOT open a new one.

#### Scenario: Late sessions from an offline device
- **WHEN** a device that was offline delivers sessions dated before the book's latest finish
- **THEN** no read opens and the status stays `finished`

### Requirement: Reaching the end finishes the open read
When a reader's web or iOS app reports the book finished, because the reader turned onto its end, the system SHALL close the open read as finished. With no open read, it SHALL follow the Finished rule. Opening a book whose position is already at its end SHALL NOT finish it; an Unread book opened there SHALL become Reading.

#### Scenario: Rereading reaches the end
- **WHEN** a reader who is Rereading reaches the end of the book
- **THEN** the open read closes as finished, the book has one more finished read, and the status is `finished`

#### Scenario: Opened already at the end
- **WHEN** a reader confirms Reread with the box unticked, leaving the position at the end, and opens the book
- **THEN** nothing is finished and the status stays `rereading`

#### Scenario: A one-page book
- **WHEN** a reader opens an Unread comic or PDF that has one page
- **THEN** the status is `reading`, and nothing is finished

#### Scenario: DNF book read to the end
- **WHEN** a reader reaches the end of a book whose status is DNF, with no open read and no finished read
- **THEN** a finished read is recorded and the status is `finished`

### Requirement: The Reread action starts a reread
Web and iOS SHALL offer a Reread action on a book whose status is `finished`. It SHALL ask "Start a reread?" with a "Start from the beginning" checkbox, ticked by default, and the buttons Reread and Cancel. Confirming SHALL set the status to `rereading`, and Cancel SHALL change nothing. When the box is ticked, confirming SHALL also move the position to the start in every format the reader has a position in.

#### Scenario: Reread from the beginning
- **WHEN** a reader confirms Reread with the box ticked on a finished ebook
- **THEN** a new read opens, the status is `rereading`, and the saved position is the start of the book

#### Scenario: Reread keeping the position
- **WHEN** a reader confirms Reread with the box unticked
- **THEN** a new read opens and the saved position is unchanged

#### Scenario: Reread while offline on iOS
- **WHEN** a reader confirms Reread on iOS without a connection
- **THEN** the status shows `rereading` at once, and the status change and the position change are both sent when the app reconnects

### Requirement: The status menu asks before starting a reread
On a finished book, picking Reading or Rereading from the status menu on web and iOS SHALL open the Reread prompt instead of changing the status at once.

#### Scenario: Picking Rereading from the menu
- **WHEN** a reader picks Rereading from the status menu on a finished book and then taps Cancel
- **THEN** no read opens and the status stays `finished`

### Requirement: The REST API serves the full status without breaking older clients
Read-status responses SHALL carry `reading_status` with the full status, and SHALL keep `status` limited to `unread`, `reading` and `finished`: `want_to_read` reads as `unread`, and `rereading` and `dnf` read as `reading`. `PUT /api/read-status` SHALL accept `status`, `reading_status` or both, with `reading_status` winning.

#### Scenario: Older client reads a DNF book
- **WHEN** a client that predates this change reads the status of a DNF book
- **THEN** `status` is `reading`, and the response decodes with no unknown value

#### Scenario: New client sets Want to read
- **WHEN** a client sends `{"status": "unread", "reading_status": "want_to_read"}`
- **THEN** the stored status is `want_to_read`

#### Scenario: Older client sets Finished
- **WHEN** a client sends only `{"status": "finished"}`
- **THEN** the Finished rule applies as if `reading_status` were `finished`

### Requirement: A status choice keeps the time the reader made it
`PUT /api/read-status` SHALL accept the time the reader made the choice, `at`, and SHALL count a time in the future as now. The choice, and the start or end of a read it opens, closes or records, SHALL take that time, or the time the request arrives when `at` is left out.

#### Scenario: A finish made offline keeps its time
- **WHEN** a reader marks a book Finished on May 17 while offline, and the app sends it with that time when it reconnects on May 18
- **THEN** the finished read ends on May 17, and the reads line shows "Finished May 17"

### Requirement: A late finish is never lost
A finish dated before the open read began SHALL be recorded as a finished read of its own, ending at that time, with no start time unless the device's evidence gives one, placed before the open read. The open read SHALL stay open, and the status follows from the reads. Nothing is added when a finished read already covers that time.

#### Scenario: A Kobo finish arrives after the web started reading
- **WHEN** a reader finishes a book on an offline Kobo, then turns pages in it on the web, and the Kobo syncs the finish afterwards
- **THEN** the book has a finished read ending when the Kobo finished, the web's read stays open, and the status is `rereading`

### Requirement: Web and iOS set the status from the book page
The status control on the book page SHALL list Unread, Want to read, Reading, Rereading, Finished and DNF, in that order, on web and iOS, and SHALL show the derived status after any change. Rereading SHALL be listed only on a book with a finished read. Choosing a status SHALL follow the rules above, so the shown result MAY differ from the choice.

#### Scenario: Choosing Reading on a finished book
- **WHEN** a reader picks Reading from the menu on a finished book and confirms the Reread prompt
- **THEN** the control then shows Rereading

#### Scenario: Rereading is hidden on a book never finished
- **WHEN** a reader opens the status menu on a book with no finished read
- **THEN** Rereading is not listed

### Requirement: Existing statuses carry over on upgrade
Upgrading SHALL turn:
- each `finished` status into one finished read ending at its stored finish time;
- each `reading` status into one open read.

A read's start SHALL be the reader's earliest session or saved position for that book, or unknown when there is neither. Status choices SHALL be unchanged. Journal entries at 100% SHALL NOT become reads.

#### Scenario: Finished book with sessions
- **WHEN** a book finished on 2026-03-10, first read in a session on 2026-02-01, is upgraded
- **THEN** it has one finished read, from 2026-02-01 to 2026-03-10, and its status is `finished`

#### Scenario: Reading book with no history
- **WHEN** a `reading` status with no sessions or position is upgraded
- **THEN** it has one open read with an unknown start, and its status is `reading`

### Requirement: Merging books keeps both books' reads
Merging one book into another SHALL move every reader's reads onto the target book. When both books have an open read for the same reader, the one that started later SHALL stay open and the other SHALL close as DNF. Undoing the merge SHALL restore each book's reads and statuses as they were.

#### Scenario: Merge with a read on each side
- **WHEN** a reader with a finished read on the source book and an open read on the target book has the books merged
- **THEN** the target has both reads and its status is `rereading`

#### Scenario: Undoing the merge
- **WHEN** that merge is undone
- **THEN** the source book has its finished read back, and the target has only its open read

### Requirement: MCP reports the full status and the reads
The MCP `book_read_status` tool, and `get_book` with `include=read_status`, SHALL return the full status and the reader's reads: each one's start, end and outcome, and for a DNF read the furthest point reached in it, as a percent. Deleted reads SHALL be left out. No MCP tool SHALL change a status or a read.

#### Scenario: Agent asks about a book read twice
- **WHEN** an agent calls `book_read_status` for a book the reader has finished twice and is now rereading
- **THEN** the answer carries `rereading` and three reads: two finished and one open
