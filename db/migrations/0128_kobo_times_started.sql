-- The highest `StatusInfo.TimesStartedReading` a reader's Kobos have reported for
-- a book, beside the other Kobo counters on its epub position row. A count that
-- rises past it on a finished book is the device starting the book again, which
-- opens a reread. NULL until a Kobo first reports one: a first sighting is never
-- evidence. Kept as the highest seen, not the last, so two Kobos with different
-- counts can't read each other's as a restart.
ALTER TABLE reading_progress ADD COLUMN kobo_times_started_reading INTEGER
    CHECK (kobo_times_started_reading IS NULL OR kobo_times_started_reading >= 0);
