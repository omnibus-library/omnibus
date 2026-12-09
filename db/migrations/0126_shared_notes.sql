-- Who may see a highlight: only its author (`private`), one club the author is
-- in (`club`, naming `audience_club_id`), or every reader (`everyone`). Every
-- existing and device-synced highlight starts private.
--
-- `book_position_bp` is where the passage ends, in basis points of the whole
-- book (0..=10000), rounded up and computed by the server once, when the
-- highlight is shared; a note unlocks for a reader whose furthest position
-- reaches it. NULL while the highlight is private.
--
-- `by_assistant` marks a note the user's assistant wrote through MCP.
--
-- None of these touch `updated_at`, which Kobo and KOReader change detection
-- read: sharing a highlight must never look like an edit to a device.
ALTER TABLE annotations ADD COLUMN audience TEXT NOT NULL DEFAULT 'private'
    CHECK (audience IN ('private', 'club', 'everyone'));
ALTER TABLE annotations ADD COLUMN audience_club_id INTEGER REFERENCES clubs(id) ON DELETE SET NULL;
ALTER TABLE annotations ADD COLUMN book_position_bp INTEGER;
ALTER TABLE annotations ADD COLUMN by_assistant INTEGER NOT NULL DEFAULT 0;

-- Shared-note reads look up every shared row on one book.
CREATE INDEX idx_annotations_shared ON annotations(book_uuid, audience) WHERE audience <> 'private';

-- Deleting a club hands its notes back to their authors, in the same statement.
CREATE TRIGGER clubs_deleted_unshare_notes BEFORE DELETE ON clubs
BEGIN
    UPDATE annotations
    SET audience = 'private', audience_club_id = NULL, book_position_bp = NULL
    WHERE audience_club_id = OLD.id;
END;
