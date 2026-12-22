# Design

## Context

See proposal.md for the motivation and the four specs for the behaviour. The comps are Direction A2 · Springboard, Quiet Editing, plus the Widget Catalog beside it, on the Home Widgets page of Figma's Feature Proposals file. The direction's decisions were settled in a design interview on 2026-12-12.

**The shell today:**
- iOS: `App/MainTabView.swift` starts on `AppTab.library`. `AppTab` lives in `Design/Components/OmnibusTabBar.swift`, with the cases Library, Search, Stats, You. On a compact iPhone, `OmnibusTabBar` replaces the system bar. Clubs, wishlists, requests and shelves are pushed `Destination`s, and clubs are pushed from You (`AccountView`).
- Android: `feature/shell/ShellTab.kt` holds Library, Search, Stats, You, with `Start = Library`. `ShellScaffold` picks the tab bar, or `OmnibusNavigationRail` at 600dp and wider.
- Web: `/` renders Library, and phone widths have no bottom bar. None of this changes.

**Where each widget's data comes from:**
- Current Read: `GET /api/progress/recent`, the same feed as iOS `ContinueHero` and Android `ContinueCards`.
- Clubs: `GET /api/clubs`. `ClubSummary` carries `current_book` and per-member `progress`. When an admin has turned clubs off, the route answers 403 with the body `clubs_disabled`.
- Requests: the new summary (below), plus `GET /api/requests?user=` for the 2×2 and 3×2 list. Clients read `UserSummary.book_requests` (on/off) and `can_start_requests` from `/api/auth/me`.
- Wishlist: `GET /api/wishlists`. A non-empty `holdings` means the book has arrived.
- Stats: `GET /api/stats` with a `StatsRange` (`week`, `month`, `year`, `all_time`) that matches the figure. The streak comes from `current_streak_days`, and minutes today from `daily_goals`.
- Library: the total from `GET /api/ebooks`' `X-Total-Count`, the format mix from `GET /api/library-composition`, and covers from `GET /api/ebooks` in the widget's `SortKey`.
- Shelves: `GET /api/shelves`. It has a favorite flag, a book count, and up to four member uuids for covers.
- Series: `GET /api/series/in-progress`. Its own docs say it was built for a home page.
- Scanner: iOS `Features/CheckIn/`, Android `feature/scan/` (CameraX).

**Constraints:**
- Rule 08: the offline outbox queues content only. A home layout is configuration, so it never goes near the outbox. That's why the layout is stored on the device and editing works offline.
- Rule 13: the summary's wire types live in `shared/`, and `just openapi-gen` runs after the route lands.
- Every comp, the themes included, reuses DS parts: the Continue Hero, the Book Fan (the `ResumeStack` fan, now a local part on the Feature Proposals page), `Icon/Pencil`, the tab bar and the rail. The one new glyph is `Icon/Home`, a local part until the DS gains a house.

## Goals / Non-Goals

**Goals:**
- One layout model and one placement rule, implemented the same way on iOS and Android, so a layout means the same thing on a phone, a Fold and a Duo.
- Every widget is a thin view over a feed that already exists. Only the request counts are new on the server.
- Changing Home can never strand a screen (Stats stays on You, Library on its tab), cost a reader their data, or need the network.

**Non-Goals:**
- Syncing layouts between devices. A later change can lift the stored model to a `users` column, because the model is already plain JSON.
- The web client, the WidgetKit extension, Highlights, Authors, club unread notes, and Android theme choice.

## Decisions

### The layout model
- `HomeLayout { version: Int, placements: [Placement(item, column, row)], seen: [WidgetKind], lastSizes: [WidgetKind: Size] }`, where `HomeItem { kind: WidgetKind, size: Size, options: [String: String] }`. The version is 2.
  - A `Placement` is an item and its cell: the column (0 to 2) and row (0 and down) of its top leading cell. The cell sits beside the item, not inside it, so a widget's views and loaders never see it. The list's order is the order the layout was saved in, which only breaks ties (see Packing).
  - The kind stays a widget's identity, since each kind is on Home at most once.
  - `seen` lists every kind this layout has met, so a new kind can be told apart from a removed one.
  - `lastSizes` remembers the size of a removed widget, so Add a Widget starts on it.
- It is stored as JSON: iOS `UserDefaults` key `omnibus.home.layout`, Android DataStore `home.layout`. That's the same split the theme and the library sort use today.
- `WidgetKind` and `Size` are string-keyed enums, and `options` is a string map (`sort`, `scope`, `figure`). An unknown string therefore drops one entry instead of failing the whole decode, which is what the update rule needs.
- **Why not a server column now?** Interview decision: less work for v1, and offline editing needs nothing. The JSON shape is the same one a later sync would store.

