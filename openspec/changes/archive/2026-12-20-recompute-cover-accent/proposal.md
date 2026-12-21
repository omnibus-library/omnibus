# Proposal

## Why

A book's color (the tint behind its detail page, its plate, its series band) is pulled from its cover only when the scanner parses the book's file. A cover set any other way (an uploaded cover, a cover found by a metadata lookup for a book with no file, a cover a merge adopts) leaves the color stale or empty. When it's empty, the apps invent a color from the title, so a gold cover can sit on a purple page. In prod, 87 books with a cover had no color and had to be fixed by hand.

## What Changes

- A book's color is recomputed from the cover it shows whenever that cover changes: an uploaded cover, a cleared upload, a new book with no file whose cover comes from a lookup, and a merge that adopts a cover.
- A library scan fills in the color of any book that shows a cover but has none, so books already missing one heal by themselves.
- A rescan of a book with an uploaded cover keeps the uploaded cover's color instead of going back to the file's embedded cover.

## Capabilities

### New Capabilities
- `book-cover-color`: the color each book is drawn in, and how it follows the book's cover.

### Modified Capabilities

## Impact

- `db`: the cover override writes and clears in `metadata_overrides`, the creation of books with no file in `physical`, the merge cover adoption, the ebook and audiobook sync updates, and the indexer backfill that runs after a scan.
- `server`: no route or wire change. `accent` on book records simply stops being stale or empty.
- Clients: no change. They already draw from `accent` and only fall back to a title hue when it's empty.
