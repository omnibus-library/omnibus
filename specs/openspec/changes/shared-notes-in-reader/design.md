# Design

## Context

- **Words.** A highlight is the marked passage, and a note is the words written on it. The existing API calls another reader's highlight a `SharedNote`, and those names stay. New names say highlight.
- **The server already sends what the EPUB reader needs.** `GET /api/books/{uuid}/shared-notes` returns each unlocked `SharedNote` with `epub_cfi_range`, `text` (the passage), `note` (the written words, if any), `color`, `created_at`, `author`, `clubs`, `by_assistant` and `book_position_bp`. Gating lives in `db/src/shared_notes/gating.rs`, which compares `viewer_reach_bp` with the highlight's `book_position_bp`. Both clients currently drop the CFI, in `sharedNoteAsHighlight` (`frontend-js/src/api/sharedNotes.ts`) and `SharedNote.asHighlight` (`omnibus-ios/.../SharedNoteIndex.swift`).
- **Both EPUB readers run epub.js, each with its own vendored glue.** The web glue (`frontend-js/src/vendor/reader/epub-reader-glue.js`) and the iOS glue (`omnibus-ios/omnibus/Reader/Web/epub-reader-glue.js`) have drifted apart, and Android copies iOS. Both paint the reader's own highlights as `"highlight"` annotations with class `hl-<color>`. iOS also adds an `"underline"` (`omn-note`) when a highlight has a note.
  - epub.js keys annotations by `cfiRange + type` and takes no other key, and iOS `applyHighlights` keys by CFI alone. A second mark of the same type on the same range replaces the first, and removing either removes both.
- **Taps.** On iOS, a tap goes from `annotationAtHostPoint` to `AnnotationTapData` to `AnnotationMenu.swift`. The web glue passes no tap callback, so the web reader has no highlight tap at all. A tap on iOS is a quick lift. Holding for 420 ms calls `beginSelectionAt` and sets `skipTap`, so the lift that follows is never a tap.
- **The visible page's end is in the relocate payload.** Both glues receive `location.end.cfi` in `buildRelocateData`, but never send it out.
- **Account preferences** are `users` columns with one `POST /api/account/<name>` route each (`server/src/backend/account.rs`), returned on `UserSummary` from `/api/auth/me`. Reader display settings are per device: web `pages/Reader/typography.ts` in localStorage, iOS `ReaderSettings` in UserDefaults.
- **One scale for positions.** A highlight's `book_position_bp` is measured against `book_text_source`, the lowest-ordinal EPUB. `kobo_position::cfi_spine_offset` plus `epub_structure::fraction_at` place any CFI on that scale with one spine-document walk.

## Goals / Non-Goals

**Goals:**
- Mark exactly the shared highlights on the EPUB reader's screen. None past both the screen end and the saved position ever leaves the server.
- Keep the reader's own highlights, their menus, their sync and how they are made as they are.

**Non-Goals:**
- Android, any change to the unlock rule outside the EPUB reader (`exact-shared-note-unlock`), sharing defaults, replies, notifications, a list of others' highlights inside the EPUB reader, or an admin switch.
- The wording in the shipped apps, which is #3395.
- Which taps turn the page. On iOS, a tap on a highlight near the edge opens it instead, and a tap on a mark does the same.
- Bringing the two glues back in line with each other.

## Decisions

### The EPUB reader asks for highlights up to its screen, and the server stores nothing

- **The request.** `GET /api/books/{uuid}/shared-notes` gains optional `through` (the end-of-screen CFI) and `file_id` (the EPUB the reader has open, left out for the default one, as on `/api/ebooks/{uuid}/file`). When that file is the book's text source, highlights up to `through` are unlocked too. Otherwise the saved reach alone counts.
- **To the character at the screen's end.** A basis point is 50 to 150 characters, so comparing rounded places would leave a highlight on the screen's last line or two unmarked until the reader turned the page and came back. Stored basis points settle every highlight except those within one of the screen's end, and the server walks those to compare exact characters.
- **The server stores nothing.** It writes no progress from the request. The book page, the club page and MCP never pass `through`.
- **Trust.** A client can name any CFI, but the answer reaches only that reader. Jumping to that page would show them the same highlights, so no spoiler reaches anyone else.

