-- The shelves each reader has favorited: the set the Library page's shelf row
-- lists. Private to the reader, so a row names only who set it. Visibility is
-- checked on read, not here: a favorite on a shelf that went private is kept
-- and shows again once the shelf is public. Deleting the shelf or the reader
-- removes the row.
CREATE TABLE shelf_favorites (
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    shelf_id   INTEGER NOT NULL REFERENCES shelves(id) ON DELETE CASCADE,
    created_at INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    PRIMARY KEY (user_id, shelf_id)
);

-- The primary key leads on user_id; this serves the shelf-side cascade.
CREATE INDEX idx_shelf_favorites_shelf ON shelf_favorites(shelf_id);

-- Every existing reader keeps the shelves they own on their row, empty ones
-- included. A wishlist shelf the boot sweep has yet to remove stays off.
INSERT INTO shelf_favorites (user_id, shelf_id)
SELECT owner_user_id, id FROM shelves WHERE kind <> 'wishlist';
