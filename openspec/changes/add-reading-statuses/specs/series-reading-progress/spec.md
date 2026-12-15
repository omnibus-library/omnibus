# Spec Delta

## Purpose

Says how the Continue row, series and author progress, and spoiler-flagged reviews treat each reading status, so that a book you gave up on or only want to read is never shown as one you are reading or have read.

## ADDED Requirements

### Requirement: Continue shows only books being read
The Continue row on web and iOS SHALL list books whose status is Reading or Rereading. It SHALL leave out Want to read, DNF and Unread books, even ones with a saved position. A book with a position but no status SHALL keep counting as Reading.

#### Scenario: A DNF book with a position
- **WHEN** a reader marks a book they are partway through as DNF
- **THEN** it leaves the Continue row

#### Scenario: A reread in progress
- **WHEN** a reader is Rereading a book
- **THEN** it is on the Continue row

### Requirement: Series and author progress count each status
Series and author progress SHALL count Rereading books as read and Want to read books as unread. DNF books SHALL be counted on their own, as neither read nor reading. A series whose only started books are DNF SHALL NOT be in progress.

#### Scenario: Series with a DNF book
- **WHEN** a reader has finished book 1 of a series and marked book 2 DNF
- **THEN** the series shows one read and one DNF, and the next book suggested is book 3

#### Scenario: Only DNF progress
- **WHEN** the only book a reader started in a series is DNF
- **THEN** the series is not listed as in progress

#### Scenario: Rereading counts as read
- **WHEN** a reader is Rereading book 1 of a series
- **THEN** the series counts book 1 as read

### Requirement: Next in series follows the book read last
"Next in series" SHALL suggest the book the reader read most recently among those they are Reading or Rereading; when that book is a reread, it SHALL suggest the book after it in the series instead, whatever its status, DNF included. With no book open, it SHALL skip DNF books, and MAY suggest a Want to read one.

#### Scenario: Rereading a finished series
- **WHEN** a reader has finished books 1 to 3 of a series and is Rereading book 1
- **THEN** the next book suggested is book 2

#### Scenario: Rereading toward a DNF book
- **WHEN** a reader is Rereading book 1 of a series and marked book 2 DNF
- **THEN** the next book suggested is book 2

#### Scenario: Reading a later book after rereading an earlier one
- **WHEN** a reader is Rereading book 1 of a series and Reading book 3, and read book 3 more recently
- **THEN** the next book suggested is book 3

### Requirement: Spoiler-flagged reviews unlock after a finished read
Web and iOS SHALL show other readers' spoiler-flagged reviews of a book to a reader with at least one finished read of it, whatever their status now. Readers with no finished read SHALL keep seeing them hidden, whatever their status, DNF and Want to read included.

#### Scenario: Rereading reader
- **WHEN** a reader who finished a book once is now Rereading it
- **THEN** spoiler-flagged reviews are shown

#### Scenario: DNF reader
- **WHEN** a reader with only a DNF read opens the reviews
- **THEN** spoiler-flagged reviews stay hidden
