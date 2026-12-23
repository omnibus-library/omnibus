# Design

## Context

- **The server already sends what the EPUB reader needs.** `GET /api/books/{uuid}/shared-notes` returns each unlocked `SharedNote` with `epub_cfi_range`, `text` (the passage), `color`, `created_at`, `author`, `clubs`, `by_assistant` and `book_position_bp`. Gating lives in `db/src/shared_notes/gating.rs`, which compares `viewer_reach_bp` with the note's `book_position_bp`. Both clients currently drop the CFI, in `sharedNoteAsHighlight` (`frontend-js/src/api/sharedNotes.ts`) and `SharedNote.asHighlight` (`omnibus-ios/.../SharedNoteIndex.swift`).
- **Both EPUB readers run epub.js, each with its own vendored glue.** The web glue (`frontend-js/src/vendor/reader/epub-reader-glue.js`) and the iOS glue (`omnibus-ios/omnibus/Reader/Web/epub-reader-glue.js`) have drifted apart, and Android copies iOS. Both paint the reader's own highlights as `"highlight"` annotations with class `hl-<color>`. iOS also adds an `"underline"` (`omn-note`) when a highlight has a comment.
  - epub.js keys annotations by `cfiRange + type`, and iOS `applyHighlights` keys by CFI alone, so two marks on the same range would collide.
- **Taps.** On iOS, a tap goes from `annotationAtHostPoint` to `AnnotationTapData` to `AnnotationMenu.swift`. The web glue passes no tap callback, so the web reader has no highlight tap at all.
- **The visible page's end is in the relocate payload.** Both glues receive `location.end.cfi` in `buildRelocateData`, but never send it out.
- **Account preferences** are `users` columns with one `POST /api/account/<name>` route each (`server/src/backend/account.rs`), returned on `UserSummary` from `/api/auth/me`. Reader display settings are per device: web `pages/Reader/typography.ts` in localStorage, iOS `ReaderSettings` in UserDefaults.
- **One scale for positions.** A note's `book_position_bp` is measured against `book_text_source`, the lowest-ordinal EPUB. `kobo_position::cfi_spine_offset` plus `epub_structure::fraction_at` place any CFI on that scale with one spine-document walk.

## Goals / Non-Goals

**Goals:**
- Mark exactly the shared notes on the EPUB reader's screen. No note past both the screen end and the saved position ever leaves the server.
- Keep the reader's own highlights, their menus and their sync as they are.

**Non-Goals:**
- Android, any change to the unlock rule outside the EPUB reader (`exact-shared-note-unlock`), sharing defaults, replies, notifications, a notes list inside the EPUB reader, or an admin switch.
- Bringing the two glues back in line with each other. Each gets the same feature.

## Decisions

### The EPUB reader asks for notes up to its screen, and the server stores nothing

- **The request.** `GET /api/books/{uuid}/shared-notes` gains optional `through` (the end-of-screen CFI) and `file_id` (the EPUB the reader has open). When the request has both and `file_id` is the book's text source, the reach is the larger of the saved reach and `floor(fraction_at(through) × 10000)`. Otherwise the reach is the saved reach alone.
- **The server stores nothing.** It writes no progress from the request. The book page, the club page and MCP never pass `through`.
- **Trust.** A client can name any CFI, but the answer reaches only that reader. Jumping to that page would show them the same notes, so no spoiler reaches anyone else.

*Alternatives:*
- Send every note and hide the ones ahead on the client. Rejected because one client bug would then show a spoiler.
- Save the screen end with each position. Rejected because an iPhone and an iPad fit different amounts of text on a screen, so the saved end would differ by device.
- Use the saved position alone. Rejected because notes on the current page would appear only pages later.

### When the EPUB reader fetches

