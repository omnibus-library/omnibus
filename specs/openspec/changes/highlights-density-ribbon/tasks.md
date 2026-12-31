# Tasks

## 1. Prerequisite

- [ ] 1.1 Finish task 7.1 of `highlights-book-map` and archive it, and archive `add-book-clubs`, so `book-highlights` and `shared-notes` exist under `openspec/specs/`. Verify with `openspec validate highlights-density-ribbon --strict`

## 2. Web: geometry

- [ ] 2.1 Add the pure module `frontend-js/src/pages/BookDetail/bookRibbon.ts`. It covers:
  - **slices:** `SLICE` = 3, opacity `0.32 + 0.68·sqrt(count/busiest)`, the dominant colour with ties in `HIGHLIGHT_COLORS` order, and the even in-chapter spread over `chapterSegments` spans with shared documents split;
  - **ticks;**
  - **sparse marks:** `SPARSE_BELOW` 12, `SPARSE_WIDTH` 5, clamped off the ends;
  - **snap:** `SNAP` 24;
  - **loupe:** the window (7 or 9 at the 600-point tab width, clamped at the book's ends) and the column dots (capped at 8, plus "+N");
  - **keyboard steps:** the next or previous chapter with highlights, a tenth of the book, first and last;
  - **search and colour:** tinting and greying.

  Prove it with `bookRibbon.test.ts` over the named books `short`, `long` (196 chapters, 91 highlights, at 62%), `huge` (640/420) and `sparse` (first and last of 196). The cases:
  - slice counts at 390 and 1440;
  - the busiest slice at full strength;
  - a dominant-colour tie;
  - sparse widths and the end clamp;
  - a snap within and past 24;
  - loupe windows at chapters 2 and 40, narrow and wide;
  - "+15" for 23 highlights;
  - the keyboard steps skipping empty chapters.
- [ ] 2.2 Remove `DOT_LIMIT` and the dots-or-bars rule from `bookMap.ts`, keeping structure, placement, `initialOpenChapters()` and `chapterRows()`. Move or delete the matching `bookMap.test.ts` cases, and keep the rest passing. List `bookRibbon.ts` with the pure helpers in `frontend-js/README.md`

## 3. Web: ribbon and loupe

- [ ] 3.1 Replace `BookMapView.tsx` with a ribbon component:
  - a canvas scaled by `devicePixelRatio`, hidden from assistive technology;
  - ticks, the "You · N%" pin, and the loading and failure states through `components/Loading`, never from `?? []`;
  - a `role="slider"` element with `aria-valuetext`;
  - pointer capture for press, drag and release with no hover styles, Escape to cancel, and a vertical drag past 24 to cancel and keep the scroll;
  - the loupe as DOM, opening above the ribbon and staying inside the tab.

  Jumps go through the existing chapter-open and All-view paths, including the nearest chapter with highlights. Delete `JumpToChapter` from `HighlightsBrowse.tsx`. Prove it with `play`s in `Highlights.map.stories.tsx`:
  - 196 chapters at 390 and 1440;
  - press, drag and release opening chapter 17;
  - a release from All sorted by newest;
  - a hover showing nothing;
  - Escape not moving the list;
  - a vertical drag cancelling;
  - the sparse book with both marks visible and snapping;
  - structure loading and failed;
  - no position.
- [ ] 3.2 Add keyboard and reduced motion, and prove each with a story `play`:
  - Left and Right, Page Up and Page Down, Home and End, then Enter jumping;
  - the loupe appearing with no transition under `prefers-reduced-motion`.

  Update `Accessibility.stories.tsx`: `TouchTargetsAtPhoneWidth` and the focus-ring plays cover the ribbon and drop "Jump to chapter"
- [ ] 3.3 Add the bracket and the pinned strip.
  - Use an `IntersectionObserver` over the chapter rows and the ribbon.
  - Show the bracket only in book order.
  - Pin a 20-point compact strip with the loupe opening below it.

  Prove it with story `play`s: the bracket spanning chapters 28–29 after scrolling, no bracket when sorted by newest, and the strip appearing past the ribbon and jumping

## 4. Web: search, colour and clubs on the ribbon

- [ ] 4.1 Make search tint the matching slices and grey the rest, with match counts in the loupe and the summary line unchanged. Make a colour filter grey the other colours' slices. Prove it in `Highlights.search.stories.tsx` (14 matches in 7 chapters: tint, grey, the loupe's counts and no numbers on the ribbon) and with a story `play` choosing rose
- [ ] 4.2 Move clubmates' avatars into the loupe, up to three then "+N", named "Notes from N club members". Keep locked notes and the count off the ribbon and the loupe. In select mode a release only scrolls. Prove it in `Highlights.clubs.stories.tsx` (five clubmates showing three and "+2" in the loupe, and no count at 390 or 1440) and with a select-mode story where a release ticks nothing and the chapter box still ticks
- [ ] 4.3 Move the club Notes tab to the ribbon through the shared component. Prove it in `pages/Club/ClubNotes.map.stories.tsx`: notes ahead stay off the ribbon and the loupe, and a search tints and greys

