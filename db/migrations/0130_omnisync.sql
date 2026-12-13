-- Omnisync word-level maps: one row per generation request or finished map.
-- A book holds at most one queued-or-running request and at most one ready
-- map (the partial unique indexes); a regeneration runs beside the ready map
-- and replaces it only once finished. `book_id` cascades, so a deleted book
-- takes its maps along. The file ids are deliberately not foreign keys: a
-- changed file re-creates its `book_files` row, and the map must then read
-- "out of date" rather than vanish. Snapshots are `(scan_key, etag)` JSON.
-- The admin switch and model state live in the `settings` key/value table.
CREATE TABLE omnisync_maps (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    book_id         INTEGER NOT NULL REFERENCES books(id) ON DELETE CASCADE,
    ebook_file_id   INTEGER NOT NULL,
    ebook_snapshot  TEXT    NOT NULL,
    audio_source    TEXT    NOT NULL CHECK (audio_source IN ('all', 'file')),
    audio_file_ids  TEXT    NOT NULL,
    audio_snapshot  TEXT    NOT NULL,
    audio_seconds   REAL    NOT NULL DEFAULT 0,
    model_id        TEXT,
    status          TEXT    NOT NULL CHECK (status IN ('queued', 'running', 'ready', 'failed')),
    coverage        REAL,
    progress        REAL    NOT NULL DEFAULT 0,
    error           TEXT,
    requested_by    INTEGER REFERENCES users(id) ON DELETE SET NULL,
    requested_at    INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    started_at      INTEGER,
    finished_at     INTEGER
);

CREATE UNIQUE INDEX idx_omnisync_maps_pending ON omnisync_maps(book_id)
    WHERE status IN ('queued', 'running');
CREATE UNIQUE INDEX idx_omnisync_maps_ready ON omnisync_maps(book_id) WHERE status = 'ready';
CREATE INDEX idx_omnisync_maps_queue ON omnisync_maps(status, requested_at, id);

-- One matched sentence of a map. Audio positions are per file: the file the
-- sentence starts in, and seconds from that file's start. `words` packs each
-- word's offset from `char_start` and start from `audio_start` (see
-- `db::omnisync::words`).
CREATE TABLE omnisync_segments (
    map_id         INTEGER NOT NULL REFERENCES omnisync_maps(id) ON DELETE CASCADE,
    spine_index    INTEGER NOT NULL,
    char_start     INTEGER NOT NULL,
    char_end       INTEGER NOT NULL,
    audio_file_id  INTEGER NOT NULL,
    audio_start    REAL    NOT NULL,
    audio_end      REAL    NOT NULL,
    confidence     REAL    NOT NULL,
    words          BLOB    NOT NULL,
    PRIMARY KEY (map_id, spine_index, char_start)
) WITHOUT ROWID;

CREATE INDEX idx_omnisync_segments_audio
    ON omnisync_segments(map_id, audio_file_id, audio_start);