- The EPUB reader fetches when it opens a book, and again on a relocate whose screen end passes the furthest `through` already fetched. The glue already debounces each relocate by 400 ms.
- The EPUB reader keeps fetched notes for the session, so flipping back costs no request.
- Requests are best-effort and online-only. A failure or offline state leaves the marks as they are, with no error.
- On iOS the fetch goes straight through `APIClient`, as `ClubsAPI` does, never through the outbox (rule 08, since none of this is the reader's own content state). The app stores nothing offline.
- When the reader chose "None", the EPUB reader makes no request.

### A separate mark layer in each glue

Both glues gain `setSharedNotes(notes)` and `clearSharedNotes()`. They take `{id, cfi, createdAt, text, hasComment}` and never touch the reader's own highlight store. For the rendered section, the glue:
1. Resolves each note's range and drops any whose normalised text, with whitespace collapsed, doesn't match `text`.
2. Joins ranges that overlap, or that have no word between them, into lines.
3. Draws each line as one epub.js `"underline"` with a dotted class (`omn-shared`) and a key in its own namespace (`shared:<n>`), so it never collides with `hl-*`, `omn-note` or another mark on the same range.

- **Colour.** The dots take the reading theme's text colour at reduced strength, set in the glue's mark stylesheet next to `markStyleCss`, so a theme change needs no redraw.
- **Position.** The dotted line sits about 3 px below where `omn-note` draws the comment line, on every line of text and not only under comments. Both lines then stay readable on iOS, and the dots never shift partway along a line.
- **Redraw.** The glue redraws the marks on each section render and each `setSharedNotes` call.

*Alternatives:*
- Colour each stretch by its newest note. Rejected because the Note action always makes an amber highlight, so most comments look alike, and with several readers the line changes colour mid-sentence.
- Draw denser dots where several readers noted the words. Rejected because heavier marks distract from the page.
- Hide marks under the reader's commented highlight. Rejected because the passages with the most comments would then show the least.

### Taps

The glue gains a hit test, `sharedNotesAt(point)`. It returns null off a line. On a line it returns:
- the ids of every note on that line
- `passages`, in list order, each with its words and the ids of its comments
- the reader's own highlight under the point, when there is one

The glue does the grouping because it holds the page's text. A passage starts with the oldest ungrouped comment. A later comment joins the oldest passage whose first highlight starts within three words of its own, ends within three words of its own, and shares at least half the words of the longer of the two. `Intl.Segmenter` counts the words, so the rule also works for books in languages written without spaces. The three words and the half are named constants, since they are first guesses.

- **iOS:** `annotationAtHostPoint` returns this result along with the reader's own highlight. `AnnotationMenu` lists the notes in a scroll view above the reader's comment, colours and actions, which stay outside it.
- **Web:** the glue reports a tap through a new `__omnibusOnSharedNoteTap`, and a new `SharedNotesPopover` lists the notes, then the reader's own comment. It sits beside `SelectionPopover.tsx`, uses its material, and docks at the foot below 720 px.
- **Both:** while the list is open, the glue tints the whole line with a temporary `"highlight"` (`omn-shared-tint`) in the same neutral colour.

*Alternative:* list only the notes covering the tapped word. Rejected because every mark is one colour, so two taps on the same line would give different lists with nothing on the page to say why.

### Whose notes show

- **Storage:** migration `NNNN_users_others_notes.sql` adds `others_notes TEXT NOT NULL DEFAULT 'everyone'`, checked against `none`, `clubs` and `everyone`, with the next free number after `exact-shared-note-unlock`'s.
- **Route:** `POST /api/account/others-notes`, returned as `UserSummary.others_notes`.
- **Filtering:** the client filters by each note's `audience` before it calls `setSharedNotes`. "Book clubs" keeps notes whose audience is `club`. Moving between "Book clubs" and "Everyone" then needs no request, and the endpoint still returns every note for the book page. With "None", the EPUB reader makes no request.
- **A clubmate's note shared with everyone** doesn't show under "Book clubs", because a note's audience is clubs or everyone, never both. The club page treats it the same way.
- **Where readers set it:**
  - In the EPUB reader, an "Others' notes" row under Justify text, in the web `AaPanel.tsx` and the iOS `ReaderSettingsSheet.swift`.
  - In account settings, a Reader card in web `PreferencesSection.tsx`, and a row in iOS `UserSettingsSection.swift`.
- **Offline:** the choice is configuration, so the outbox never queues it (rule 08). Changing it offline fails with the client's usual offline message.

### Open in book on other readers' notes

- **Web:** `sharedNoteAsHighlight` keeps the CFI as the card's anchor, so `HighlightCard.tsx` and `ClubNotes.tsx` offer Open in book with the existing `/read/{uuid}?cfi=` deep link.
- **iOS:** `DetailRead.opensInBook` drops its own-notes-only condition for EPUB CFIs.
- **Both:** the EPUB reader opens at the passage and fetches with that screen's `through`, so it marks the note.

## Risks / Trade-offs

- **[Risk]** Each `through` request costs one spine walk. The EPUB reader fetches only when the screen passes the furthest fetched end, so a chapter costs a handful of walks. Every position save already pays the same walk.
- **[Risk]** Joining and grouping could be slow in a chapter with many notes. Joining is one sort over the rendered section, and grouping runs only on a tap, for one line.
- **[Trade-off]** A reader who opens another EPUB file of the book sees marks only at or before their saved position, because the server ignores `through` for a file that isn't the text source. Those notes still have to pass the text-match check.
- **[Trade-off]** One very long highlight joins every note inside it into one line, so a tap there opens a long list. The passage under the tap comes first, and the list scrolls.
- **[Trade-off]** The page never shows how many readers noted a line, or where one note ends inside it. The list shows both.
- **[Risk]** The two glues drift further apart. Both get the same function names, and Playwright tests each one, the iOS glue in `ui_tests/playwright/tests/ios_glue/` (rule 04b) and the web glue in the reader flow.

## Migration Plan

The migration is additive, and "Others' notes" starts on "Everyone". Clients without the feature ignore the new field and parameter. Rolling back leaves an unused column, and old clients never pass `through`.
