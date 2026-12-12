# Spec Delta

## Purpose

Shows a reader how many times they have read a book and lets them look back through each read and its sessions, and delete a read recorded by mistake, on web and iOS.

## ADDED Requirements

### Requirement: The book page shows the reads line
The Your reading card on the book page, on web and iOS, SHALL show how many reads the book has, counting every read: open, finished and DNF. A book with no reads SHALL show no reads line. The reads line SHALL replace the card's current status line, and SHALL appear only on the book page.

#### Scenario: Never read
- **WHEN** a reader opens the page of a book with no reads
- **THEN** no reads line is shown

### Requirement: The reads line shows the date that fits the status
Next to the count, the reads line SHALL show one full date: "Started" with the open read's start while the status is `reading` or `rereading`, "Finished" with the latest finished read's end while it is `finished`, and "Stopped" with the latest DNF read's end while it is `dnf`. With an `unread` or `want_to_read` status it SHALL show the count with no date. An unknown date SHALL show nothing.

#### Scenario: Rereading
- **WHEN** a reader who has finished a book twice starts a third read on December 1, 2026
- **THEN** the card shows "3 reads · Started Dec 1, 2026"

#### Scenario: Finished
- **WHEN** a reader's only read of a book finished on May 17, 2026
- **THEN** the card shows "1 read · Finished May 17, 2026"

#### Scenario: DNF
- **WHEN** a reader stopped a book on May 17, 2026 and marked it DNF
- **THEN** the card shows "1 read · Stopped May 17, 2026", and the progress bars stay where the reader stopped

#### Scenario: Want to read after a finish
- **WHEN** a reader who finished a book once marks it Want to read
- **THEN** the card shows "1 read" with no date

### Requirement: The reading log lists every read
The reading log SHALL list the reader's reads of the book, newest first, numbered from the oldest, which is Read 1. A read with no start time SHALL be placed by its end. When a read is deleted, the numbers of the reads after it SHALL close up. On web the log SHALL take the place of the book page's whole-book session list, below the card's 14-day reading chart, and SHALL show whenever the book has a read; on iOS it SHALL open from the Your reading card.

#### Scenario: Three reads
- **WHEN** a reader finished a book in 2024, stopped a reread at 34% in 2025 and is reading it again now
- **THEN** the log lists Read 3, Read 2 and Read 1, in that order

#### Scenario: The 14-day chart stays
- **WHEN** a reader with reads opens a book's page on web
- **THEN** the Your reading card shows the 14-day reading chart, with the reading log below it

#### Scenario: Numbers close up
- **WHEN** a reader with three reads deletes Read 2
- **THEN** the log lists Read 2 and Read 1, and the read that was Read 3 is now Read 2

### Requirement: Each read shows its dates, how it ended and its time
Each read in the log SHALL show its start and finish dates as full dates, or "Unknown" for a time that isn't known; how it ended: Finished, "Stopped at N%" or Reading now; and the total time of its sessions.

#### Scenario: A DNF read
- **WHEN** a read ended DNF after the reader got 34.8% through
- **THEN** the log shows it as "Stopped at 34%" with its start and end dates and its total time

#### Scenario: A read from before the upgrade
- **WHEN** a finished read carried over on upgrade has no known start
- **THEN** its start shows as "Unknown"

### Requirement: The log shows one read's sessions at a time
The reading log SHALL keep the list of reads apart from the sessions, and SHALL show the sessions of one picked read at a time. The newest read SHALL be picked when the log opens. All of the picked read's sessions SHALL show in one scrolling list, with no "Show more", each with its date and time, whether it was read, listened or both, and its length, as the session list shows today.

#### Scenario: Opening the log
- **WHEN** a reader with two reads opens the log
- **THEN** the newest read is picked and all of its sessions are listed

### Requirement: Sessions belong to the read they fall in
A session SHALL belong to the read whose start and end it falls between, and ebook and audiobook sessions SHALL share the read. Sessions that fall outside every read SHALL NOT show in the log, and SHALL still count in stats.

#### Scenario: Picking an older read
- **WHEN** a reader picks Read 1 in the log
- **THEN** only the sessions between Read 1's start and end are shown

#### Scenario: Listening and reading in one read
- **WHEN** a reader listened to a book's audiobook and read its ebook during one read
- **THEN** both kinds of session show under that read

