# Design

## Context

See proposal.md for the motivation and the five specs for the behaviour.

**How read status works today:**
- `book_read_status` (migration `0046`) has one row per reader and book. Its `status` is `unread`, `reading` or `finished` (enforced by a `CHECK`), plus `updated_at`, `finished_at` and `auto_started` (`0107`).
- Re-marking a book finished keeps `finished_at`. Any other status nulls it, which is how a finish gets lost today.
- `db/src/read_status/mod.rs` owns the writes:
  - `set_read_status_tx` is last-write-wins on receipt time;
  - `set_read_status_at_tx` is newest-wins on the device's event time, and an `auto_started` row always loses;
  - `start_unread_at_tx` is used by KOReader and kosync.

**What writes it automatically:**
- `mark_started` in `db/src/progress/upsert.rs` inserts `reading` with `ON CONFLICT DO NOTHING`, so any status the reader chose outranks a position.
- The server never decides a book is finished. The web (`frontend-js/src/autoReadStatus.ts`) and iOS (`Reader/ReadStatusAuto.swift`) apps write `finished` when the reader is at the end, and `reading` when an unread book is opened.

**Device mappings:**
- Kobo, coming in: `map_status` in `server/src/backend/kobo/state.rs` maps `ReadyToRead` → `unread` through `set_read_status_tx`.
- Kobo, going out: `kobo_status` in `kobo/dto.rs` maps the other way. `StatusInfo` doesn't parse `TimesStartedReading`.
- KOReader: `read_status_for` in `server/src/backend/koreader/state.rs` maps `reading` and `complete`. The plugin (`omnibussync.lua`) never sends `abandoned`.

**Who reads it:**
- Stats count completions through `FINISHED_EVENTS` in `db/src/stats/compute.rs`: journal entries at 100%, plus `book_read_status` rows that are finished with a `finished_at`. Every completion figure goes through `live_finished_events`.
- Session and ledger tables never read status.
- `reading_sessions` and `listening_sessions` hold times only, not positions. `reading_progress_slots` holds gains per quarter-hour, not positions. So nothing records how far a reader got by a given time.
- Other readers:
  - smart-shelf rules (`status_condition` in `db/src/shelves/rules.rs`, `Is` only);
  - `db/src/browse/reading.rs` (`COALESCE(rs.status, 'reading')`);
  - the Continue rail (`db/src/progress/resume.rs`);
  - `series_progress`;
  - `books/page/stacked.rs`;
  - merges (`db/src/merge/transaction.rs` and `curation/`).

**Constraints:**
- Rule 10: never store a calendar day, so reads store instants (agreed with the user).
- Rule 08: the iOS outbox queues reading state, never commands.
- Rule 13: every wire type lives in `shared/`, and `just openapi-gen` runs after each change.
- Installed iOS apps and the current web client decode `status` with a strict three-value enum.

## Goals / Non-Goals

**Goals:**
- One server-side rules engine that every writer goes through: REST, positions, sessions, Kobo, KOReader and kosync. That way the status is always derived the same way.
- Deriving the status is a pure function of a book's reads and the reader's last chosen Unread or Want to read, so it can be unit-tested without a database.
- No older client breaks.

**Non-Goals:**
- Editing a read's dates, adding past reads, and storing typed dates. Those belong to a follow-up proposal.
- Moving the decision that a book is finished to the server.
- Per-read ratings, and Hardcover or StoryGraph sync.

## Decisions

### The `reading_attempts` table

