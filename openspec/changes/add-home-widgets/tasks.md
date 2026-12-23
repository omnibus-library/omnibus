# Tasks

Groups 2 and 3 build against the Direction A2 comps and the Widget Catalog on Figma's Feature Proposals › Home Widgets page. Group 1 lands first, so both apps have the request counts to build against.

## 1. Request summary (shared, db, server)

- [x] 1.1 Add `RequestScope` (`mine`, `everyone`, default `mine`) and `RequestSummary` (one `i64` per `RequestState`) to `shared/src/book_requests.rs`. Serde tests in its `tests` module: the default scope, a bad scope failing to decode, and the summary's field names.
- [x] 1.2 Add a grouped count to `db/src/requests/store`: counts by state for one user or for all, with `cancelled` limited to the last 30 days. Check first whether `updated_at` moves on cancel, and use `cancel_at` if it doesn't. Tests:
  - `summary_counts_each_state_for_one_reader`;
  - `summary_counts_every_reader_for_everyone`;
  - `summary_drops_cancellations_older_than_30_days`;
  - `summary_reports_zero_for_empty_states`.
- [x] 1.3 Add `GET /api/requests/summary` to `server/src/backend/requests.rs` behind `RequestsViewer`, with `#[utoipa::path]` and registered with `routes!`. Integration tests in `server/src/backend/requests/tests/`: 200 with counts, `scope=everyone`, 400 for a bad scope, 401 signed out, 404 with requests off, and 5xx on a closed pool.
- [x] 1.4 Run `just openapi-gen` and commit `openapi/openapi.json`. Regenerate the web client so its check passes, with no web UI change.

## 2. iOS

- [x] 2.1 `Features/Home/HomeLayout.swift`: the model, its JSON coding, and the three-step decode (parse, clean, reconcile), plus `StartingSet` and `available(kind:context:)`. Tests in `omnibusTests/HomeLayoutTests.swift`:
  - an unparseable layout resets;
  - a newer `version` resets;
  - an unknown kind is dropped silently;
  - a disallowed size is dropped;
  - a duplicate kind is dropped;
  - an unseen kind waits in Add a Widget and sets the pencil dot;
  - an unavailable kind is filtered when rendering but kept in storage;
  - the Starting Set without clubs and without requests.
- [x] 2.2 `Features/Home/HomePacker.swift`: `pack(items:columns:)` and `paginate(items:rowsPerPage:)`. Tests in `omnibusTests/HomePackerTests.swift`:
  - the shared table: Starting Set, Club First, Requests First, All Small and Big Picture at 3 columns;
  - a later 1×1 backfilling a gap (kept for the upgrade of an ordered layout; superseded by 6.1);
  - the Starting Set on one lone page, split 3 rows and 2;
  - the long iPhone Duo layout: pages 1 and 2 full, and a last page split into Series, then Scanner;
  - a 3×2 pushed past a page break, with a later 1×1 filling the row it left (superseded by 6.2 and 6.3: the row stays empty);
  - a one-row last page left whole;
  - one scroll under 600pt, and under four rows a page (a landscape phone);
  - the cell size growing to fill a tablet's page.