#### Scenario: A quick look at a finished book
- **WHEN** a reader spends two minutes in a finished book without starting a reread
- **THEN** that session is not in the log and still counts toward reading time

### Requirement: A reader can delete a read
Web and iOS SHALL let the reader delete any read, the open read included, after a "Delete this read?" confirmation with the buttons Delete and Cancel. For a finished read, the confirmation SHALL say "Its finish comes out of your stats. Your reading time stays." Deleting SHALL have no undo.

#### Scenario: Cancelling
- **WHEN** a reader taps Delete read and then Cancel
- **THEN** the read is kept

#### Scenario: Deleting an unfinished read
- **WHEN** a reader deletes a read that ended DNF
- **THEN** the confirmation doesn't mention stats

### Requirement: The status follows the reads that are left
After a delete, the status SHALL be worked out again from the remaining reads and the reader's last chosen Unread or Want to read. The reader's saved positions SHALL NOT change. A status that changes because of a delete SHALL reach Kobo and KOReader like any other status change.

#### Scenario: Deleting the current reread
- **WHEN** a reader deletes the open read of a book they are Rereading
- **THEN** the status is `finished` and the saved position is unchanged

#### Scenario: Deleting the only read
- **WHEN** a reader deletes the only read of a book
- **THEN** the status is `unread` and the reads line is gone

#### Scenario: Deleting the current read after a DNF
- **WHEN** a reader deletes the open read of a book whose read before it ended DNF
- **THEN** the status is `dnf`

#### Scenario: Back to Want to read
- **WHEN** a reader marks a book Want to read, starts reading it, and then deletes that read
- **THEN** the status is `want_to_read`

### Requirement: Deleted reads are gone everywhere
A deleted read SHALL NOT appear in the reading log, the reads count, MCP, or any stat that counts reads. A deleted finished read SHALL stop counting toward books finished and the goal, and its sessions SHALL keep counting toward reading time and streaks. Deleting a read that is already deleted, or unknown, SHALL succeed and change nothing.

#### Scenario: A deleted finish leaves the stats
- **WHEN** a reader deletes a read that finished this year
- **THEN** this year's books finished and goal progress drop by one, and its reading time stays

#### Scenario: Agent asks after a delete
- **WHEN** an agent calls `book_read_status` for a book whose finished read the reader deleted
- **THEN** that read is not in the answer

### Requirement: Only the reader sees their reading log
The reading log and the reads line SHALL show only the signed-in reader's own reads. A household member who can see the reader's stats SHALL NOT see their reading log.

#### Scenario: Household member
- **WHEN** a household member views a book the reader has read twice
- **THEN** they see their own reads line and log, not the reader's

### Requirement: Deleting a read works offline on iOS
iOS SHALL let a reader delete a read without a connection, including a read started while offline that the server has not seen yet. The read SHALL disappear at once and the delete SHALL be sent on reconnect. Where the server's answer differs from what iOS predicted offline, iOS SHALL show the server's answer after it syncs.

#### Scenario: Start and delete offline
- **WHEN**, offline, a reader picks Reading on an Unread book, then deletes that read, then reconnects
- **THEN** the server has no read for the book and the status is `unread`

#### Scenario: Another device already had a read open
- **WHEN** a reader deletes a read they started offline, but their Kobo already had a read open for that book
- **THEN** the Kobo's read is kept, and after syncing iOS shows it

### Requirement: An offline delete never hits the wrong read or comes back
A delete SHALL remove only the read the reader deleted. A read deleted offline SHALL NOT come back once the queued writes reach the server, whatever order they arrive in. A status change queued offline that finishes a book or marks it DNF SHALL reach the server even when a later status change is queued after it.

#### Scenario: The start arrives after the delete
- **WHEN** a read started offline reaches the server only after its queued delete
- **THEN** the server still opens no read for it, and the position the start carried still applies

#### Scenario: A handle kept past a finish
- **WHEN** a device sends the handle of a read it finished with a later Rereading and its sessions
- **THEN** a new read opens without that handle and the status is `rereading`

#### Scenario: Finished, then Unread, offline
- **WHEN**, offline, a reader marks a book Finished and then Unread, then reconnects
- **THEN** the server has a finished read for the book and the status is `unread`
