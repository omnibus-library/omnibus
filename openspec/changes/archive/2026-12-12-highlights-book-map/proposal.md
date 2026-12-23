# Proposal

## Why

The Highlights tab lists every passage as one long column of quote cards. That reads well at a dozen highlights and breaks down at hundreds: there is no way to search, filter by colour, or see where in the book the passages fall. Book clubs (the `add-book-clubs` change) are about to add other readers' notes and a shareable audience to every highlight, and this tab has no room to show them without the spoiler rules leaking positions.

## What Changes

- **Book map.** The tab opens with a map: one column per table-of-contents entry, sized by its share of the book. Each chapter's highlights are drawn in their colours, as dots up to a count limit and as bars beyond it, and a "You · N%" marker sits at the reader's current position.
- **Chapters.** Highlights group into chapter rows, each with a count and a colour-mix bar, followed by a "N more chapters, no highlights yet" row. With fewer than 30 highlights every chapter starts open; with 30 or more, the nearest chapter with highlights at or before the reader does, and that chapter comes first with the rest folded into one "N other chapters" row. A **By chapter / All** switch swaps the rows for one sortable list (book order, newest, oldest, colour, notes first).
- **Search** matches passage text and a note's displayed text, never spoiler text or link addresses, with a passages / notes / both scope. Matches are marked in place. While searching, the map shows per-chapter match counts and dims the rest, and one line sums it up ("14 matches in 7 chapters").
- **Colour filter.** One tap for All or one of amber, rose, blue, green and violet. The chips name the colours, so the map has no legend, and the tab carries no captions explaining itself.
- **Books without a table of contents** fall back to sections. A PDF uses its outline, else page ranges. A single-document book shows a plain list with no map. Highlights that can't be placed go in an "Unplaced" group, and PDF highlights in an EPUB-and-PDF book go in a "PDF pages" group.
- **Card actions.** Actions sit on the meta line. "Open in book" is visible at rest on a fine pointer, with Quote card, Copy and a menu (recolour, delete) showing beside it on hover or focus; on a phone only a ⋯ button shows, and its sheet leads with "Open in book". Delete keeps today's confirm and failure handling, and Quote card and Copy are disabled when a highlight has no text.
- **Clubs.** Audience tags and "who can see it" on your own highlights. Clubmates' unlocked notes appear in their chapter and in search results, marked on the map with avatars (up to three, then "+N"). Notes still ahead of you show as one line after the last chapter, never on the map. Each highlight has one audience. A select mode shares, recolours or deletes many highlights at once. A reader with no club, nothing shared and no shared notes sees none of this. This adds clubmates' unlocked notes to the Highlights tab, as `add-book-clubs` allows.
- **Web and iOS.** iOS ships the map in OMNI-3235, binding the requirements marked iOS; Android keeps its current Highlights list, and a follow-up change brings the map to it.
- **No REST API change.** The client starts mapping the highlight fields it already receives (`spine_index`, `chapter_title`, `percent_through_book`) and calls the existing `GET /api/ebooks/{uuid}/chapters` for books without an EPUB table of contents. Club data comes from the routes `add-book-clubs` adds.

Design reference: Figma, Omnibus Web · Books & Browse → Book Details → "Proposal 2 · Book Map" (section node `192:5205`): https://www.figma.com/design/dj1HQ23CJPY5zuFsgR1912/?node-id=192-5205

Depends on: `move-journal-to-reviews`, which removes the journal from this tab and names it "Highlights". The club parts depend on `add-book-clubs` (#3194).

## Capabilities

### New Capabilities
- `book-highlights`: what a book page's Highlights tab shows and how a reader finds, filters and acts on highlights in it: their own, and, with clubs, other readers' unlocked notes.

### Modified Capabilities

None. The shared-note audience, unlock and lock rules stay owned by `add-book-clubs`' `shared-notes` capability; this change only says how the tab presents them.

## Impact

- Web: `frontend-js/src/api/` (`toHighlight`'s new fields and a client call for the chapters endpoint), and `frontend-js/src/pages/BookDetail/` (`Highlights.tsx` and its CSS and stories, the new pure modules `bookMap.ts` and `highlightList.ts`, a fix to `highlightAnchors.ts`, and `readout.ts` exporting its CFI comparison). `ColorChips` moves from `pages/Reader/` into a shared component.
- Playwright: the saved-passage component and the book-detail and PDF reader specs.
- Docs: `site/src/docs/highlights-and-bookmarks.html` and `book-pages.html`, the `browsing_book_details.md` and `adding_highlight.md` exploration flows, `frontend-js/README.md`, and `.claude/rules/04a-playwright-surfaces.md`.
- No server, database, OpenAPI, iOS, Android or device-sync change.