*Alternatives:*
- Send every highlight and hide the ones ahead on the client. Rejected because one client bug would then show a spoiler.
- Save the screen end with each position. Rejected because an iPhone and an iPad fit different amounts of text on a screen, so the saved end would differ by device.
- Use the saved position alone. Rejected because highlights on the current page would appear only pages later.

### When the EPUB reader fetches

- The EPUB reader fetches when it opens a book, and again on a relocate whose screen end passes the furthest `through` already fetched. The glue already debounces each relocate by 400 ms.
- The EPUB reader keeps fetched highlights for the session, so flipping back costs no request.
- Requests are best-effort and online-only. A failure or offline state leaves the marks as they are, with no error.
- On iOS the fetch goes straight through `APIClient`, as `ClubsAPI` does, never through the outbox (rule 08, since none of this is the reader's own content state). The app stores nothing offline.
- When the reader chose "None", the EPUB reader makes no request.

### A separate mark layer in each glue

The joining, the text match, the passage grouping, the drawing and the hit test live in one script, `shared-highlights.js`, with an identical copy beside each glue and a test that the two match. Each glue only says when to draw and when a tap happened.

Both glues gain `setSharedHighlights(highlights)`, `clearSharedHighlights()` and `openSharedHighlight(id)`, which tints a line while its list is open. They take `{id, cfi, createdAt, text, hasNote}` and never touch the reader's own highlight store. For the rendered section, the glue:
1. Resolves each highlight's range and drops any whose text doesn't match `text`, ignoring spacing, capitals and invisible characters, which differ by how the passage was copied.
2. Joins ranges that overlap, or that have neither a word nor a paragraph break between them, into lines.
3. Draws each line in its own SVG layer (`omn-shared`) over the section, built from the line's text rectangles, never through `rendition.annotations`. Adding, recolouring or removing the reader's own highlight on the same range then can't touch a mark, and a mark can't touch it.

- **Colour.** The dots take the reading theme's text colour at reduced strength, set in the glue's mark stylesheet next to `markStyleCss`, so a theme change needs no redraw.
- **Position.** The dotted line sits about 3 px below where `omn-note` draws its solid line, on every line of text and not only under highlights with a note. Both lines then stay readable on iOS, and the dots never shift partway along a line.
- **Redraw.** The glue redraws the layer on each section render, on each `setSharedHighlights` call, and wherever it already repaints the reader's own highlights after a layout change, such as a new font size.

*Alternatives:*
- Draw marks as epub.js annotations. Rejected because a mark on the same range as the reader's own highlight would take its place, and a custom annotation type draws nothing.
- Colour each stretch by its newest highlight. Rejected because the Note action always makes an amber highlight, so most highlights with a note look alike, and with several readers the line changes colour mid-sentence.
- Draw denser dots where several readers highlighted the words. Rejected because heavier marks distract from the page.
- Hide marks under the reader's highlight when it has a note. Rejected because the passages with the most notes would then show the least.

### Taps

The script's hit test, `at(x, y)`, returns null off a line. On a line it returns:
- the ids of every highlight on that line
- `passages`, in list order, each with its words and the ids of its highlights that have a note
- the reader's own highlight under the point, when there is one

The glue does the grouping because it holds the page's text. A passage starts with the oldest ungrouped highlight that has a note. A later one joins the oldest passage whose first highlight starts within three words of its own, ends within three words of its own, and shares at least half the words of the longer of the two. `Intl.Segmenter` counts the words, so the rule also works for books in languages written without spaces. The three words and the half are named constants, since they are first guesses.

- **iOS:** `annotationAtHostPoint` returns this result along with the reader's own highlight. `AnnotationMenu` lists the others' notes in a scroll view above the reader's own note, colours and actions, which stay outside it. The menu opens above or below the passage; when neither has room for a fair share of the list, it opens on the facing page of a spread, or shortens the list further on a single page.
- **Web:** the glue reports a tap through a new `__omnibusOnSharedHighlightTap`, and a tap elsewhere while a list is open, and a new `SharedHighlightsPopover` lists the others' notes, then the reader's own. It sits beside `SelectionPopover.tsx`, uses its material, and docks at the foot below 720 px.
- **Both:** while the list is open, the glue tints the whole line in the same neutral colour, in the marks' own layer, so closing the list never removes the reader's own highlight.

*Alternative:* list only the highlights covering the tapped word. Rejected because every mark is one colour, so two taps on the same line would give different lists with nothing on the page to say why.

### Selecting text over a mark

Marks take no pointer events of their own. The glue hit-tests a finished tap or click, so holding and dragging reach the text as they do today.

- **iOS:** a mark is one more thing for `annotationAtHostPoint` to find, after the hold check. A hold sets `skipTap` before the lift, so it starts a selection and never opens the list.
- **Web, with a mouse:** the glue ignores a click that ends with text selected, which covers dragging, and one that clears a selection. A double-click starts with a click, so the glue waits 250 ms before it reports a click on a mark, and drops it when a second click follows. When a slower second click selects a word after the list has opened, the selection closes the list.
- **Web, on a touch screen:** a tap that clears a selection only clears it, using the `hadSel` check that already guards page turns.

*Alternative:* open the list on the first click and close it on the second. Rejected because the list would flash each time a reader double-clicks a word.

### Whose highlights show

- **Storage:** migration `NNNN_users_others_highlights.sql` adds `others_highlights TEXT NOT NULL DEFAULT 'everyone'`, checked against `none`, `clubs` and `everyone`, with the next free number after `exact-shared-note-unlock`'s.
- **Route:** `POST /api/account/others-highlights`, returned as `UserSummary.others_highlights`.
- **Filtering:** the client filters by each highlight's `audience` before it calls `setSharedHighlights`. "Book clubs" keeps those whose audience is `club`. Moving between "Book clubs" and "Everyone" then needs no request, and the endpoint still returns every highlight for the book page. With "None", the EPUB reader makes no request.
- **A clubmate's highlight shared with everyone** doesn't show under "Book clubs", because a highlight's audience is clubs or everyone, never both. The club page treats it the same way.
- **Where readers set it:**
  - In the EPUB reader, an "Others' highlights" row under Justify text, in the web `AaPanel.tsx` and the iOS `ReaderSettingsSheet.swift`.
  - In account settings, a Reader card in web `PreferencesSection.tsx`, and a row in iOS `UserSettingsSection.swift`.
- **Offline:** the choice is configuration, so the outbox never queues it (rule 08). Changing it offline fails with the client's usual offline message.

### Open in book on other readers' highlights

- **Web:** `sharedNoteAsHighlight` keeps the CFI as the card's anchor, so `HighlightCard.tsx` and `ClubNotes.tsx` offer Open in book with the existing `/read/{uuid}?cfi=` deep link.
- **iOS:** `DetailRead.opensInBook` drops its own-highlights-only condition for EPUB CFIs.
- **Both:** the EPUB reader opens at the passage and fetches with that screen's `through`, so it marks the highlight.
- **The saved position stays put.** Both glues tag the landing after opening at a CFI as an `echo`, and neither client saves an echo, so opening a passage never moves the saved position. Turning a page there saves, as it does after any jump. Neither client changes for this.

*Alternative:* never move the saved position backwards from a passage. Rejected because a reader who goes back to reread would lose their new place when they close the book.

## Risks / Trade-offs

- **[Risk]** Each `through` request costs one spine walk. The EPUB reader fetches only when the screen passes the furthest fetched end, so a chapter costs a handful of walks. Every position save already pays the same walk.
- **[Risk]** Joining and grouping could be slow in a chapter with many highlights. Joining is one sort over the rendered section, and grouping runs only on a tap, for one line.
- **[Trade-off]** A reader who opens another EPUB file of the book sees marks only at or before their saved position, because the server ignores `through` for a file that isn't the text source. Those highlights still have to pass the text-match check.
- **[Trade-off]** One very long highlight joins every highlight inside it into one line, so a tap there opens a long list. The passage under the tap comes first, and the list scrolls.
- **[Trade-off]** The page never shows how many readers highlighted a line, or where one highlight ends inside it. The list shows both.
- **[Trade-off]** With a mouse, the list opens a quarter of a second after the click, because the glue has to rule out a double-click first.
- **[Risk]** The two copies of `shared-highlights.js` drift apart. A test compares them, and Playwright drives each through its own glue, in `ui_tests/playwright/tests/web_glue/` and `tests/ios_glue/` (rule 04b).

## Migration Plan

The migration is additive, and "Others' highlights" starts on "Everyone". Clients without the feature ignore the new field and parameter. Rolling back leaves an unused column, and old clients never pass `through`.
