# Design

## Context

- **The server already sends what the reader needs.** `GET /api/books/{uuid}/shared-notes` returns each unlocked `SharedNote` with `epub_cfi_range`, `text` (the passage), `color`, `created_at`, `author`, `clubs`, `by_assistant` and `book_position_bp`. Gating lives in `db/src/shared_notes/gating.rs`: `viewer_reach_bp` against the note's `book_position_bp`. Both clients currently drop the CFI: `sharedNoteAsHighlight` (`frontend-js/src/api/sharedNotes.ts`) and `SharedNote.asHighlight` (`omnibus-ios/.../SharedNoteIndex.swift`).
- **Both readers are epub.js with a vendored glue, but two different glues.** The web glue (`frontend-js/src/vendor/reader/epub-reader-glue.js`) and the iOS glue (`omnibus-ios/omnibus/Reader/Web/epub-reader-glue.js`) have drifted apart, and Android copies iOS. Both paint the reader's own highlights as `"highlight"` annotations with class `hl-<color>`. iOS also adds an `"underline"` (`omn-note`) when a highlight has a comment.
  - **Collision:** epub.js keys annotations by `cfiRange + type`, and iOS `applyHighlights` keys by CFI alone, so two marks on the same range would collide.
- **Taps:** iOS has `annotationAtHostPoint` → `AnnotationTapData` → `AnnotationMenu.swift`. The web glue passes no tap callback, so the web reader has no highlight tap at all.
- **The visible page's end is in the relocate payload:** both glues receive `location.end.cfi` in `buildRelocateData`, but never send it out.
- **Account preferences** are `users` columns with one `POST /api/account/<name>` route each (`server/src/backend/account.rs`), returned on `UserSummary` from `/api/auth/me`. Reader display settings are per device: web `pages/Reader/typography.ts` in localStorage, iOS `ReaderSettings` in UserDefaults.
- **The ruler:** a note's `book_position_bp` is measured against `book_text_source` (the lowest-ordinal EPUB). `kobo_position::cfi_spine_offset` plus `epub_structure::fraction_at` place any CFI on that ruler, with one spine-document walk.

## Goals / Non-Goals

**Goals:**
- Mark exactly the shared notes on the reader's screen, with no note past the screen or the saved position ever leaving the server.
- Keep the reader's own highlights, their menus and their sync untouched.

**Non-Goals:**
- Android, any change to the unlock rule outside the reader (`exact-shared-note-unlock`), sharing defaults, replies, notifications, a notes list inside the reader, or an admin switch.
- Bringing the two glues back in line with each other. Each gets the same feature.

## Decisions

### The reader asks for its screen; the server answers and keeps nothing

- **The request.** `GET /api/books/{uuid}/shared-notes` gains optional `through` (the end-of-screen CFI) and `file_id` (the EPUB the reader has open). When both are given and `file_id` is the book's text source, the reach is the larger of the saved reach and `floor(fraction_at(through) × 10000)`. Otherwise the reach is the saved reach alone.
- **Nothing is stored.** No progress is written from it. The book page, club page and MCP never pass `through`.
- **Trust.** A client can name any CFI, but the answer reaches only that reader. That is no more than jumping to that page shows them, so no spoiler reaches anyone else.

*Alternatives:*
- Send every note and hide the ones ahead on the client. Rejected: a spoiler would be one client bug away.
- Save the screen end with each position. Rejected by the user, because it isn't consistent between devices (an iPhone and an iPad show different screens).
- Use the saved position alone. Rejected: notes on the current page would show only pages later.

### When the reader fetches

