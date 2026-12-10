-- Who may see a highlight: only its author (`private`), one or more clubs the
-- author is in (`club`, listed in `annotation_clubs`), or every reader
-- (`everyone`). Every existing and device-synced highlight starts private.
-- `everyone` and `private` never carry club links.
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
ALTER TABLE annotations ADD COLUMN book_position_bp INTEGER;
ALTER TABLE annotations ADD COLUMN by_assistant INTEGER NOT NULL DEFAULT 0;

-- The clubs a `club` highlight is shared with. Deleting the highlight or the
-- club deletes the link.
CREATE TABLE annotation_clubs (
    annotation_id INTEGER NOT NULL REFERENCES annotations(id) ON DELETE CASCADE,
    club_id       INTEGER NOT NULL REFERENCES clubs(id) ON DELETE CASCADE,
    PRIMARY KEY (annotation_id, club_id)
) WITHOUT ROWID;
CREATE INDEX idx_annotation_clubs_club ON annotation_clubs(club_id);

-- Shared-note reads look up every shared row on one book.
CREATE INDEX idx_annotations_shared ON annotations(book_uuid, audience) WHERE audience <> 'private';

-- Deleting a club hands back to their authors, in the same statement, the
-- notes it was the last club of; notes shared with other clubs too keep them.
-- The cascade then drops the deleted club's links.
CREATE TRIGGER clubs_deleted_unshare_notes BEFORE DELETE ON clubs
BEGIN
    UPDATE annotations
    SET audience = 'private', book_position_bp = NULL
    WHERE audience = 'club'
      AND id IN (SELECT annotation_id FROM annotation_clubs WHERE club_id = OLD.id)
      AND NOT EXISTS (SELECT 1 FROM annotation_clubs o
                      WHERE o.annotation_id = annotations.id AND o.club_id <> OLD.id);
END;

-- A member who leaves or is removed takes their notes out of that club: its
-- links on their highlights go, and a note it was the last club of goes back
-- to being only theirs.
CREATE TRIGGER club_members_deleted_unshare_notes AFTER DELETE ON club_members
BEGIN
    UPDATE annotations
    SET audience = 'private', book_position_bp = NULL
    WHERE user_id = OLD.user_id AND audience = 'club'
      AND id IN (SELECT annotation_id FROM annotation_clubs WHERE club_id = OLD.club_id)
      AND NOT EXISTS (SELECT 1 FROM annotation_clubs o
                      WHERE o.annotation_id = annotations.id AND o.club_id <> OLD.club_id);
    DELETE FROM annotation_clubs
    WHERE club_id = OLD.club_id
      AND annotation_id IN (SELECT id FROM annotations WHERE user_id = OLD.user_id);
END;
