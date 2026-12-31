-- The reader's place in basis points of the whole book (0..=10000), floored,
-- beside the whole percent. Shared highlights unlock against it, so one opens
-- as soon as the reader passes it rather than at the next whole percent.
--
-- NULL when the write's own place is no finer than a whole percent (a Kobo
-- bookmark, the KOReader plugin, a page anchor), when the server couldn't place
-- the CFI, and on every audio row. Readers of it fall back to the percent, so
-- rows from before this column need no backfill.
ALTER TABLE reading_progress ADD COLUMN progress_bp INTEGER
    CHECK (progress_bp IS NULL OR progress_bp BETWEEN 0 AND 10000);