## 5. Web: end to end and docs

- [ ] 5.1 Update the Playwright `book_detail.spec.ts` highlights flow and its page objects (`HighlightsToolbarComponent.ts` or a new ribbon component) to drive the ribbon by keyboard and read the loupe and `aria-valuetext`. Remove "Jump to chapter" selectors. Verify with `just lint-ts` and `just e2e-ci tests/flows/book_detail.spec.ts`, and update `.claude/rules/04a-playwright-surfaces.md` per rule 98
- [ ] 5.2 Describe the ribbon, the loupe and the pinned strip in `site/src/docs/highlights-and-bookmarks.html` (replacing the column map and "Jump to chapter" text), and update `docs/qa/agentic_exploration/flows/browsing_book_details.md`. Verify with `just site-docs-check`

## 6. iOS (mac session)

- [ ] 6.1 Add `omnibus-ios/omnibus/Features/BookDetail/BookRibbon.swift`, the geometry from 2.1 with the same constants. Remove the dots-or-bars rule from `BookMap.swift`. Prove it with `BookRibbonTests.swift` over the same named books and cases as 2.1, and keep `BookMapTests.swift` passing. Verify with `just ios-test`
- [ ] 6.2 Replace `BookMapView.swift`'s columns with the ribbon:
  - a SwiftUI `Canvas`, with the loupe as views and `DragGesture(minimumDistance: 0)` with the vertical cancel;
  - a selection haptic on each new chapter;
  - `accessibilityAdjustableAction` with activation jumping;
  - reduced motion;
  - the bracket and the pinned strip.

  Remove the "Jump to chapter" menu. Move the avatars into the loupe, and move the club Notes tab to the ribbon. Prove the model with `BookMapSharedNotesTests.swift` (avatars per loupe chapter, no locked marks). Prove the screen with an `ios-validate` tour on iPhone upright, iPad two-pane and the Duo. Verify with `just ios-build` and `just ios-test`

## 7. Android

- [ ] 7.1 Add `BookRibbonGeometry.kt` in `feature/bookdetail/highlights/`, the geometry from 2.1 with the same constants. Remove the column and dots-or-bars maths from `BookMapGeometry.kt` and `BookMap.kt`. Prove it with a Kotest `BookRibbonGeometryTest.kt` over the same named books and cases as 2.1, updating `BookMapGeometryTest.kt` and `BookMapTest.kt`. Verify with `./gradlew test`
- [ ] 7.2 Replace `BookMapView.kt`'s columns with the ribbon:
  - a Compose `Canvas`, with the loupe as composables and `pointerInput` press, drag, release and vertical cancel;
  - a selection haptic;
  - `semantics { stateDescription; setProgress; onClick }`;
  - reduced motion through the animator scale;
  - the bracket and the pinned strip from `LazyListState.layoutInfo`.

  Remove the "Jump to chapter" menu and its strings in `strings_book_detail_highlights.xml`. Prove it with:
  - `BookMapViewTest.kt` (instrumented): a press and release opening chapter 17, the semantics stepping and activating, and the sparse book's snap;
  - a screenshot test under `app/src/screenshotTest/.../feature/bookdetail/highlights/` for the long, sparse, searching and pinned states in light and dark.

  Verify with `./gradlew test connectedAndroidTest testDebugScreenshotTestDefaultTestSuite lint`

## 8. Integration

- [ ] 8.1 Run the frontend-js checks from `frontend-js/README.md` and `just lint-css`. Then run `ui-validate` on a 196-chapter book, a sparse book and a 15-highlight book at 1440px and 390px against `browsing_book_details.md`, and run `openspec validate highlights-density-ribbon --strict`

## Workflow follow-up

- Fix the "Android has no map" copy in the A and F mock pages, which predates `BookMapView.kt`.
- A within-document position on the highlight wire type would let the ribbon place highlights exactly instead of spreading them.
- Archive the change after review.
