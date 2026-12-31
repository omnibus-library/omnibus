-- The books a club reads: one current book (finished_at NULL) and its history.
-- `book_uuid` soft-references `books.uuid` (no FK), so a rescan or merge never
-- wipes a club's history; the merge retargets it. The partial unique index
-- makes "one current book per club" a database fact. The same book may be
-- read again later, so nothing else is unique.
CREATE TABLE club_books (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    club_id     INTEGER NOT NULL REFERENCES clubs(id) ON DELETE CASCADE,
    book_uuid   TEXT    NOT NULL,
    started_by  INTEGER REFERENCES users(id) ON DELETE SET NULL,
    started_at  INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    finished_at INTEGER
);

CREATE UNIQUE INDEX idx_club_books_current ON club_books(club_id) WHERE finished_at IS NULL;
CREATE INDEX idx_club_books_club ON club_books(club_id, finished_at);
CREATE INDEX idx_club_books_book ON club_books(book_uuid);

-- A club's up-next list: members suggest, the owner orders. A book is on the
-- list at most once. A suggestion outlives its author's membership and is
-- shown under their name; it loses the name only if their account goes.
CREATE TABLE club_suggestions (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    club_id      INTEGER NOT NULL REFERENCES clubs(id) ON DELETE CASCADE,
    book_uuid    TEXT    NOT NULL,
    suggested_by INTEGER REFERENCES users(id) ON DELETE SET NULL,
    position     INTEGER NOT NULL,
    created_at   INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    UNIQUE (club_id, book_uuid)
);

CREATE INDEX idx_club_suggestions_book ON club_suggestions(book_uuid);
