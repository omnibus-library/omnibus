-- A public link to one reader's review: whoever holds the token can read the
-- review's stars and text, never its notes. One link per review, keyed on the
-- review row rather than on a book uuid, so it follows the row through a merge's
-- retarget and the cascade removes it with the row: a deleted review, or the
-- redundant copy a merge drops, takes its link with it. `db::reviews` removes the
-- link of a review left holding only notes.
--
-- The token is stored as minted, not hashed, so the reader can copy the same
-- link again; it opens nothing the review itself doesn't say.
CREATE TABLE review_shares (
    review_id  INTEGER PRIMARY KEY REFERENCES reviews(id) ON DELETE CASCADE,
    token      TEXT    NOT NULL UNIQUE,
    created_at INTEGER NOT NULL DEFAULT (strftime('%s','now'))
);
