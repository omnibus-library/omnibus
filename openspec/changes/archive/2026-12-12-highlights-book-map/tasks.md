# Tasks

## 1. Data the tab needs

- [x] 1.1 Map `spine_index`, `chapter_title` and `percent_through_book` in `toHighlight` (`frontend-js/src/api/reading.ts`); prove it with a parser case in `reading.test.ts` for a placed and an unplaced highlight
- [x] 1.2 Add a client call for the existing `GET /api/ebooks/{uuid}/chapters` (TOC or PDF outline, and `spine_count`) and a query beside `alignmentQuery`; prove it with a parser test in `reading.test.ts` for an EPUB without a TOC and for a PDF

## 2. Pure modules

- [x] 2.1 Add `bookMap.ts`: column widths from `chapterSegments(chapters, 100)`, an even split and minimum width for entries sharing a spine document (the minimum width is CSS, task 3.1), equal section columns, PDF outline else 25-page ranges, EPUB-first with a "PDF pages" group, the single-document case (no map), Unplaced, a pure `DOT_LIMIT` dots-or-bars rule, and `initialOpenChapters()`, and `chapterRows()` (the open chapter first, the rest folded in book order). Prove it with `bookMap.test.ts`: a highlight before the first entry lands in column 1; two entries in one document; each fallback; dots at the limit and bars one past it; the open rule at 29, 30 and 31 highlights, before and after the reader's chapter; and `chapterRows()` putting chapter 28 first with 27 folded, and returning every chapter in book order under 30 highlights
- [x] 2.2 Pin `highlightLocator` placing a `pdf:N` anchor against EPUB chapters in `highlightAnchors.test.ts` (red first), then fix it so a PDF anchor never takes an EPUB chapter title
- [x] 2.3 Add `highlightList.ts`: colour, scope (passages / notes / both), a case-insensitive query over `text` and the note's rendered text (`DOMParser` over `noteHtml`, skipping `span.spoiler` and `href`), the "Has a note" filter (the "Not shared yet" filter waits for 6.4, which owns it), and the five sorts, with book order by spine, then CFI position (export `cfiDocSteps` / `notAfter` from `readout.ts`), then `createdAt`. Prove it with `highlightList.test.ts`: a note match, notes-only scope, a link address not matching, spoiler text not matching, and two highlights in one document sorted by position, not creation time
- [x] 2.4 List `bookMap.ts` and `highlightList.ts` with the pure helpers in `frontend-js/README.md`; verify by reading the section

## 3. Map, rows and views

- [x] 3.1 Render the map in `Highlights.tsx`: sized columns as buttons named "Chapter 17, 12 highlights", every column with a CSS minimum visible width (`bookMap.ts` only splits shared documents evenly), dots or bars, "You · N%" in `chapterNow`'s column from `newestPercent`, decorative on a phone with a "Jump to chapter" control, and no legend or caption. Wait on alignment and progress with `components/Loading`, and handle each failure as the design says. Prove it with `Highlights.stories.tsx` stories: 15 highlights (dots), 512 (bars), no position, a TOC-less EPUB, a PDF without an outline, an EPUB-plus-PDF book, a single-document book (no map), structure loading, structure failed, and a 390px "Jump to chapter" `play`
- [x] 3.2 Render the chapter rows: name, own count, colour-mix bar, the trailing "N more chapters/parts, no highlights yet" row, Unplaced, and opening via `initialOpenChapters()` (with hand choices holding while typing; the open rule on clearing a search lands with search, 4.1). Only open chapters render cards, and cards get `content-visibility: auto`. List the rows through `chapterRows()` with an "N other chapters" row that expands in place. Prove it with story `play`s for the colour bar, the trailing row, a column click opening a closed chapter, and a book with 512 highlights listing the reading chapter first at 390px and 1440px, then expanding "27 other chapters"
- [x] 3.3 Add the By chapter / All switch with its sort menu, where a column click in All switches to book order and scrolls to that chapter's first card. Prove it with a story `play` that sorts by newest, clicks a column, and asserts book order and the scrolled-to card
- [x] 3.4 Respect `prefers-reduced-motion` for jump scrolls and accordion animation; prove it with a reduced-motion story

## 4. Search, colour and card actions

