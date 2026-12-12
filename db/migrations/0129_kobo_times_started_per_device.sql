-- Each Kobo's own `StatusInfo.TimesStartedReading` for a book, on that device's
-- sync row. A count that rises past the one the same device last sent, on a
-- finished book, is that device starting the book again. NULL until the device
-- first reports one: a first sighting is never evidence.
--
-- Replaces `reading_progress.kobo_times_started_reading` (0128), the highest
-- count across a reader's Kobos, which hid a reread on any Kobo whose count sat
-- below another's. Its values can't be split by device, so they are dropped.
ALTER TABLE kobo_books_sync ADD COLUMN times_started_reading INTEGER
    CHECK (times_started_reading IS NULL OR times_started_reading >= 0);

ALTER TABLE reading_progress DROP COLUMN kobo_times_started_reading;