```sql
CREATE TABLE reading_attempts (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id          INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    book_uuid        TEXT    NOT NULL,           -- soft reference, like book_read_status
    started_at       INTEGER,                    -- unix seconds, NULL = unknown
    ended_at         INTEGER,                    -- NULL while open, or an undated close
    outcome          TEXT CHECK (outcome IN ('finished', 'dnf')),  -- NULL = open
    furthest_percent INTEGER CHECK (furthest_percent BETWEEN 0 AND 100),
    last_activity_at INTEGER,                    -- NULL until a session or forward move lands in the open read
    client_id        TEXT,                       -- the read handle a device minted, NULL for server-opened reads
    origin           TEXT NOT NULL,              -- manual|web|ios|kobo|koreader|kosync|migration|merge
    deleted_at       INTEGER,
    created_at       INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    updated_at       INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    CHECK (outcome IS NOT NULL OR ended_at IS NULL),
    CHECK (started_at IS NULL OR ended_at IS NULL OR ended_at >= started_at)
);
CREATE UNIQUE INDEX reading_attempts_one_open
    ON reading_attempts(user_id, book_uuid) WHERE outcome IS NULL AND deleted_at IS NULL;
CREATE INDEX reading_attempts_user_book ON reading_attempts(user_id, book_uuid);
CREATE INDEX reading_attempts_user_ended ON reading_attempts(user_id, ended_at);
CREATE INDEX reading_attempts_book_uuid ON reading_attempts(book_uuid);  -- merge retarget probe
CREATE UNIQUE INDEX reading_attempts_client ON reading_attempts(user_id, client_id) WHERE client_id IS NOT NULL;

CREATE TABLE reading_attempt_tombstones (     -- handles of deleted reads, so a late write can't bring one back
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_id  TEXT    NOT NULL,
    deleted_at INTEGER NOT NULL,
    PRIMARY KEY (user_id, client_id)
);
```

- **Times are instants.** Stats keep cutting days on the asking client's calendar, as rule 10 requires and as `finished_at` does today. The follow-up that adds editing decides how a typed date is turned into an instant.
- **`furthest_percent` is a high-water mark** on the open read. It is raised on every accepted position write that carries a percent, and frozen when the read closes. That is the only way to answer "DNF at N%", because nothing else records past positions.
  *Alternative:* add a percent column to sessions. Rejected: Kobo and KOReader positions don't arrive as sessions, and it would need its own backfill.
- **`last_activity_at` says whether an open read has reading in it.** `record_activity_tx` sets it on a forward move, or on a recorded session whose stitched sitting holds at least 60 s — `stats::sessionize`'s sitting floor, so a read whose reading log would be empty is always the one a switch-away removes. A backward move, such as a jump to a highlight or the Reread action's move to the start, leaves it alone.
- **The partial unique index enforces one open read.** An insert that would break it is a logic error, not a race, because every writer runs under `BEGIN IMMEDIATE`.

### `book_read_status` stays, as a cached summary plus the reader's choice