### Decoding
Decoding runs in three steps, and each step is a pure function with its own tests:
1. **Parse.** If the JSON doesn't parse, or `version` is missing or newer than the app knows (2), the result is `.reset`: save the Starting Set and show the toast once.
2. **Clean.** Drop items with an unknown kind, a size the kind doesn't allow, a duplicate kind, or (from version 2) a column outside 0 to 2 or a row outside 0 to 1000, or one that is missing, a string, a boolean or not a whole number (a whole number written as `1.0` counts). This is silent. An item whose cells overlap another's, or run past the 3 columns, is kept: Home shows it at its first gap, and the next edit stores that. Dropping or resetting for one bad entry would cost the reader the rest of their layout.
3. **Reconcile.** Kinds the app offers that aren't in `seen` wait in Add a Widget and set the pencil-dot flag. They're added to `seen` once edit mode opens.

A version 1 layout (an ordered list, no cells) is placed once, each item at the first cell where it fits in its order, hidden kinds included, so it shows as it did in one scroll. A widget hidden at the upgrade keeps its cells and comes back to them. The result is flagged `upgraded`, and loading writes it back as version 2.

Availability isn't part of decoding. It is a filter applied when rendering (see below), so a widget whose feature comes back is still in the saved layout.

### Packing
- Each widget sits at the cell its placement stores, so the reader can leave a cell or a row empty. Nothing packs or backfills at draw time. `visiblePlacements` filters by availability, then takes the widgets in saved order and keeps each at its saved cell when it fits among those already kept (inside the 3 columns, clear of another kind). The rest, which are a widget whose cells another took and one saved outside the grid, go in the same order to their first gap. The result is in reading order, row first, then column.
- A *first gap* is the first cell in reading order, scanning down from row 0, where a widget fits, and column 0 of the row under the last row when none does. `pack(items)` gives each item, in order, its first gap among those before it. It only upgrades version 1 layouts and builds the Starting Set; Add a Widget uses `firstGap` among the widgets shown.
- There are always 3 columns. When a page would be narrower than the narrowest phone (375pt, 360dp), or would hold fewer than four rows (a phone in landscape), Home is one scroll over the rows of the layout, with no page breaks.
- Otherwise Home shows pages: `paginate(placements, rowsPerPage, rows)` takes the layout's rows in order, from 0 to the last row, and gives each the current page's next row, empty or not. A row where a two-row widget starts closes the page when it would otherwise take the page's last row, and starts the next page instead. The closed page holds one row fewer, and the room left at its foot is not a cell. Each page records the layout row it starts at (`firstRow`) and how many rows it holds. If the page count comes out odd, the last page is split at the row boundary nearest its middle that no widget crosses, the extra row going to the leading side; a one-row last page stays whole.
- Odd pages stack on the leading side and even pages on the trailing side, in two columns that scroll together, so an open phone shows pages 1 and 2 and a page down shows 3 and 4. The scroll runs free; it doesn't snap to page breaks.
- Home is never wider than two pages (six cells). On one continuous screen (a Fold, a tablet) the cells grow to fill each page: `(pageWidth - margins - 2 × gutter) / 3`.
- `rowsPerPage` is the number of rows that fit the height Home has on screen. Each page is half the window wide, or one screen of a two-screen device. It's worked out when laying out and never stored, so the same layout opens the same way on any device.
- **Why pages, not 6 columns:** the leading screen of an open phone matches the closed phone, and a long Home reads like a book. **Why split a lone last page:** a short Home, the Starting Set included, would otherwise open with the trailing screen blank.
- Cell size and gutters come from the comps: 112pt cells with 12pt gutters on a 402pt phone. Wider pages use the formula above.
- On the iPhone Duo, opened flat or partly, each page keeps to its own screen, either side of the hinge, and both are as wide as the narrower screen (the one beside the side bar), the hinge region standing in for their inner margins. iOS reports the hinge's region even when the phone is flat, as an inactive region, so the pages don't move as it folds. That's 109pt cells on the simulator's Duo (the comps' screens gave 101pt), which leaves room for five rows a page.
- The packer and the paging are pure, so both platforms test them with the same table of layouts, including those in the A2 row (Starting Set, Club First, Requests First, All Small, Big Picture) and the two iPhone Duo rows (a short Home and a long one), and the Gaps layout from the comps.

### Availability
`available(kind, context) -> Bool` reads three facts:
- `clubsDisabled`, set only when `/api/clubs` answers 403 `clubs_disabled`. Unknown is not off.
- `bookRequests`, from `/api/auth/me`.
- `hasCamera`.

Rendering, Add a Widget and the Starting Set all pass through this filter. The stored layout never does.

### The page wash
- The wash uses the book of the first widget in reading order: Current Read's book on the page showing, or Clubs' current book.
- On iOS it is a `LinearGradient` from the tone at the theme's wash lightness to `bg0`, the same `washTone` rule `ContinueHero.swift` uses (0.24 on a dark ground, 0.93 on a light one, chroma × 0.6).
- Android ports the same rule through `ui/theme/Oklch.kt`. Android has only Atrium and Light.

### Widget states
- Each widget owns a small loader that is cache-first: it shows the last good value immediately, then refreshes.
- The cache is the client's existing response cache where one exists. Otherwise it is an in-memory copy for the session.
- A failure with no cache shows "Couldn't load" with a Retry action. Empty is decided per widget, from its data.

### Editing
- iOS draws the jiggle as a ±0.8° alternating rotation animation, and skips it under `accessibilityReduceMotion`. Android outlines only, which matches the Pixel launcher.
- The size picker is a popover on iOS and a `ModalBottomSheet` on Android. Its Options row opens a menu of the kind's options, the same pattern the catalog's `Library / Sort`, `Stats / Figures` and `Requests / Scope` frames show.
- Moving uses a long press then a drag on both platforms: iOS's long-press recognizer and Android `detectDragGesturesAfterLongPress`. Nothing reflows while a widget is held. Its drop target is the grid cell whose top leading corner is nearest the held widget's top leading corner, among the cells where its width fits the 3 columns (the drawn corner is the lifted box's on Android, and the finger less half the widget's size on iOS, where the widget is centred on the finger). The drop is taken only when every cell the widget would cover is on the target's page and is empty or its own, the + outline's cell counting as empty. Otherwise there is no target, and letting go puts the widget back. Only that widget moves, and the cells it left stay empty.
- Edit mode adds two empty rows under the last widget (as tall as the tallest widget), so any widget can be dropped below everything, and draws each run of empty cells within a row as one dashed slot in the drop slot's look. The + outline sits in the first empty cell after the last cell any widget covers.
- An edit that moves, adds or resizes a widget stores the shown widgets first, at the cells they show at, in reading order, and the hidden widgets after them unchanged. The saved layout is then what the screen shows, and the widgets the reader arranged win over one that comes back from hidden. Removing leaves the others' cells alone.
- Resize keeps the widget's cell and is refused unless the new size fits there, its own cells counting as empty. Move earlier and Move later (the accessibility actions) go to the nearest cell before or after the widget's own, in reading order, where it fits, and are offered only when there is one.
- The layout is written only on Done.

### The request summary
- `GET /api/requests/summary?scope=mine|everyone` returns `RequestSummary { looking, choose, chosen, on_its_way, ready, stuck, cancelled }` (all `i64`). `RequestScope` is a serde enum, so a bad value is a 400 from the query extractor.
- It reuses the `RequestsViewer` extractor, so requests being off answers 404 just as `GET /api/requests` does.
- The db side is one grouped `COUNT(*) … GROUP BY state` in `db/src/requests/store`, with `cancelled` limited to rows cancelled in the last 30 days. Check whether `updated_at` moves on cancel; if it doesn't, use `cancel_at`.
- The client folds `chosen` into On its way and leaves `cancelled` out of the pie and the total. The slices use the Requests page's own groups and dot tones (`RequestTone` on iOS and Android: Needs you is the accent, On its way and Looking are ink, Ready is ok, Stuck is bad), so the widget and the page agree in every theme. Folding on the client keeps the API honest about the states it really has.

### Start on Library
- One boolean, iOS `UserDefaults` `omnibus.startOnLibrary` and Android DataStore `shell.startOnLibrary`. It's read when the shell builds its tabs: on, the tabs are the old Library, Search, Stats, You. Home's code stays in place, just unreachable.
- It lives among You's settings under a "Testing" heading, so its temporary status is visible. Not in iOS `SettingsView`, which is admin-only server settings.

## Risks / Trade-offs

- **Two implementations of the packer and the decoder** could drift apart → both platforms test against the same table of cases, written into tasks 2.1 and 3.1, and the A2 comps are the reference.
- **Stats needs up to two `/api/stats` calls** (the figure's range, and the week for the bars), and the payload is heavy → it's cached per range for the session. A lightweight summary route is follow-up work if it shows up as slow.
- **A device-local layout** means a reader with two phones sets Home up twice → accepted for v1. The model is ready to move to the server.
- **"Unknown is not off" for clubs** means a reader on a flaky connection sees an error tile instead of Clubs disappearing → that's what the spec asks for, and it matches `TopNav`'s rule on the web.

## Migration Plan

- No data migration on the server: Home starts from the Starting Set on each device.
- A version 1 layout already on a device is upgraded in place: it is placed once, in its order, and saved back as version 2 on load. An app that only knows version 1 reads a version 2 layout as newer and resets it, which is the existing rule for a newer version.
- Ship order: the server summary first (group 1), then iOS and Android in either order. A client that ships before the server change has no counts and shows Requests' error state.
- Rollback: the Start on Library toggle restores the old tab bar on a device. A bad build is fixed by the next build. Nothing server-side needs undoing.

## Assumptions

These were not covered in the interview; the comps or the implementation can override them:
- Clubs swipes between the reader's clubs in clubs-list order.
- Stats' bars show the last 7 days from 2×1 up.
- The Shelves 1×1 shows the shelf count.
- A widget added from + goes in the first gap it fits, or below the last row, at the size picked on the sheet's second page.
- The jiggle respects reduced motion.
