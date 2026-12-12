# Proposal

## Why

The book map gives every table-of-contents entry a column sized by its share of the book, inside a fixed-width card. On a long book (200 chapters, 400 highlights) each column is a pixel or two wide. Dots merge into noise, bars lose their shape, and no column is a target a finger or a mouse can hit. That is why the phone map is decorative and needs a separate "Jump to chapter" control. The map stops doing its one job, showing where in the book the highlights are, at exactly the size where the reader needs it most.

## What Changes

- **A density ribbon replaces the column map.** It is a taller strip across the top of the tab. The book is cut into fixed-width slices of position, not into chapters, so its resolution depends on the screen, not on the chapter count. Each slice is drawn in the dominant colour of the highlights it holds, and the more highlights it holds, the stronger the colour. Chapter boundaries become ticks in a thin band under the strip. "You · N%" stays as a pin.
- **Few highlights stay visible.** When only a handful of slices are lit (say, highlights in the first and last of 196 chapters), each one is drawn wider, with a dot in the tick band. A press snaps to the nearest marked chapter.
- **A loupe does the jumping.** Pressing or dragging on the ribbon opens a loupe above it, showing the nearby chapters (7 on a phone, 9 on a wide screen) as columns of dots in their colours, with the chapter's name and count. Releasing the press jumps the list to that chapter. There is no hover state. The ribbon works the same with a mouse, a finger, a keyboard (arrows, Page Up/Down, Home/End, Enter) and a screen reader (an adjustable control).
- **BREAKING (spec): the phone "Jump to chapter" control goes away.** The ribbon is touch-capable at every width, so the phone map is no longer decorative.
- **The ribbon shows what's in view and stays reachable.** A bracket marks the chapters whose rows are on screen. Once the ribbon scrolls away, it pins as a compact strip above the list and still opens the loupe.
- **Search and colour grey the ribbon instead of redrawing it.** While searching, slices with a match are tinted and the rest go grey, and the summary line ("14 matches in 7 chapters") stays. Per-chapter match counts move into the loupe. A colour filter greys the other colours' slices.
- **Club marks move into the loupe.** Clubmates' avatars and select mode's per-chapter ticking were attached to columns that no longer exist. They appear on the loupe's chapter columns instead. The club Notes tab, which shares the map, gets the same ribbon.
- **Unchanged:** the chapter rows, the open-chapter rule, the All view, search matching, card actions, the fallbacks for books without a table of contents, Unplaced, PDF pages, and the locked count's one line.
- **Web, iOS and Android.** All three clients ship the column map today (web `BookMapView.tsx`, iOS `BookMapView.swift` from OMNI-3235, Android `BookMapView.kt` from OMNI-3236), and all three move to the ribbon.

Design reference: the density-ribbon mocks (option A) at https://claude.ai/artifact/FJzgxnWQPgeinmbtPVBm4J, which cover phone, tablet, desktop, the Duo and unfolded foldables, the states (loading, searching, colour, sparse, pinned) and the many-chapters, two-highlights case.

Depends on: `highlights-book-map` and `add-book-clubs` being archived first. Neither `book-highlights` nor `shared-notes` exists under `openspec/specs/` until they are, and this change's deltas modify both.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `book-highlights`: the map becomes a density ribbon. These requirements change: the whole-book map, shared-document widths, dots or bars, the structure fallbacks, loading, jumping, search on the map, the colour filter on the map, clubmates' avatars, the locked count, and select mode's per-chapter ticking. New requirements cover the sparse case, the loupe, the in-view bracket, the pinned strip and non-pointer use.
- `shared-notes`: the club Notes tab's map, and its search counts on the map, follow the ribbon.

## Impact

- **Web:** `frontend-js/src/pages/BookDetail/`.
  - `BookMapView.tsx` is replaced by a ribbon component.
  - `bookMap.ts` loses `DOT_LIMIT` and the dots-or-bars rule, and gains slice, loupe and marker geometry, or a sibling pure module does.
  - `HighlightsBrowse.tsx` loses `JumpToChapter`.
  - `HighlightsToolbar.tsx`, `ChapterRows.tsx` and `Highlights.css` change.
  - The stories that change are `Highlights.map.stories.tsx`, `Highlights.search.stories.tsx`, `Highlights.clubs.stories.tsx`, `Accessibility.stories.tsx` and `pages/Club/ClubNotes.map.stories.tsx`.
- **iOS:** `omnibus-ios/omnibus/Features/BookDetail/`.
  - `BookMapView.swift` and `BookMap.swift` change.
  - The "Jump to chapter" menu goes from `HighlightsBrowser.swift`.
  - Tests: `BookMapTests.swift`, `BookMapSharedNotesTests.swift`.
- **Android:** `clients/android/.../feature/bookdetail/highlights/`.
  - `BookMapView.kt`, `BookMapUi.kt`, `BookMapGeometry.kt` and `BookMap.kt` change.
  - Tests: `BookMapGeometryTest.kt`, `BookMapTest.kt` and the instrumented `BookMapViewTest.kt`, plus a screenshot test.
- **Playwright:** the book-detail highlights flow and its page object.
- **Docs:** `site/src/docs/highlights-and-bookmarks.html` and the `browsing_book_details.md` exploration flow.
- **No server, database, REST, OpenAPI or device-sync change.**
