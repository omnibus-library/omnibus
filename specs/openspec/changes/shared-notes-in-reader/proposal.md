# Proposal

## Why

Readers asked to see each other's highlights while they read, and pointed to Wattpad. Readers can already share highlights, but the `shared-notes` spec keeps them out of the EPUB reader. What a clubmate wrote on the paragraph you are reading shows only on the book page and the club page.

## What Changes

In this change, a **highlight** is a marked passage, the reader's own or anyone's, and a **note** is the words someone wrote on it, if any. The shipped apps and the current specs still call another reader's highlight a "note". #3395 changes that first. API names such as `/shared-notes` and `SharedNote` stay.

- **BREAKING (spec):** this change removes "Shared notes have no replies and stay out of the reader". Shared highlights stay one-way, with no replies, likes or notifications.
- **Highlights on the screen are marked.** On web and iOS, the EPUB reader marks every highlight shared with the reader, through one of their clubs or with everyone, when its passage is on the screen. Private highlights never show to anyone. The EPUB reader asks the server for highlights up to the end of its screen, so those further on never reach the device. The server saves nothing about the screen.
- **One kind of mark.** A mark is a dotted line in one neutral colour, whoever made the highlight and however many readers highlighted the words. Highlights that overlap, or touch within a paragraph, share one unbroken line. Marks show over the reader's own highlights too, with or without a note.
- **One tap per line.** A tap lists every highlight on the line, with the passage under the tap first. Notes are grouped by passage, and readers who wrote none share one line of names. The reader's own note comes last, and on iOS its colours and actions stay in view while the other notes scroll.
- **Highlighting over a mark.** Holding, dragging or double-clicking on a dotted line selects text as it does anywhere else, and doesn't open the list.
- **Matching and loading.** The EPUB reader marks a highlight only where the open file's text matches its passage. It loads shared highlights in the background without delaying the page, and marks none offline.
- **A choice of whose highlights.** "Others' highlights" is an account setting with three options: "None", "Book clubs" and "Everyone", which is the default. Readers change it from the EPUB reader's display settings or from account settings, and it affects only the EPUB reader.
- **Open in book.** Other readers' highlights on the book page's Highlights tab and the club page offer Open in book.
- **Unchanged:** sharing defaults, the audiences, the unlock rule outside the EPUB reader (see `exact-shared-note-unlock`), Kobo and KOReader isolation, and MCP tools. Android follows when it gets shared highlights.

Design reference: the Figma comps in Feature Proposals, page "Others' Highlights in the Reader", Direction A (https://www.figma.com/design/LmlMVf6VyJbTaRbSjdkIyf/Feature-Proposals?node-id=226-4917).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `shared-notes`: the EPUB reader marks other readers' highlights, under new requirements for the screen, marks, taps, selecting text, the list, matching, loading and whose highlights show. "Locked notes show only as a count" allows a highlight on the screen, and club cards offer Open in book on clubmates' highlights.
- `book-highlights`: other readers' unlocked highlights on the Highlights tab offer Open in book.

## Impact

- **Server:**
  - `GET /api/books/{uuid}/shared-notes` takes the EPUB reader's end-of-screen CFI (`db/src/shared_notes/gating.rs`, `server/src/backend/shared_notes.rs`).
  - A `users` column and an `/api/account/*` route hold the "Others' highlights" choice, returned on `UserSummary`.
  - `shared/` wire types change, then `just openapi-gen`.
- **Web (`frontend-js/`):**
  - The EPUB reader glue (`src/vendor/reader/epub-reader-glue.js`), `pages/Reader/` for fetching, marks and the web reader's first tap popover, and the Aa panel.
  - Settings › Preferences, `api/sharedNotes.ts`, `pages/BookDetail/HighlightCard.tsx` and `pages/Club/ClubNotes.tsx`.
- **iOS (`omnibus-ios/`):**
  - The EPUB reader glue (`Reader/Web/epub-reader-glue.js`), `ReaderWebView.swift`, `ReaderView.swift`, `AnnotationMenu.swift` and the Reading sheet.
  - Account › User settings, `Features/BookDetail/` and `Features/Clubs/`.
- **Docs:** `site/src/docs/shared-notes.html`, `highlights-and-bookmarks.html` and `clubs.html`.
- **Figma:** fold Direction A into Core once it ships.
- Tracked by #3372 (server), #3373 (web), #3374 (iOS) and #3375 (docs), part of epic #3370. The wording in the shipped apps is #3395, which ships first.
