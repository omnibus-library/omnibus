# Design

## Context

- **Today's map.** Each client builds columns from the same rule (`highlights-book-map`'s design).
  - Widths come from `chapterSegments(chapters, 100)`, and entries sharing a spine document split it evenly.
  - Dots switch to bars past `DOT_LIMIT` (12).
  - The open-chapter rule and `chapterRows()` sit beside them.
  - Web: `bookMap.ts` and `BookMapView.tsx`. iOS: `BookMap.swift` and `BookMapView.swift`. Android: `BookMap.kt`, `BookMapGeometry.kt`, `BookMapUi.kt` and `BookMapView.kt`.
  - The club Notes tab reuses the web and iOS map.
- **What a highlight knows about its place.** The wire gives `spine_index` and `percent_through_book`, but the percent is the start of the highlight's spine document, not the highlight itself. So the client knows a highlight's chapter and its order inside the chapter (by CFI), never its exact position.
- **Layouts the ribbon has to fit:**
  - iOS: stage on top when upright; two panes from `twoPaneWidth` (560) with `stagePaneShare` 0.42; the Duo split at the fold.
  - Android: rail from `RailBreakpoint` (600dp); the bottom bar is forced in tabletop posture (`shellNavigationLayout`).
  - Web: the 720px phone line from `DESIGN.md`.
- `DESIGN.md`:
  - colour on a screen comes from books and highlight colours only;
  - every hover style sits behind `@media (hover: hover)`;
  - motion responds to people.

  The ribbon follows all three: highlight colours only, no hover at all, and motion only on press.

## Goals / Non-Goals

**Goals:**
- A map whose resolution comes from the screen, not the chapter count, so a 640-chapter book reads as well as a 20-chapter one.
- One gesture that jumps on every input: mouse, touch, pen, keyboard, screen reader.
- The same geometry on three clients, pinned by the same test cases.

**Non-Goals:**
- **Exact positions within a chapter.** This needs a within-document position on the highlight wire type, which remains a follow-up from `highlights-book-map`.
- **A posture-specific layout.** Tabletop, the Duo and unfolded foldables place the Highlights tab as they do today, and the ribbon sits at the top of whichever pane holds the list.
- **Changes to the rows, the All view, search matching, card actions or the clubs' data.**

## Decisions

### Slices of position, not columns of chapters
The ribbon's width is cut into slices 3 points wide (`SLICE` = 3, in CSS px, pt or dp), so the slice count is `floor(width / 3)`.
- **Strength.** A slice's opacity is `0.32 + 0.68 · sqrt(count / busiest)`. The square root keeps a slice holding one highlight visible beside one holding forty.
- **Colour.** The slice takes the colour most of its highlights share. A tie goes to the earlier colour in `HIGHLIGHT_COLORS` order, so every client agrees.

**Alternatives considered:**
- **Columns with a minimum width.** These overflow a long book.
- **Scrolling or zooming the map.** This hides the whole book, which is the map's point.
- **A heat line with no colour.** This loses the colour filter's mirror.

### Placing a highlight inside its chapter
A chapter's span is today's column width: `chapterSegments` weights, with the even split for shared documents. The chapter's highlights are spread evenly across that span in book order: the i-th of n sits at `start + (i + 0.5) / n · span`.

This is a presentation choice, not a claim about the text. The loupe, which is what a reader acts on, works per chapter.

The alternative was to pile a chapter's highlights at its start. That stacks them on the ticks, and a long chapter with ten highlights reads as one spike.

### Sparse marks
When fewer than `SPARSE_BELOW` (12) slices are lit, each lit slice draws at least `SPARSE_WIDTH` (5) points wide. Its centre is clamped so it clears the ribbon's corner radius, and a dot sits under it in the tick band.

A press snaps to the nearest marked chapter within `SNAP` (24) points, so a two-highlight book is two easy targets rather than two hairlines at the rounded ends. The mocks' "first and last of 196 chapters" card is the reference case.

### The loupe
The loupe is plain UI: DOM, SwiftUI or Compose views, not canvas.
- **Size.** It shows `LOUPE_NARROW` (7) chapters under 600 points of tab width and `LOUPE_WIDE` (9) from 600. The breakpoint is the tab's own width, so iOS's list pane and Android's rail layout pick it naturally.
- **Window.** It is centred on the pick and clamped at the book's ends, so the pick moves off-centre near chapter 1 rather than the window running past the start.
- **Columns.** Each chapter is a column of dots, capped at `LOUPE_DOTS` (8), with "+N" for the rest.
- **Placement.** It opens above the ribbon. Above the pinned strip there is no room, so it opens below there.
- **Clubs.** Avatars, up to three then "+N", sit on a chapter's column.
- **Search.** The match count replaces the highlight count.
- **Select mode.** Pressing does not tick anything. Ticking stays with the chapter boxes, because a release that both scrolls and ticks is a surprise on touch.

