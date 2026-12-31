# Proposal

## Why

A reader can only mark a book Unread, Reading or Finished. Omnibus keeps one finish time per book and erases it the moment the book leaves Finished, so it can't say "I want to read this", "I gave up on this" or "I'm reading this again", and it can't count a book read twice. This change keeps a record of every read, which covers all three and lets a book count each time it is finished. A reading log lets the reader look back through those reads and delete one recorded by mistake (#3211).

## What Changes

- Three new statuses alongside Unread, Reading and Finished: **Want to read**, **Rereading** and **DNF** (shown as "DNF", announced as "Did not finish"). In the API they are `want_to_read`, `rereading` and `dnf`. No other statuses are added.
- Every read of a book becomes its own record for that reader. Each record has a start time, an end time and an outcome: still open, finished or DNF. A book's status is worked out from its records:
  - a read is open and the book has a finished read → Rereading;
  - a read is open and there's no finished read → Reading;
  - no read is open → the Unread or Want to read the reader chose, otherwise the latest outcome, otherwise Unread.
- Status rules:
  - A position that moves on an Unread or Want to read book opens a new read.
  - Real reading on a DNF or finished book opens a new read: a session of five minutes, a session that moves forward a percentage point, or a device reporting a reread. Opening the book or jumping to a highlight doesn't count.
  - Choosing Unread or Want to read closes an open read as DNF.
  - Choosing Reading on a finished book gives Rereading. Choosing Rereading on a book never finished gives Reading.
  - Choosing Finished again reuses the latest finished read.
  - Switching away from an open read with no reading in it removes the read, so a mistaken reread leaves nothing behind.
  - A read finishes when the reader turns onto the end, not when a book opens already at its end.
- A **Reread** action on web and iOS: "Start a reread?", with a "Start from the beginning" checkbox that is ticked by default. When ticked, the position moves to the start on every synced device. Picking Reading or Rereading from the menu on a finished book opens the same prompt. iOS's "Read again" becomes this action, and it can be queued offline.
- The book page's Your reading card shows a reads line: the number of reads and one date, "Started Dec 1, 2026", "Finished May 17, 2026" or "Stopped May 17, 2026". It shows no date for Unread or Want to read, and nothing for a book never read.
- A **reading log** on web and iOS lists every read, numbered and newest first, with its dates, how it ended and its total time, and shows one read's sessions at a time. It replaces the web's whole-book session list, below the 14-day reading chart, which stays. A reader can delete any read after a confirmation; the status is worked out again and positions stay put. Deleting works offline on iOS, even for a read the server hasn't seen yet.
- Stats count every finished read, so a reread counts again toward books finished and the yearly goal ("Rereads count toward it."). DNF reads count toward neither, but their reading time and streak days still count. A DNF read shows how far it got.
- Kobo and KOReader map the new statuses. Reading on either device moves a book out of Want to read or DNF, just like reading in the apps. Only the device's own status label is ignored for those two, because the device can't hold them and echoes back the nearest status it has. KOReader's "abandoned" status, which the plugin drops today, maps to DNF in both directions.
- Smart-shelf status rules take every status and gain "is not". "Is unread" no longer matches Want to read or DNF books. The library filter bar gets a **Status** filter on web and iOS.
- Continue row, series and author progress, and spoiler-flagged reviews each take an explicit stance on the new statuses.
- REST API: `status` on read-status responses and requests keeps its three values for older clients. A new `reading_status` field carries all six. `PUT /api/read-status` accepts either, and `reading_status` wins. A reread is a `rereading` status write followed by an ordinary position write at the start, with no new route, so the iOS outbox can queue it. A ticket to retire the old field is filed as part of this work.
- MCP (read-only): `book_read_status`, and `get_book` with `include=read_status`, return the full status and the reader's list of reads.
- Out of scope:
  - editing a read's dates and adding past reads, which is its own follow-up proposal;
  - any status beyond these six;
  - status badges on covers;
  - a read count anywhere but the book page;
  - a Want to read row on the home page;
  - changing the status of many books at once, including rereading a whole series in one go;
  - how rereads show in stats: a rereads count, marking rereads in lists, and whether rereads count toward the goal;
  - how book clubs treat the new statuses.

## Capabilities

### New Capabilities
- `reading-status`: the six statuses, the per-reader history of reads they are derived from, the manual and automatic transitions, the Reread action, the REST and MCP surface with its compatibility field, and the web and iOS status controls.
- `reading-status-device-sync`: how Kobo and KOReader send and receive the statuses, and which device signals count as reread evidence.
- `reading-status-filters`: selecting books by status, through smart-shelf rules and the library filter bar.
- `reading-stats-completions`: what counts as a finished book in stats and goals, now that a book can be finished more than once or left unfinished.
- `series-reading-progress`: how the Continue row, series and author progress, and spoiler-flagged reviews treat each status.
- `reading-log`: the reads line on the book page, the reading log with each read's sessions, deleting a read, and deleting offline on iOS.

### Modified Capabilities
<!-- None: openspec/specs/ holds only shelf-favorites, which this change does not touch. -->

## Impact

- **db**:
  - a new migration: a `reading_attempts` table, `book_read_status` rebuilt to accept six statuses, and a backfill;
  - `db/src/read_status/` becomes the rules engine;
  - other modules affected: `db/src/progress/upsert.rs` (`mark_started`), `db/src/stats/` (`FINISHED_EVENTS`), `db/src/shelves/rules.rs`, `db/src/shelves/filter.rs`, `db/src/browse/reading.rs`, `db/src/progress/resume.rs`, `db/src/series_progress`, `db/src/books/page/stacked.rs`, `db/src/merge/`, and Kobo and KOReader state.
- **shared**: a new `ReadingStatus` enum, a `reading_status` field on `ReadStatusRecord`, `SetReadStatus` and `BookReading`, and a `ReadingAttempt` wire type. Status, position and session writes gain an optional read handle. `FilterField` gains `Status`. `AuthorReading` and `SeriesReading` gain a `dnf` count.
- **server**: `server/src/backend/read_status.rs` (listing reads, a read's sessions, and deleting a read), Kobo `state.rs` and `dto.rs`, KOReader `state.rs`. Ends with `just openapi-gen`.
- **koreader plugin**: `omnibussync.lua` stops dropping `abandoned`.
- **mcp**: `mcp/src/tools/read.rs` and its views.
- **frontend-js**:
  - `pages/BookDetail/ReadStatus.tsx`, `YourReading.tsx` and `components/SessionLog/` (the reads line and the reading log), `autoReadStatus.ts`, `components/FilterBar/`, `components/ShelfForm/rules.ts`, `components/Browse/bookStates.ts`;
  - the stats tiles and drill-in;
  - the reviews spoiler gate;
  - a regenerated API client.
- **omnibus-ios**:
  - `Models/Models.swift`, `Reader/ReadStatusAuto.swift`, `Features/BookDetail/` (picker, Read again, the reads line, a reading log sheet), `Services/UserDataService.swift`, and the outbox (`Offline/`: a new delete kind, read handles on writes);
  - the library filter;
  - stats drill-in, review spoilers, Siri.
- **docs**: `docs/kobo.md`, `docs/koreader.md`, `.claude/rules/08-offline-writes.md`, `site/src/docs/`.
- Older clients keep working through the three-valued `status` field. Android (separate repo) picks up `reading_status` from the OpenAPI contract.
- Figma comps for the status menu, the Reread prompt, the Status filter and the reading log are a prerequisite to the UI tasks.
