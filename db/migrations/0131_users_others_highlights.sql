-- Whose shared highlights the EPUB reader marks on the page: nobody's, those
-- shared with a book club the reader is in, or those and ones shared with
-- everyone. On the account, so it holds on every device; everyone by default.
ALTER TABLE users ADD COLUMN others_highlights TEXT NOT NULL DEFAULT 'everyone'
    CHECK (others_highlights IN ('none', 'clubs', 'everyone'));