### One gesture, no hover
- **Web.** `pointerdown` captures the pointer (`setPointerCapture`), `pointermove` moves the pick only while pressed, and `pointerup` jumps. With no hover, a touch device and a mouse behave the same, and nothing sits behind `@media (hover: hover)`.
- **iOS.** `DragGesture(minimumDistance: 0)` on the ribbon.
- **Android.** `pointerInput` with `awaitFirstDown` and drag tracking.
- **Vertical drag.** On touch, a vertical move past `SNAP` points before any horizontal move cancels the loupe and gives the scroll back, so the ribbon never traps a scroll that starts on it.
- **Haptics.** iOS and Android give a selection haptic each time the pick crosses into a new chapter.

### Drawn as one surface
The slices and ticks draw on one canvas per ribbon: a `<canvas>` scaled by `devicePixelRatio`, a SwiftUI `Canvas`, and a Compose `Canvas`. About 480 slices and up to 640 ticks would be too many views or DOM nodes.

The canvas is hidden from assistive technology. The accessible control is the ribbon element itself, and the loupe is real views, so tests and screen readers read the loupe, never the pixels.

### Accessibility as an adjustable control
The ribbon's value is the picked chapter. Each client exposes it with its platform's adjustable semantics:
- **Web:** `role="slider"` with `aria-valuetext` "Chapter 17, 12 highlights".
- **iOS:** `accessibilityAdjustableAction`, with activation jumping.
- **Android:** `semantics { stateDescription; setProgress; onClick }`.

Step keys move between chapters that have highlights, since an empty chapter is never a jump target. The full key map is in the spec.

The alternative was a listbox of chapters, which is accurate but means 196 options to arrow through on a long book.

### The bracket and the pinned strip
Both read which chapter rows are on screen:
- **Web:** an `IntersectionObserver` over the chapter rows and over the ribbon.
- **iOS:** row appearance in the list.
- **Android:** `LazyListState.layoutInfo.visibleItemsInfo`.

The pinned strip is the same component in a compact mode, 20 points tall, with no tick labels.

### One geometry module per client, the same cases
- **Web:** a new pure `bookRibbon.ts` beside `bookMap.ts`. `bookMap.ts` keeps structure, placement and the open rule, and loses `DOT_LIMIT`.
- **iOS:** `BookRibbon.swift` beside `BookMap.swift`.
- **Android:** `BookRibbonGeometry.kt` replaces the column maths in `BookMapGeometry.kt`.

Each module is tested against the same named books from the mocks:
- `short`: 12 chapters;
- `long`: 196 chapters, 91 highlights, reader at 62%;
- `huge`: 640 chapters, 420 highlights;
- `sparse`: 196 chapters, highlights in the first and last only.

The asserted values are slice counts, the busiest slice, sparse widths, snap targets and loupe windows. This keeps the three in step without a shared runtime.

### Removing "Jump to chapter"
The phone control existed because columns were too thin to tap. The ribbon and loupe answer that at every width, so web `JumpToChapter` (`HighlightsBrowse.tsx`) and the iOS and Android menus are deleted rather than kept as a second way to do the same thing.

## Risks / Trade-offs

- [The even spread inside a chapter looks like real positions] → The loupe and every jump work per chapter, so nothing acts on the spread. The wire field remains the named follow-up.
- [The ribbon steals a scroll that starts on it] → A vertical move cancels the loupe before it commits, and a story or UI test pins it on each client.
- [The canvas is invisible to Playwright] → Specs drive the slider by keyboard and read the loupe's DOM and the slider's `aria-valuetext`. Pixel checks stay in Storybook and the Android screenshot test.
- [Three implementations drift] → The same named cases and constants in each client's unit tests.
- [A light highlight colour at 0.32 opacity on the light theme] → The minimum opacity is checked against both themes in the stories and the screenshot test, and raised if a colour fails 3:1 against the ribbon track.

## Migration Plan

This is a client-only change, and each client ships on its own: web, then iOS (built on a mac session), then Android. Rollback is reverting that client's change.

Archive `highlights-book-map` and `add-book-clubs` before validating this change, since its deltas modify the capabilities they create.