- [x] 4.1 Add the search field with its scope and the colour toggle (hoist `ColorChips` and `HIGHLIGHT_COLORS` from `pages/Reader/` into a shared component). Mark matches with the CSS Custom Highlight API over each card's text nodes. On the map, show per-chapter match counts and dim the rest. Open matching chapters, hide the others, re-apply `initialOpenChapters()` when the search is cleared, summarise in one line ("14 matches in 7 chapters"), and show a no-match state. Prove each with a story `play`: a note match marked, notes-only scope, a link address not matching, a spoiler staying hidden, per-chapter counts and dimming with the summary line, colour narrowing the map, and no matches
- [x] 4.2 Card actions: "Open in book" at rest; Quote card, `components/CopyButton` (replacing the bespoke `CopyAction`) and a `MoreMenu` with recolour (`ColorChips` and the reader's recolour mutation) and delete, on hover and `:focus-within`; a ⋯ button opening a `Sheet` on `pointer: coarse`. Recolour and delete only on own highlights. Update `QuoteCardNeedsText` (disabled, not absent), `SaveImageOpensTheQuoteCardEditor`, `WithoutText`, `CopiesThePassage`, `WithoutAnAnchor`, `DeleteWaitsForTheServer`, `DeleteFailureKeepsTheRow` and `DeleteInFlightIgnoresEscape`, and add stories for keyboard focus revealing the actions and a 390px spoiler tap in a note that doesn't open the sheet
- [x] 4.3 Extend `Accessibility.stories.tsx`: `TouchTargetsAtPhoneWidth` and the focus-ring plays cover the map columns, "Jump to chapter", the switch, the colour toggle and the ⋯ button, and `QuoteBackActionsRingInCream` follows the rename
- [x] 4.4 Update the Playwright `SavedPassageCardComponent.ts` and the `book_detail.spec.ts` "saved passages" and `pdf_reader.spec.ts` flows for rows, map and actions, keeping "list every saved passage with no show more control" passing; verify with `just lint-ts` and `just e2e-ci tests/flows/book_detail.spec.ts tests/flows/pdf_reader.spec.ts`. Update `.claude/rules/04a-playwright-surfaces.md` and re-check the `add-playwright-flow` and `ui-validate` skills per rule 98

## 5. Docs

- [x] 5.1 Document the map, chapter rows, All view, search, colour filter and card actions in `site/src/docs/highlights-and-bookmarks.html` (replacing its stale "Make quote card", bin and "the book page can't show colours" text) and `book-pages.html`; update `docs/qa/agentic_exploration/flows/browsing_book_details.md`, and `adding_highlight.md` (colour now shows on the page). Verify with `just site-docs-check`

## 6. Clubs (after `add-book-clubs` server groups merge)

- [x] 6.1 Read `/api/books/{uuid}/shared-notes` with its own pending state; its parser keeps only the count from the locked part. Render the count once, as a lock-icon line after the last chapter ("13 club notes ahead"), never on the map. Prove it with a decode test that drops any locked-note detail, and a story asserting the line renders once and the map holds no count at 1440px and 390px
- [x] 6.2 Quiet state, audience tags and "who can see it" in the menu (shown only outside the quiet state), with tags updated through `setQueryData` after the audience mutation. Prove it with stories: a reader alone (no tags, no avatar, no count, no menu item), a club member's tags, and a tag changing after a save
- [x] 6.3 Clubmates' unlocked notes: in their open chapter and in search results, with author, "via assistant" and map avatars, under the colour filter and search, outside counts and the threshold, and absent from the All view; plus notes and the count beside "No highlights yet". Stack several clubmates' avatars on a column, at most three, then "+N", named "Notes from N club members". Prove it with stories for each, including no recolour or delete on a clubmate's note and five clubmates showing three avatars and "+2"
- [x] 6.4 Select mode: ticks limited to visible own highlights and cleared when a filter hides them, tri-state chapter boxes, map-column select, the "Not shared yet" filter (added to `highlightList.ts`'s `HighlightFilter` here; "Has a note" already shipped with 2.3), others' notes and card actions hidden, the exact count, share through the bulk route, and recolour and delete per highlight with partial-failure handling. Prove it with story `play`s: a filter unticking a hidden highlight, a column select, the bulk request body, and one failed delete staying ticked
- [x] 6.5 Add sharing from the Highlights tab to the shared-notes user docs `add-book-clubs` adds, note in `adding_highlight.md` that a clubmate's unlocked note on the page is expected, and add a Playwright flow selecting and sharing two highlights; verify with `just site-docs-check` and `just e2e-ci` on the new flow

## 7. Integration

- [x] 7.1 Run the frontend-js checks from `frontend-js/README.md` (biome, tsc, vitest unit and storybook) and `just lint-css`, then `ui-validate` on a 512-highlight book and a 15-highlight book at 1440px and 390px against `browsing_book_details.md`, and `openspec validate highlights-book-map --strict`

## Workflow follow-up

- iOS ships the map, search and filters on `BookHighlightsTab` in OMNI-3235; bring them to Android `HighlightsSections.kt` in a follow-up change.
- Consider a within-document position on the highlight wire type, so single-document books can get a map.
- Figma: the Book Map comps are folded into Core's `Book Details (Web)` and `(Mobile)` pages, both marked Shipped.
- Archive the change after review.
