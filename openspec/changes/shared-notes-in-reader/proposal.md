# Proposal

## Why

Readers asked to see each other's highlights while they read, and pointed to Wattpad. Shared notes exist, but `shared-notes` keeps them out of the reader: a clubmate's comment on the paragraph in front of you is only on the book page and the club page. Reading together means seeing it on the page.

## What Changes

- **BREAKING (spec):** "Shared notes have no replies and stay out of the reader" goes. Notes stay one-way, with no replies, likes or notifications.
- **Notes on the screen are marked.** In the EPUB reader on web and iOS, every note shared with the reader, with a club of theirs or with everyone, is marked on the page when its passage is on the screen. Private highlights never show to anyone. The reader asks the server about its current screen, and notes further on never reach the device. Nothing about the screen is saved.
- **Marks and taps.** One dotted mark per stretch of noted words, never stacked, in the colour of the newest note there. A tap lists the notes covering the tapped word: author, audience, the assistant mark, comment. On iOS, the reader's own highlight with a comment hides a mark beneath its line.
- **Safe by default.** A note is marked only where the open file's text matches its passage. Notes load in the background, never delay the page, and are absent offline.
- **A switch.** "Others' notes" is an account setting, on by default, set from the reader's display settings or account settings. It affects only the reader.
- **Open in book** on other readers' notes, from the book page's Highlights tab and the club Notes tab.
- **Unchanged:** sharing defaults, the audiences, the unlock rule outside the reader (see `exact-shared-note-unlock`), Kobo and KOReader isolation, and MCP tools. Android follows when it gets shared notes.

Design reference: the Figma comps in Feature Proposals, page "Others' Notes in the Reader", Direction A (https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=226-4917).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `shared-notes`: other readers' notes are marked in the reader, with the reader-side rules (screen, marks, taps, matching, loading, the switch). "Locked notes show only as a count" allows a note on screen, and club cards offer Open in book on clubmates' notes.
- `book-highlights`: other readers' unlocked notes on the Highlights tab offer Open in book.

## Impact

- **Server:**
  - `GET /api/books/{uuid}/shared-notes` takes the reader's end-of-screen CFI (`db/src/shared_notes/gating.rs`, `server/src/backend/shared_notes.rs`).
  - A `users` column and an `/api/account/*` route for the switch, returned on `UserSummary`.
  - `shared/` wire types, then `just openapi-gen`.
- **Web (`frontend-js/`):**
  - The reader glue (`src/vendor/reader/epub-reader-glue.js`), `pages/Reader/` (fetching, marks, a first tap popover), and the Aa panel.
  - Settings › Preferences, `api/sharedNotes.ts`, `pages/BookDetail/HighlightCard.tsx` and `pages/Club/ClubNotes.tsx`.
- **iOS (`omnibus-ios/`):**
  - The reader glue (`Reader/Web/epub-reader-glue.js`), `ReaderWebView.swift`, `ReaderView.swift`, `AnnotationMenu.swift` and the Reading sheet.
  - Account › User settings, `Features/BookDetail/` and `Features/Clubs/`.
- **Docs:** `site/src/docs/shared-notes.html`, `highlights-and-bookmarks.html` and `clubs.html`.
- **Figma:** fold Direction A into Core once shipped.
- Tracked by #3372 (server), #3373 (web), #3374 (iOS) and #3375 (docs), part of epic #3370.