The table is rebuilt so its `CHECK` accepts all six tokens (SQLite can't change a `CHECK` in place; `0047` is the model). Its role changes:
- `status` is the derived status, rewritten by the rules engine after every change to the book's reads.
- New `chosen` and `chosen_at` columns hold the reader's last explicit `unread` or `want_to_read` and when they chose it, apart from the derived `status`, which the derivation needs once a delete removes the read that overwrote it.
- `finished_at` becomes the end of the latest finished read while the status is `finished`, and NULL otherwise.
- New columns feed the reads line without a join: `started_at` (the open read's start while `reading` or `rereading`), `stopped_at` (the latest DNF read's end while `dnf`) and `read_count` (reads not deleted).
- `auto_started` and `updated_at` keep their meaning, so the newest-wins logic in `set_read_status_at_tx` still works.

Everything that only reads status (shelves, browse, resume, Kobo out) keeps reading this one row, so nothing joins `reading_attempts` on a hot path.

*Alternative:* derive the status at read time. Rejected: every list query would need a correlated subquery over the reads.

### One rules engine in `db/src/read_status/`

The module splits into:
- `attempts.rs`: queries on reads;
- `derive.rs`: a pure `derive(reads, chosen) -> ReadingStatus`;
- `rules.rs`: the transitions.

All writes go through four entry points, each running in the caller's transaction and ending by rewriting the summary row and calling `stats::invalidate_user`:

- `choose_tx(user, book, ReadingStatus, at)`: the manual rules in `reading-status`. `set_read_status_tx` and `set_read_status_at_tx` become thin wrappers that pass the legacy or full status through. `at` is the client's `SetReadStatus.at` clamped to now when sent, so a finish made offline keeps its real end, else the receipt time; device writes pass their event time. The newest-wins guard stays in the `_at` variant.
  - Before `finished`, `unread` or `want_to_read`, it deletes an open read whose `last_activity_at` is NULL. The row is deleted outright rather than soft-deleted, because nothing was read in it, and its `client_id`, if any, goes into `reading_attempt_tombstones`.
  - `rereading` on a book with no finished read is handled as `reading`.
  - A choice whose `at` is earlier than the open read's start (an offline device catching up) neither closes nor removes that read; an Unread or Want to read is still kept as `chosen` when it is the newer choice. A Finished is recorded as a finished read of its own ending at `at`, start unknown, ahead of the open read, unless a finished read already covers `at`: one whose span holds it, or the latest read ending before it, as a re-sent finish is. `updated_at` never moves backwards, so a stale write can't then win the newest-wins guard.
- `record_activity_tx(user, book, Activity)`: positions and sessions. `Activity` carries:
  - `at`;
  - `moved` (the accepted write changed the stored anchor it carries: the CFI for a CFI write, the Kobo location for a Kobo write, seconds and file for audio, else the percent; fields the server attaches later, such as a derived Kobo location, are left out, so a re-sent position never moves);
  - `forward` (the accepted write moved the position forward);
  - `session_recorded` (a session row landed; real reading is judged on its stitched sitting);
  - `device_reread` (Kobo evidence).

  It opens a read under the position rule for `unread` and `want_to_read`, and under the real-reading rule for `dnf` and `finished`: a sitting of at least 300 s, at least 1 point gained after the latest close (a close re-baselines `sitting_base_percent`, so a jump away and back, or progress made before the finish, gains nothing), or `device_reread`. On a finished book the 300 s count only with a move after the finish within the sitting's idle gap, so a book left open on its last page never reopens; a move that opens nothing is kept as the latest closed read's `last_activity_at`, which a close clamps to its end, so a sitting that lands later still sees it. A DNF book reopens on 300 s alone. It sets `last_activity_at` on a forward move, or on a session whose sitting holds 60 s counting only rows from the open read's start. It files backlog activity that is no later than the latest finish into that read. It raises `furthest_percent`.
- `finish_tx(user, book, at)`: what a client's `finished`, a Kobo `Finished` and a KOReader `complete` all mean.
- `delete_read_tx(user, ReadRef)`: soft-deletes one read named by server id or `client_id`, scoped to the user and not to a book, so a merge can't strand a queued delete. A `client_id` delete writes a tombstone even when no read has that handle. It then re-derives the status from the remaining reads and `chosen`, rewrites the summary row, and never touches positions. Deleting an unknown or already-deleted read changes nothing.

Every entry point takes an optional read handle. It is stored only on a read that this write opens or records. It is never attached to a read that already exists, and a tombstoned handle opens no read, though the write's status choice and position still apply. A handle already on a live read (a device that kept it past a finish) opens the new read without it. That makes a queued start and a queued delete land the same way in either order.

`mark_started` in `progress/upsert.rs` is replaced by `record_activity_tx`, called with `moved` set by comparing the write's anchor in the stored row before and after the guarded upsert. `record_session_tx` calls it with `session_recorded`. `start_unread_at_tx` folds into it.

### Finishing stays in the clients

`autoTransition` on the web and `ReadStatusAuto.transition` on iOS:
- **At the end:** write `finished` when the reader turns onto the end while the book is open, unless the status is already `finished`. Opening a book whose position is already at the end writes nothing, so an unticked Reread can't record a finish without any reading.
- **Not at the end:** an `unread` book is still marked `reading` when opened. Want to read and DNF books are left to the server's position rule, which opens a read only once the position moves.

Both apps send `reading_status` along with the legacy `status`.

### Wire types: a new enum beside the old one

- **`ReadingStatus`** (new, in `shared/src/read_status.rs`): `Unread | WantToRead | Reading | Rereading | Finished | Dnf`, serialized in snake_case.
- **`ReadStatus`** stays three-valued, with `From<ReadingStatus>`: want_to_read → unread; rereading and dnf → reading.
- **`ReadStatusRecord`** gains `reading_status: ReadingStatus` and `started_at`, the open read's start.
- **`SetReadStatus`**:
  - `status` becomes `Option<ReadStatus>` with `#[serde(default)]`, and `reading_status: Option<ReadingStatus>` is added;
  - `validate()` requires at least one of them, and `reading_status` wins when both are sent;
  - an optional `at` (unix seconds, like `client_updated_at` on positions) carries when the reader chose, clamped to now;
  - new clients send both, so they still work against an older server, which ignores the unknown field.
- **`BookReading`** gains `reading_status`.
- **`AuthorReading` and `SeriesReading`** gain `dnf: usize`.
- **`ReadingAttempt`** (new): `id`, `client_id`, `number` (1 for the oldest), `started_at`, `ended_at`, `outcome` (`open | finished | dnf`), `furthest_percent`, `seconds` (total session time in the read) and `origin`.
- **`ReadStatusRecord`** also gains `read_count`, `stopped_at` and `has_finished_read`, for the reads line and the spoiler gate.
- **`SetReadStatus`, position writes and session reports** gain an optional `read_client_id`.
- **New routes**, all user-scoped and registered with `routes!`:
  - `GET /api/read-status/{uuid}/reads` returns `Vec<ReadingAttempt>`, newest first, and backs MCP.
  - `GET /api/reads/{id}/sessions` returns every stitched sitting in that read as `Vec<SessionLogEntry>`, unpaged.
  - `DELETE /api/reads/{id}` and `DELETE /api/reads/client/{client_id}` always answer 204, so a replayed delete never shows as a sync failure.
- **`StatsSummary`** gains `dnf_reads`, the windowed DNF reads with title and `furthest_percent`, for the drill-in.

The issue to retire `status` names every place it is kept only for compatibility.

### The Reread action is two ordinary writes

Confirming the Reread prompt makes two writes:
1. `PUT /api/read-status` with `rereading`, which opens the read.
2. If the box is ticked, for each format the reader has a position in, an ordinary position write at the start, with `client_updated_at` set to now. A start position is percent 0 at the first spine item for an ebook, 1 s into the first file for audio (the server ignores a move under 1 s in a long audiobook), and the first page for a PDF or comic. A player that has the book loaded is stopped before the audio write, so its next save can't undo it.

The status menu's Reading and Rereading on a finished book open the same prompt, so every way into a reread goes through it.

Newest-wins then carries the start position to Kobo (through `reannounce_state_since`), KOReader and kosync. iOS queues the two writes as the existing `read_status:<uuid>` and position outbox kinds, in that order. Because neither is a command, rule 08 allows both. The web app sends the same two calls in sequence.

*Alternative:* a `POST …/reread` route that resets positions on the server. Rejected: iOS couldn't queue it offline, and it would add a second way to move a position.

Positions are written, never deleted. A deleted row would let a device's older position win back.

### Reading log

- **Sessions per read:** a sitting from `stats::sessionize::stitched` belongs to the read whose span holds its start. A read with an unknown start begins where the previous read ended. Reads can only overlap after a merge or backfill, and then the later-started read takes the sitting.
- **Numbering** is computed on read: oldest first by `started_at`, falling back to `ended_at`, then `id`. Deletes close the gaps because nothing stores the number.
- **Web:** `YourReading.tsx` swaps its status line for the reads line. Its `Sessions` disclosure is gone: the reading log shows whenever the book has a read, below the card's 14-day reading chart, and replaces `SessionLog`. The layout comes from the Figma comps: the log from Direction A2, everything else from Direction C.
- **iOS:** the Your reading card shows the reads line and opens the log in a sheet. iOS gets a session list for the first time.

### Deleting offline on iOS

- **Read handles.** The app keeps one current handle (a UUID) per book and sends it as `read_client_id` on every status, position and session write for that book, so coalescing a queued write can't drop it. It mints a new handle after a local delete, and before any write while the current handle sits on a read that has closed or been removed, so every read it opens carries its own handle and an offline delete can always name it.
- **The delete** is a new non-coalescing `OpKind`, `read:<uuid>`, naming the read by server id or handle. It declares `CacheKey.readStatus(uuid)`, a new reads key, `recentProgress`, `recentAudio` and `stats:` in `OutboxScope`. The `read_status:`, `progress:` and `session` kinds also declare the reads key.
- **Order doesn't matter.** Cross-kind order isn't guaranteed by `SyncEngine.sweep`, so the server side has to commute: a delete that lands first leaves a tombstone, and the start that lands later opens nothing.
- **`read_status:` stops coalescing writes that record a closed read** (`finished` or `dnf`). Otherwise an offline Finished then Unread would reach the server as Unread alone, and the finish the replica shows would never be recorded.
- **The replica** ports `derive` to Swift and keeps the reads list and `chosen`. Whether a switch-away removes a read or closes it as DNF depends on activity other devices add, so the replica's answer is a prediction, corrected on revalidation, as `createJournal` is.

### Devices

**Kobo:**
- **Going out:** `kobo_status` maps the full status as the device-sync spec lays out.
- **Coming in:** `apply_status_info` calls `finish_tx` only for `Finished`, and otherwise sets no status.
- **Reread evidence:** `StatusInfo` gains optional `times_started_reading` and `last_time_started_reading`. The count is kept per device, as `kobo_books_sync.times_started_reading` (migration `0129`, which drops the cross-device high-water column `0128` added): two Kobos count separately, so a count is compared only with the one the same device sent before, and a first count is never evidence. On a finished book with no open read, the evidence is:
  - that device's count rising;
  - `LastTimeStartedReading` later than the latest finished read's end;
  - only when neither is available, `Reading` with a `LastModified` after the finish, from a device whose `kobo_books_sync.synced_at` is at or after the summary's `updated_at`, so it had been sent the finish. `LastModified` alone is not evidence: a Kobo that hasn't synced dates its own `Reading` after an Omnibus finish.
- A reread opened on evidence starts at `LastTimeStartedReading` when known and has `last_activity_at` NULL: the device started the book, nothing says it read in it, so a peek switched back to Finished leaves no read. A `Finished` with evidence in the same report is recorded as one finished read (`record_past_finish_tx`, start from `LastTimeStartedReading` or unknown), not opened and closed, since closing an empty read would remove it.
- A Kobo that just reads on opens nothing by status: its positions and `LeaveContent` sessions go through `record_activity_tx` like any device's.
- The handler logs the `StatusInfo` keys each device sends, names only, once per device per process, so which evidence a firmware sends can be read off real hardware.
- `mock-kobo` sends `TimesStartedReading` and `LastTimeStartedReading` so `kobo-validate` can drive them.

**KOReader:**
- `read_status_for` adds `abandoned` → DNF (through `choose_tx` with DNF), and `StateBody::new` sends `abandoned` for DNF.
- Want to read sends no status, the same as unread.
- In the plugin's `omnibussync.lua`, the "never leave the device" exclusion for `abandoned` is removed.

### Filters, series and Continue

- **`status_condition`:**
  - supports `Is` and `IsNot` over the six tokens;
  - `unread` becomes `NOT EXISTS (… rs.status <> 'unread')`, so Want to read and DNF are no longer counted as unread;
  - `RuleField::Status`'s allowed operators become `[Is, IsNot]`;
  - the web `STATUS_VALUES` and the MCP rule text list all six values.
- **`FilterField::Status`:** compiles to the same status predicate for the asking reader, in `db/src/shelves/filter.rs` and the books-page clause compiler. Include and Exclude work as for the other fields. Stats exclusions refuse a Status clause when they are saved (422), since a per-reader status would feed back into the stats. On iOS the clause is answered by the server, like a Shelf clause.
- **`reading_sql`:**
  - counts `rereading` with `finished` and keeps `dnf` apart;
  - `series_progress::row_if_in_progress` requires a reading, rereading or finished book;
  - `next_book` skips `dnf`, except when the book it starts from is `rereading`: then it returns the next book in the series whatever its status.
- **The resume query** keeps rows whose status is NULL, `reading` or `rereading`.
- **The spoiler gate:** web `ReviewsTab.tsx` and iOS `ReviewViews.swift` switch from `status == finished` to "has a finished read". The server exposes this as `has_finished_read` on `ReadStatusRecord`, so clients don't fetch the list of reads.

### Stats

`FINISHED_EVENTS` keeps its `(book_uuid, finished_at)` shape. Its second arm reads `reading_attempts WHERE outcome = 'finished' AND deleted_at IS NULL AND ended_at IS NOT NULL` in place of `book_read_status`. Undated finished reads stay out of every count, as a finish with no `finished_at` does today. The `kept!` exclusions and `live_finished_events` apply unchanged, so household stats follow automatically.

### Migration and backfill

One migration, `NNNN_reading_attempts.sql`, taking the next free number at PR time per rule 06:
1. Rebuild `book_read_status` with the six-value `CHECK`, copying every row.
2. Create `reading_attempts` and its indexes.
3. Backfill, in pure SQL:
   - **Each `finished` row** becomes a finished read with `ended_at = finished_at`, and `started_at` set to the earlier of the reader's first `reading_sessions` / `listening_sessions.started_at` and their first `reading_progress_slots` slot × 900. It stays NULL when neither exists or when the result is later than `finished_at`.
   - **Each `reading` row** becomes an open read with the same `started_at`, and `furthest_percent` set from the reader's current `reading_progress.progress_percent`.
   - `origin` is `migration`.

The migrator records the version, so this runs exactly once. Journal entries at 100% are left untouched.

### Merge

- `reading_attempts` joins `RETARGET_TABLES`.
- When both books have an open read for the same reader, the earlier-started one is closed as DNF (`ended_at` = merge time, `origin` kept) before the retarget, so the one-open index holds. `curation` records that read's id so undo can reopen it.
- Undo moves each read back by the ledger the merge wrote, then rewrites both summary rows.

### MCP

- `book_read_status`, and `get_book` with `include=read_status`, gain `reading_status`, `has_finished_read` and `reads`, from the new GET route.
- The views live in `mcp/src/tools/read/views.rs`.
- Every tool stays read-only.

## Risks / Trade-offs

- [A book that opens already at its end doesn't finish until the reader turns onto the end again] → This is accepted. It only happens after an unticked Reread, and it stops a finish being counted with no reading.
- [Removing an open read with no reading in it drops its start time] → Nothing was read in it, so there is nothing to keep.
- [iOS predicts reads offline and can be wrong] → Another device can add activity that turns a removal into a DNF, or already have a read open. The server's answer replaces the prediction on revalidation.
- [Tombstones grow forever] → One small row per deleted handle. A later change can prune old ones once no outbox can still hold them.
- [Backfilled start times are a best guess, and this change has no way to edit them] → They only matter for which sessions show under a read. Editing dates is the follow-up proposal.
- [Choosing Unread no longer takes a finish out of stats, unlike today] → This is accepted: a finished read is history, and the status only says where the reader is now. Deleting the read in the reading log takes it out. Release notes call out the change.
- [A Kobo `ReadyToRead` no longer marks a book unread] → A Kobo reports ReadyToRead for any book it hasn't opened, so it can't mean the reader chose Unread. `docs/kobo.md` documents it.
- [Every writer now rewrites a summary row and may touch `reading_attempts`, including each position write] → The work is a few indexed lookups inside a transaction the writer already holds. The tests cover a position write's statement count staying constant.
- [Old clients see DNF as `reading`, so an old iOS app shows a DNF book on its Continue rail until it updates] → This is accepted, and limited by the issue to retire the field.
- [The rules engine is the riskiest part] → `derive` is pure and table-tested. Every scenario in the `reading-status` spec becomes a named test in `db/src/read_status/tests/`.

## Migration Plan

1. Ship as a stack, each layer releasable on its own:
   - **`-1`:** db (migration, rules engine, backfill, merge, deletes and tombstones), shared, the REST routes including the reading-log routes, MCP and `just openapi-gen`. The existing clients keep working through `status`.
   - **`-2`:** Kobo and KOReader mappings and the plugin.
   - **`-3`:** filters, series and Continue, and stats (server side).
   - **`-4`:** web, the reading log included.
   - **`-5`:** iOS, the reading log and offline deletes included.
2. Rollback means restoring the pre-upgrade backup the operator took, since migrations are forward-only. The release notes say to back up before upgrading.
3. After `-5` ships, file the issue to retire `status` and `ReadStatus` from the wire.

## Open Questions

- The exact look of the status menu, the Reread prompt, the Status filter chips, the reads line and the reading log. These come from the Figma comps, and don't change the spec or the tasks.
