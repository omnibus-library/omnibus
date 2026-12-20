# Proposal

## Why

The iOS and Android apps open on Library, and everything else a reader cares about (their clubs, requests, wishlist, shelves, series in progress) sits one or two taps deep behind You. Readers use those areas differently, so no single landing page suits everyone. A customizable Home made of widgets, in the spirit of the iOS and Android home screens, lets each reader put the areas they use first, at the size they want, and drop the ones they don't. The design is Direction A2 · Springboard, Quiet Editing on the Home Widgets page in Figma's Feature Proposals file.

## What Changes

- **Home becomes the first tab** on iOS and Android, so the tabs read Home, Library, Search, You. Library keeps its tab, and Stats moves from the tab bar into You.
- **Ten widgets**: Current Read, Clubs, Requests, Wishlist, Stats, Library, Shelves, Series, Search and Scanner. Each comes in 1×1, 2×1, 3×1, 2×2 and 3×2. Search and Scanner stop at 3×1. Current Read at 3×2 is the Continue Hero the Library tab shows today. It is an ordinary widget, so it can be moved or removed.
- **The grid**: 3 columns that scroll vertically. Widgets pack densely in list order, and there is no free placement. From 600 points or dp up (an open Pixel Fold or iPhone Duo, a tablet), Home is cut into pages one screen tall and shows two side by side, like a book: pages 1 and 2, then 3 and 4 a page down. When the last page would sit alone, its rows are shared out between the two sides, so neither screen is left blank. Home is never more than six cells wide, so on a tablet the cells grow to fill each page. A phone turned sideways, too short for four rows a page, stays one scroll. The scroll runs free, with no snapping.
- **The page wash**: when Home leads with one book, the top of the page takes that cover's CoverIdentity tone. That book is the hero's, or the club's when Clubs is first. The tone follows the theme's light or dark lightness rule. With no single book leading, there is no wash.
- **Editing**:
  - A pencil button turns on edit mode. Each widget gets a − badge and an outline in the page's ink, and on iOS the widgets jiggle.
  - Tapping a widget opens a size picker with an Options row for that widget's settings (sort, scope, which figure).
  - + at the top, or an empty + outline after the last widget, opens Add a Widget: a sheet of the widgets not on Home, where picking one opens a second page to choose its size. A removed widget goes back to that list. A long-press drag reorders widgets.
- **The layout lives on the device**, in UserDefaults on iOS and DataStore on Android. It is not synced, and editing works offline. The stored layout is versioned:
  - Entries a version doesn't know are dropped.
  - A layout that can't be read resets to the Starting Set and shows the toast "Home was reset to its starting layout". Nothing is reported to the server.
  - Widgets added by a later app version wait in Add a Widget, with a dot on the pencil.
- **The Starting Set** is the default layout: Current Read 3×2, Clubs 2×1, Requests 1×1, Wishlist 1×1, Stats 2×1 and Shelves 3×1, less any widget that isn't available.
- **Availability**: a widget whose feature is unavailable is offered nowhere, not on Home, in Add a Widget or in the Starting Set. That covers Clubs when an admin turned clubs off, Requests when the server has book requests off, and Scanner on a device without a camera. The widget returns to its saved place when the feature comes back.
- **Each widget loads on its own**: a skeleton while loading, cached data or "Couldn't load" with a Retry action on failure, and a one-line nudge into the matching screen when it's empty.
- **Clubs** shows the club, its current book, the member count and progress. It has no new-notes count.
- **Requests** counts states through a new `GET /api/requests/summary?scope=mine|everyone`. Its Options row switches between Mine and Everyone, and Mine is the default.
- **You gains a section list**: Library, Shelves, Series, Stats, Clubs, Wishlist and Requests (Clubs and Requests only while they're on). Home is the reader's shortcuts and You the way to everything, so they overlap on purpose, and removing a widget never strands a section. The rest of You, its settings included, doesn't change.
- **A temporary "Start on Library" toggle** in Settings, stored on the device and off by default, brings back the old tab bar (Library, Search, Stats, You). It is a test-period escape hatch, and a later change removes it.
- **Out of scope**:
  - the web client, at every width;
  - the iOS system widgets (WidgetKit's `ContinueWidget`);
  - the Highlights widget, which is drawn as a future feature;
  - the Authors widget, drawn in the catalog but left for a later change, since Android has no Authors screen and neither app has an author sort;
  - Authors in You's section list, for the same reason;
  - a club new-notes or unread count;
  - an Android theme picker;
  - free placement or gaps in the grid;
  - syncing a layout between devices;
  - reporting client errors to the server.

## Capabilities

### New Capabilities
- `home-screen`: Home as the first tab on iOS and Android, the grid and how it reflows by width and screen count, the page wash, what tapping a widget opens, each widget's loading, error and empty states, the You section list, and the temporary Start on Library toggle.
- `home-widgets`: the ten widgets, their sizes, what each shows at each size, their options, the Starting Set, and when a widget is available.
- `home-layout-editing`: edit mode, resizing, removing, adding from Add a Widget, reordering, saving the layout on the device, and how a saved layout survives app updates and corruption.
- `request-summary`: the REST endpoint that counts book requests by state for one reader or for everyone.

### Modified Capabilities
<!-- None. openspec/specs/ holds only shelf-favorites. The Shelves widget reads the favorite flag that spec already defines and doesn't change it. -->

## Impact

- **server**: a new `GET /api/requests/summary` in `server/src/backend/requests.rs`, with a count query in `db/src/requests/store`. The route ends with `just openapi-gen`.
- **shared**: a `RequestSummary` wire type and a `RequestScope` query enum in `shared/src/book_requests.rs`.
- **omnibus-ios**:
  - `App/MainTabView.swift` and `Design/Components/OmnibusTabBar.swift` (`AppTab` gains `home`);
  - a new `Features/Home/` with the grid, the widgets, edit mode, and layout storage;
  - `Features/Library/ContinueHero.swift`, which becomes the Current Read widget at 3×2;
  - `AppTab` in `OmnibusTabBar.swift` becomes Home, Library, Search, You. `AccountView` gains the section list and, among its settings, the toggle. `Features/Settings/SettingsView.swift` is admin-only server settings and is unchanged.
- **clients/android**:
  - `feature/shell/ShellTab.kt` (`Home` becomes `Start`), `OmnibusTabBar.kt` and `OmnibusNavigationRail.kt`;
  - a new `feature/home/` package and a `data/home/` DataStore;
  - `feature/library/ContinueCards.kt`;
  - `ShellTab` becomes Home, Library, Search, You. `feature/you/YouScreen.kt` gains the section list and the toggle.
- **frontend-js**: untouched, apart from the regenerated API client.
- **No migration**. Layouts never reach the server.
- **Figma**: Feature Proposals › Home Widgets, Direction A2 (chosen), and the Widget Catalog. When the change ships, the chosen frames fold into Core and the new parts move into DS · Components.
