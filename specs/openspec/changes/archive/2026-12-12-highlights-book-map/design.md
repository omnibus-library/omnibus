# Design

## Context

- **Highlights.** `GET /api/highlights/book/{uuid}` returns every one of the reader's highlights in the book, unpaged. Each carries `spine_index`, `chapter_title` and `percent_through_book` (`shared/src/highlight.rs`), but the client's `toHighlight` (`frontend-js/src/api/reading.ts`) drops all three. The server orders highlights inside a spine document by `created_at` (`position_key` in `db/src/anchor.rs`), not by where they sit. `percent_through_book` is the start of the highlight's spine document, not the highlight itself.
- **Structure.** `alignmentQuery`'s chapters come from the EPUB only (`ebook_lane` in `db/src/cross_format/alignment.rs`): a flattened table of contents, each entry with a start `percent`, `spine_index` and optional `anchor_path`, and no depth. The existing `GET /api/ebooks/{uuid}/chapters` (`server/src/backend/ebooks/chapters.rs`) returns, for the book's text source (EPUB or PDF), the table of contents (a PDF's outline) and `spine_count` (one per page for a PDF; `shared/src/ebook/chapters.rs`). The client doesn't call it yet.
- **Existing helpers.** `readout.ts` has `chapterSegments(chapters, percent)` (one weighted segment per chapter, with the first starting at 0), `chapterIndexForCfi`, `chapterNow`, `newestPercent`, and the private `cfiDocSteps` / `notAfter`. `highlightAnchors.ts` `highlightLocator` matches a `pdf:N` anchor against chapter spine indexes, which is wrong when those chapters are an EPUB's. The reader has `ColorChips` (`pages/Reader/HighlightsDrawer.tsx`), `HIGHLIGHT_COLORS` and the recolour mutation (`pages/Reader/annotations.ts`). `components/CopyButton`, `components/Sheet`, `components/MoreMenu` and `components/Loading` exist. Spoilers render as `span.spoiler` in `RenderedMarkdown`.
- **Clubs.** `add-book-clubs` (#3194) adds the highlight audience, the bulk audience route, `/api/books/{uuid}/shared-notes` (unlocked notes plus a locked count) and `by_assistant`. Its `shared-notes` capability owns the lock rule.

## Goals / Non-Goals

**Goals:**
- One tab that stays usable from 0 to about 500 highlights, on desktop and phone.
- Clubs' shared notes in that tab without the client ever holding a locked note's position.

**Non-Goals:**
- **Android.** Android `clients/android/…/bookdetail/slots/HighlightsSections.kt` keeps its current list, and club notes on Android aren't covered here either. iOS ships the map in OMNI-3235, and a follow-up change brings it to Android.
- Any REST route or wire-type change.
- Paging. Only open chapters render cards, and cards use `content-visibility: auto`.
- Other readers' notes in the reader, which `add-book-clubs` rules out.

## Decisions

### Client-side over existing data, plus one new client call
Search, colour, grouping and sorting run in the browser over the one highlights response. `toHighlight` starts carrying `spineIndex`, `chapterTitle` and `percentThroughBook`. For an EPUB with no table of contents, and for a PDF, the client also calls the existing chapters endpoint for `spine_count` and the PDF outline. This is a new client call, not a route change, so there is no `just openapi-gen`.

### Two pure modules
- **`bookMap.ts`** builds the columns and each highlight's column (or Unplaced, or PDF pages), makes the dots-or-bars decision, and runs `initialOpenChapters()`.
- **`highlightList.ts`** filters (colour, scope, query, the select-mode filters) and sorts.

Both are pure and tested with vitest. The components stay thin.

### Columns
- **Widths.** Column widths are `chapterSegments(chapters, 100)`'s weights, with no new width maths. Because its first segment starts at 0, a highlight before the first table-of-contents entry lands in the first column.
- **Shared spine documents.** Entries that start in the same spine document have the same `percent` and get zero weight. `bookMap.ts` splits that document's span evenly among them, and every column has a minimum width.
- **Fallbacks:**
  - an EPUB with no table of contents gets one equal-width column per section. This is an **assumption**, because per-spine lengths never reach the client;
  - a PDF uses its outline from the chapters endpoint, else page ranges of 25 (an **assumption**);
  - a book with both formats uses the EPUB, and lists `pdf:N`-anchored highlights in a "PDF pages" group off the map. A test pins today's `highlightLocator` mismatch, and the fix comes with it.
- **Single-document books** get no map and no switch, and list their highlights in book order. This is a **reduction** from the agreed "strip by percent": `percent_through_book` is the document start, so every highlight would sit at 0. A follow-up could add a within-document position field to the wire.

### Placement and order
A highlight's column comes from `chapterIndexForCfi` (EPUB) or its page (PDF), so the map and the card's locator agree. Book order sorts by spine index, then by CFI position within a document, using `cfiDocSteps` and `notAfter` (exported from `readout.ts`), then by `createdAt`.

### Dots or bars
A pure count rule: if no column holds more than `DOT_LIMIT` highlights, draw dots; otherwise draw bars scaled to the busiest column. It doesn't depend on the viewport and is tested at the limit.

### The open-chapter rule
`initialOpenChapters(groups, position)` returns every chapter when there are fewer than 30 own highlights. Otherwise it returns the nearest chapter with highlights at or before the position, else the first. It runs when the tab opens and when a search is cleared, not on each keystroke, so the reader's open and close choices hold while typing. While searching, every chapter with a match is open. Clubmates' notes don't count toward the 30.

`chapterRows(groups, open)` puts the single open chapter first and folds every other chapter with highlights into one "N other chapters" row, in book order, that expands in place. Design review found that listing a few early chapters above the reading one looked arbitrary, and one rule at every width keeps the phone and desktop alike.

### Position marker
The marker uses the current position (`progressQuery` through `newestPercent`; the client drops `furthest`), sits in the column `chapterNow` returns, and reads "You · N%".

### Search and marking
While searching, one line summarises the result ("14 matches in 7 chapters"), and the dimmed map carries no caption. The haystack is the passage `text` and the note's rendered text: `noteHtml` parsed with `DOMParser`, taking text nodes outside `span.spoiler` and never `href` attributes. Matches are marked with the CSS Custom Highlight API over the card's text nodes, so `RenderedMarkdown` is untouched and no HTML is rewritten.

### No explanatory copy
Design review cut every caption that explained the UI: the map's dots-and-widths caption, the colour legend (the filter chips name the colours), the "under 30, every part starts open" note, an "All N, in book order" heading (the sort menu shows the sort), a "N more below" hint, and a share-sheet line about devices. Those rules live in this design, not on screen.

### Card actions
Actions sit at the trailing end of the meta line and add no row. On a fine pointer "Open in book" is a quiet link visible at rest, and Quote card, `CopyButton` and a `MoreMenu` float beside it on hover and `:focus-within`. On `pointer: coarse` only an explicit ⋯ button (44px target, drawn small) is shown, and its `Sheet` leads with "Open in book". The card itself is never a button, so spoilers and links inside notes keep working. Recolour reuses `ColorChips` and the reader's recolour mutation, and appears with delete only on own highlights. Delete keeps today's confirm, waits for the server, keeps the row on failure and ignores Escape while in flight. Quote card and Copy are disabled without text. The flip and the `QuoteCard` modal don't change.

### Select mode
Ticks are a set of ids, intersected with `highlightList.ts`'s output whenever filters or the search change, so a hidden highlight can never be shared. Sharing uses the bulk audience route. Recolour and delete send one request per highlight, since no bulk route exists: successes apply, failures stay ticked and are counted on the bar.

### Loading (rule 12)
The map and the rows wait on alignment and progress with `components/Loading`. They never draw columns from `?? []`. If alignment or the chapters endpoint fails, the tab lists highlights in book order with a note that the chapters couldn't load. If progress fails, there's no marker and the open rule falls back to the first chapter. The shared-notes read has its own pending state and never blocks the reader's own highlights.

### Clubs
- **Quiet state:** no club, nothing shared, and no shared note, unlocked or locked.
- **Locked notes:** the locked count is rendered from the shared-notes response alone. The client's parser keeps only the count from the locked part, so no locked note's details can reach the page. It appears once, as a lock-icon line after the last chapter ("13 club notes ahead"), never on the map and with no unlock explanation.
- **Avatars:** a chapter with unlocked notes from several clubmates shows up to three overlapping avatars, then "+N", named for the count ("Notes from 5 club members").
- **One audience per highlight:** a highlight goes to only me, one club, or everyone, as `add-book-clubs` defines it.
- **Who can see it:** this menu entry belongs to the club group and shows only outside the quiet state. Tags update through the audience mutation's `setQueryData`.
- **Relation to `add-book-clubs`:** this change supersedes `add-book-clubs`' web task 5.4 (book-page multi-select and shared-notes section). That plan is reconciled on its own branch, not edited from here.
- **Sequencing:** the club group comes after `add-book-clubs`' server groups merge. Until then the tab is in the quiet state.

## Risks / Trade-offs

- [A long book's map is dense on a phone] → On a phone the map is decorative, and "Jump to chapter" does the jumping.
- [Leaking a locked note] → Only a count crosses the parser, and a decode test pins it.
- [Sharing a highlight the reader can't see] → Ticks are intersected with the visible list on every filter change, and a story pins it.
- [The Custom Highlight API isn't in every browser] → Matching still filters correctly. Only the marks are missing where it isn't supported.
- [Single-document books lose the map] → Stated as a reduction, with a wire field named as the follow-up.

## Open Questions

- Design review asked about sharing one highlight with several clubs. That needs `add-book-clubs` (#3194) to allow more than one club audience first; until then the audience control stays single-choice.

## Migration Plan

Client-only. It ships after `move-journal-to-reviews`. The club group ships after `add-book-clubs`' server work. Rollback is reverting the client change.
