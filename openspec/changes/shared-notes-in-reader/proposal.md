# Proposal

## Why

Readers asked to see each other's highlights while they read, and pointed to Wattpad. Shared notes exist, but the `shared-notes` spec keeps them out of the EPUB reader. A clubmate's comment on the paragraph you are reading shows only on the book page and the club page.

## What Changes

- **BREAKING (spec):** this change removes "Shared notes have no replies and stay out of the reader". Notes stay one-way, with no replies, likes or notifications.
- **Notes on the screen are marked.** On web and iOS, the EPUB reader marks every note shared with the reader, through one of their clubs or with everyone, when its passage is on the screen. Private highlights never show to anyone. The EPUB reader asks the server for notes up to the end of its screen, so notes further on never reach the device. The server saves nothing about the screen.
- **One kind of mark.** A mark is a dotted line in one neutral colour, whoever wrote the note and however many readers noted the words. Notes that overlap or touch share one unbroken line. Marks show over the reader's own highlights too, commented or not.
- **One tap per line.** A tap lists every note on the line, with the passage under the tap first. Comments are grouped by passage, and readers who highlighted without commenting share one line of names. The reader's own comment comes last, and on iOS its colours and actions stay in view while the other notes scroll.
- **Matching and loading.** The EPUB reader marks a note only where the open file's text matches its passage. It loads notes in the background without delaying the page, and marks none offline.
- **A choice of whose notes.** "Others' notes" is an account setting with three options: "None", "Book clubs" and "Everyone", which is the default. Readers change it from the EPUB reader's display settings or from account settings, and it affects only the EPUB reader.
- **Open in book.** Other readers' notes on the book page's Highlights tab and the club Notes tab offer Open in book.
- **Unchanged:** sharing defaults, the audiences, the unlock rule outside the EPUB reader (see `exact-shared-note-unlock`), Kobo and KOReader isolation, and MCP tools. Android follows when it gets shared notes.

Design reference: the Figma comps in Feature Proposals, page "Others' Notes in the Reader", Direction A (https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=226-4917).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `shared-notes`: the EPUB reader marks other readers' notes, under new requirements for the screen, marks, taps, the list, matching, loading and whose notes show. "Locked notes show only as a count" allows a note on the screen, and club cards offer Open in book on clubmates' notes.
- `book-highlights`: other readers' unlocked notes on the Highlights tab offer Open in book.

## Impact

- **Server:**
  - `GET /api/books/{uuid}/shared-notes` takes the EPUB reader's end-of-screen CFI (`db/src/shared_notes/gating.rs`, `server/src/backend/shared_notes.rs`).
  - A `users` column and an `/api/account/*` route hold the "Others' notes" choice, returned on `UserSummary`.
  - `shared/` wire types change, then `just openapi-gen`.
- **Web (`frontend-js/`):**
  - The EPUB reader glue (`src/vendor/reader/epub-reader-glue.js`), `pages/Reader/` for fetching, marks and the web reader's first tap popover, and the Aa panel.
  - Settings › Preferences, `api/sharedNotes.ts`, `pages/BookDetail/HighlightCard.tsx` and `pages/Club/ClubNotes.tsx`.
- **iOS (`omnibus-ios/`):**
  - The EPUB reader glue (`Reader/Web/epub-reader-glue.js`), `ReaderWebView.swift`, `ReaderView.swift`, `AnnotationMenu.swift` and the Reading sheet.
  - Account › User settings, `Features/BookDetail/` and `Features/Clubs/`.
- **Docs:** `site/src/docs/shared-notes.html`, `highlights-and-bookmarks.html` and `clubs.html`.
- **Figma:** fold Direction A into Core once it ships.
- Tracked by #3372 (server), #3373 (web), #3374 (iOS) and #3375 (docs), part of epic #3370.
