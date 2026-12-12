-- Reading statuses: every read of a book becomes its own row, and the status is
-- worked out from those rows.
--
-- `reading_attempts` holds one row per read: a start, an end and an outcome
-- (NULL while open, else 'finished' or 'dnf'). `book_read_status` stays as the
-- cached summary every list query joins, rebuilt so its CHECK takes all six
-- statuses, plus the reader's last explicit Unread / Want to read (`chosen`),
-- which the derivation needs once a delete removes the read that overrode it.
-- `db::read_status` is the only writer of either table.

-- --- book_read_status, rebuilt with the six-status CHECK --------------------
-- SQLite can't change a CHECK in place (0047 is the model). Nothing references
-- this table, so the drop cascades into nothing.
CREATE TABLE book_read_status_new (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id      INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    book_uuid    TEXT    NOT NULL,                     -- soft ref: no FK, no CASCADE
    status       TEXT    NOT NULL CHECK (status IN
                     ('unread', 'want_to_read', 'reading', 'rereading', 'finished', 'dnf')),
    updated_at   INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    finished_at  INTEGER,             -- the latest finished read's end, only while 'finished'
    auto_started INTEGER NOT NULL DEFAULT 0,
    chosen       TEXT    CHECK (chosen IN ('unread', 'want_to_read')),
    chosen_at    INTEGER,
    started_at   INTEGER,             -- the open read's start, only while reading/rereading
    stopped_at   INTEGER,             -- the latest DNF read's end, only while 'dnf'
    read_count   INTEGER NOT NULL DEFAULT 0,           -- reads not deleted
    UNIQUE (user_id, book_uuid)
);
INSERT INTO book_read_status_new
    (id, user_id, book_uuid, status, updated_at, finished_at, auto_started)
SELECT id, user_id, book_uuid, status, updated_at, finished_at, auto_started
  FROM book_read_status;
DROP TABLE book_read_status;
ALTER TABLE book_read_status_new RENAME TO book_read_status;
CREATE INDEX idx_book_read_status_book ON book_read_status(book_uuid);

-- --- reads ------------------------------------------------------------------
CREATE TABLE reading_attempts (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id          INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    book_uuid        TEXT    NOT NULL,           -- soft reference, like book_read_status
    started_at       INTEGER,                    -- unix seconds, NULL = unknown
    ended_at         INTEGER,                    -- NULL while open, or an undated close
    outcome          TEXT CHECK (outcome IN ('finished', 'dnf')),  -- NULL = open
    furthest_percent INTEGER CHECK (furthest_percent BETWEEN 0 AND 100),
    last_activity_at INTEGER,                    -- NULL until reading lands in the open read
    client_id        TEXT,                       -- the read handle a device minted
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
-- `merge::transaction` retargets by `book_uuid` alone.
CREATE INDEX reading_attempts_book_uuid ON reading_attempts(book_uuid);
CREATE UNIQUE INDEX reading_attempts_client
    ON reading_attempts(user_id, client_id) WHERE client_id IS NOT NULL;

-- Handles of deleted reads, so a write queued before the delete can't bring one back.
CREATE TABLE reading_attempt_tombstones (
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client_id  TEXT    NOT NULL,
    deleted_at INTEGER NOT NULL,
    PRIMARY KEY (user_id, client_id)
);

-- --- where each sitting's percent started ----------------------------------
-- A read on a finished or DNF book reopens when a sitting gains a point over
-- where it began. NULL on the rows already here reads as "equal to
-- sitting_max_percent": no gain.
ALTER TABLE reading_progress_marks ADD COLUMN sitting_base_percent INTEGER;

-- --- backfill ---------------------------------------------------------------
-- Each finished status becomes one finished read ending at its finish time, and
-- each reading status one open read. A read starts at the reader's earliest
-- session or ledger slot for the book, unknown when there is none, or when that
-- is later than the finish.
INSERT INTO reading_attempts
    (user_id, book_uuid, started_at, ended_at, outcome, furthest_percent,
     last_activity_at, origin, created_at, updated_at)
SELECT rs.user_id,
       rs.book_uuid,
       CASE WHEN rs.status = 'finished' AND fa.first_at > rs.finished_at THEN NULL
            ELSE fa.first_at END,
       CASE WHEN rs.status = 'finished' THEN rs.finished_at END,
       CASE WHEN rs.status = 'finished' THEN 'finished' END,
       CASE WHEN rs.status = 'reading' THEN
           (SELECT MIN(MAX(rp.progress_percent, 0), 100) FROM reading_progress rp
             WHERE rp.user_id = rs.user_id AND rp.book_uuid = rs.book_uuid
               AND rp.format = 'epub')
       END,
       CASE WHEN rs.status = 'reading' AND fa.first_at IS NOT NULL THEN rs.updated_at END,
       'migration',
       rs.updated_at,
       rs.updated_at
  FROM book_read_status rs
  LEFT JOIN (
      SELECT user_id, book_uuid, MIN(t) AS first_at FROM (
          SELECT user_id, book_uuid, started_at AS t FROM reading_sessions
          UNION ALL
          SELECT user_id, book_uuid, started_at FROM listening_sessions
          UNION ALL
          SELECT user_id, book_uuid, slot * 900 FROM reading_progress_slots
      ) GROUP BY user_id, book_uuid
  ) fa ON fa.user_id = rs.user_id AND fa.book_uuid = rs.book_uuid
 WHERE rs.status IN ('finished', 'reading');

UPDATE book_read_status
   SET read_count = 1,
       started_at = CASE WHEN status = 'reading' THEN
           (SELECT ra.started_at FROM reading_attempts ra
             WHERE ra.user_id = book_read_status.user_id
               AND ra.book_uuid = book_read_status.book_uuid)
       END
 WHERE status IN ('finished', 'reading');

-- An Unread the reader set stays their choice.
UPDATE book_read_status
   SET chosen = 'unread', chosen_at = updated_at
 WHERE status = 'unread';