- [x] 2.3 `Features/Home/HomeView.swift`: the grid as one scroll, or two pages side by side scrolling together from 600pt, the page wash (`ContinueHero`'s `washTone` rule), the pencil with its dot, and the reset toast. Then `AppTab` in `OmnibusTabBar.swift` becomes Home, Library, Search, You (Stats leaves the bar), and `MainTabView` starts on Home. A UI test in `omnibusUITests`: a fresh install lands on Home showing the Starting Set.
- [x] 2.4 The widgets, one view per kind under `Features/Home/Widgets/`, each with its own cache-first loader, skeleton, error and empty states. Current Read at 3×2 reuses `ContinueHero`, and swipes with page dots at every size. Unit tests:
  - the Requests fold (Chosen into On its way, Cancelled out of the pie and the total, slices in the Requests page's groups and tones);
  - the Shelves pick (favorites, then recently updated, the count per size);
  - the Stats figure → `StatsRange` mapping;
  - the Library sort passed on to the Library screen.
- [x] 2.5 Edit mode: − badges, outlines, a jiggle that respects reduced motion, the size picker popover with its Options row, the empty + outline, the Add a Widget sheet with its size page, and long-press reordering. The layout is saved on Done. UI tests:
  - resize Clubs to 3×1 (superseded by 6.3: resize Shelves to 3×2, since a size that doesn't fit is refused);
  - remove Stats and add it back from +, the size page starting on 2×1;
  - add Series at 2×1 from +;
  - drag Current Read below Clubs (superseded by 6.3: drag Shelves down a row, leaving its row empty);
  - an offline edit that survives a relaunch.
- [x] 2.6 `AccountView` gets a Stats row, beside its Requests row, and, under a Testing heading among its settings, the "Start on Library" toggle. Nothing else on You changes. UI tests: Stats opens from You, and the toggle brings back Library, Search, Stats, You.
- [x] 2.7 Snapshot or screenshot tests of Home's Starting Set in Atrium, Pure Black, Light and Sepia, checked against the A2 Themes row.

## 3. Android

- [x] 3.1 `data/home/`: the `HomeLayout` model, kotlinx-serialization JSON, the DataStore, and the three-step decode, with `StartingSet` and `available`. Unit tests in `src/test/.../data/home/HomeLayoutTest.kt`, mirroring 2.1 case for case.
- [x] 3.2 `feature/home/HomePacker.kt`. Tests in `src/test/.../feature/home/HomePackerTest.kt`, mirroring 2.2's table.
- [x] 3.3 `feature/home/HomeScreen.kt` and `HomeViewModel.kt`: the grid as one scroll, or two pages side by side scrolling together from 600dp, beside `OmnibusNavigationRail`, the wash through `ui/theme/Oklch.kt`, the pencil dot, and the reset toast as a Snackbar. `ShellTab` becomes Home, Library, Search, You with `Start = Home`, on the tab bar and the rail. Tests:
  - a `ShellTab` test for the order and start tab;
  - screenshot tests in `screenshotTest` for the Starting Set at 412dp and 851dp, in Atrium and Light.
- [x] 3.4 The widgets under `feature/home/widgets/`, with the same states as 2.4. Current Read reuses `ContinueCards`' hero. Unit tests mirror 2.4.
- [x] 3.5 Edit mode: − badges, outlines, no jiggle, the size bottom sheet with its Options row and no remove button, the empty + outline, the Add a Widget sheet with its size page, and long-press reordering. The layout is saved on Done. Device tests in `androidTest` mirror 2.5's flows.
- [x] 3.6 `feature/you/YouScreen.kt` gets a Stats row and the "Start on Library" toggle, as in 2.6. Device tests (`YouScreenTest`) cover the Stats row and the switch; unit tests (`ShellTabTest`, `ShellViewModelTest`) cover the toggle swapping the bar to Library, Search, Stats, You.

## 4. Design system and Figma

- [ ] 4.1 Fold the shipped A2 frames into Core: Home (Mobile) gets its own page pair, with `Home (Web)` holding only its `Header`. Set the Feature Proposals page to `Shipped`, with the Decision naming the PRs (omnibus-figma: Folding shipped work in).
- [ ] 4.2 Move the new parts into DS · Components: the widget shells at each size, the size picker with its Options row, the Add a Widget sheet and its size page, the empty + outline, the − badge, the reset toast, the pencil dot, the local Book Fan, and `Icon/Home` (into DS · Foundations). Then republish and swap instances in Core and Feature Proposals (omnibus-figma: Components on approval).

## 5. Follow-up

- [x] 5.1 Remove the "Start on Library" toggle, and the Stats tab only it put on the bar, from iOS and Android: Home is the first tab for good.

## 6. Blank spaces on the grid

Groups 2 and 3 shipped Home with first-fit packing. This group lets a reader leave cells empty, on both clients, with the same rules and the same test cases.

- [x] 6.1 Save each widget's cell on iOS and Android: the layout becomes version 2, with a column and a row on each item, and an ordered (version 1) layout is placed once, in its order, and saved back on load. Tests (`HomeLayoutTests` and `HomeLayoutTest`, twin cases):
  - a version 1 layout is read first-fit in its order and marked upgraded;
  - a version 2 layout's cells are read as saved;
  - an item whose column or row is missing, a string, a boolean, fractional or off the grid is dropped, and `1.0` reads as 1;
  - an item whose cells overlap another's or run past the 3 columns is kept;
  - the Starting Set's cells, and the layout surviving the store.
- [x] 6.2 Android: widgets stay where they're put. `visiblePlacements`, first gap, paging by layout rows (`firstRow`), edits by cell (add, remove, resize, move, `nearestFit`), the drop target, and the screen and view model wired to them. Unit tests in `HomeLayoutTest`, `HomePackerTest`, `HomeEditorTest` and `HomeViewModelTest`, and device tests in `HomeEditModeTest`.
- [x] 6.3 iOS: the twin of 6.2, with the same cases under the same names in `HomeLayoutTests`, `HomePackerTests`, `HomeEditingTests` and `HomeModelTests`, and `HomeEditUITests` rewritten where it encoded the old drag and resize.
- [x] 6.4 Edit mode draws each run of empty cells as one dashed slot and the drop target in a stronger look, on both clients. Unit tests for the slots (`HomePackerTest` and `HomePackerTests`), and Android screenshot tests for Home with gaps, editing and not.
- [ ] 6.5 Fold Gaps · iOS and Gaps · Android into Core, and add the Gap and Drop Slot parts to DS · Components, once this ships (omnibus-figma: Folding shipped work in).

## 7. Live preview on Add a Widget

- [x] 7.1 The size page draws the real widget with the reader's data at the size picked, on both clients. The kind it shows loads while the page is open (`HomeModel.preview` and `endPreview`, `HomeViewModel.preview` and `endPreview`) and is let go when the page closes, unless it was added. Tests: `HomeModelTests` and `HomeViewModelTest` for the load, following the size (Android), letting go, and keeping it once added; `HomeEditModeTest` for the preview's data and the page's preview calls.
- [ ] 7.2 Redraw the Add · Size frames on the Home Widgets A2 page from the shipped build (omnibus-figma).
- [ ] 7.3 Fold the redrawn Add · Size frames into Core and update the size-page part in DS · Components (omnibus-figma: Folding shipped work in).