- The reader fetches when it opens a book, and again on a relocate whose screen end passes the furthest `through` already fetched. Each relocate is already debounced 400 ms by the glue.
- Notes already fetched are kept for the session, so flipping back costs no request.
- Requests are best-effort and online-only. A failure or offline state leaves the marks as they are, with no error.
- On iOS the fetch goes straight through `APIClient`, as `ClubsAPI` does, never through the outbox (rule 08: nothing here is content state of the reader's own). Nothing is stored offline.
- With the switch off, no request is made.

### A separate mark layer in each glue

Both glues gain `setSharedNotes(notes)` and `clearSharedNotes()`. They take `{id, cfi, color, createdAt, text}` and never touch the reader's own highlight store. For the rendered section, the glue:
1. Resolves each note's range and drops any whose normalised text (whitespace collapsed) doesn't match `text`.
2. Cuts the ranges at every start and end point into stretches, and gives each stretch the colour of the newest note covering it.
3. On iOS, subtracts the words of the reader's own commented highlights.
4. Draws each stretch as an epub.js `"underline"` with a dotted class (`omn-shared`) and a key in its own namespace (`shared:<n>`). This keeps it clear of `hl-*`, `omn-note` and same-range collisions.

The marks are redrawn on each section render and on each `setSharedNotes`. Each mark stays a single underline, as the spec's "one mark per stretch" requires, so overlapping notes never stack.

### Taps

The glue's hit test gains `sharedNotesAt(point)`: the ids of the notes whose ranges contain the caret position under the point, for the notes the glue holds, including words hidden under a commented highlight.
- **iOS:** `annotationAtHostPoint` returns both shared note ids and the reader's own highlight, and `AnnotationMenu` lists the notes above its existing colours and actions.
- **Web:** the glue reports a tap through a new `__omnibusOnSharedNoteTap`, and a new `SharedNotesPopover` (beside `SelectionPopover.tsx`, in its material, docked at the foot below 720 px) lists the notes.
- **Both:** while the list is open, the listed notes' words are tinted with a temporary `"highlight"` (`omn-shared-tint`), each stretch in its newest note's colour. A card quotes its passage only when the listed notes' ranges differ.

### The switch

- **Storage:** migration `NNNN_users_show_others_notes.sql` adds `show_others_notes INTEGER NOT NULL DEFAULT 1`, the next free number after `exact-shared-note-unlock`'s.
- **Route:** `POST /api/account/show-others-notes`, returned as `UserSummary.show_others_notes`.
- **Where it's set:**
  - In the reader: an "Others' notes" row under Justify text, in the web `AaPanel.tsx` and the iOS `ReaderSettingsSheet.swift`.
  - In account settings: a Reader card in web `PreferencesSection.tsx`, and a row in iOS `UserSettingsSection.swift`.
- **Offline:** it is configuration, so it is never queued (rule 08). Changing it offline fails with the client's usual offline message.

### Open in book on other readers' notes

- **Web:** `sharedNoteAsHighlight` keeps the CFI as the card's anchor, so `HighlightCard.tsx` and `ClubNotes.tsx` offer Open in book with the existing `/read/{uuid}?cfi=` deep link.
- **iOS:** `DetailRead.opensInBook` drops its own-notes-only condition for EPUB CFIs.
- **Both:** the reader lands on the passage and fetches with that screen's `through`, so the note is marked.

## Risks / Trade-offs

- **[Risk]** One spine walk per `through` request. → Fetches happen only when the screen passes the furthest fetched end, so a chapter costs a handful. This is the same walk every position save already pays.
- **[Risk]** Segmenting overlaps on a dense page. → Few notes fit on a screen. The cut is O(n log n) in boundary points, and only for the rendered section.
- **[Trade-off]** A reader who opens another EPUB file sees marks only at or before their saved position, because `through` is ignored for a file that isn't the text source. Notes still need to pass the text-match check.
- **[Trade-off]** On the web, a reader's commented highlight looks the same as a plain one, so marks are drawn over both. Hiding marks under comments is iOS-only (spec: "The reader's commented highlight hides a mark beneath it").
- **[Risk]** The two glues diverge further. → Both get the same function names and a shared Playwright lane. The iOS glue goes through `ui_tests/playwright/tests/ios_glue/` (rule 04b), and the web glue through the reader flow.

## Migration Plan

The migration is additive, and the switch starts on. Clients without the feature ignore the new field and parameter. Rollback leaves an unused column, and old clients never pass `through`.
