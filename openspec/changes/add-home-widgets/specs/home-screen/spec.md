# Spec Delta

## Purpose

Home is the screen a signed-in reader lands on in the iOS and Android apps: a grid of widgets for the parts of the library they use, where and at the sizes they chose.

## ADDED Requirements

### Requirement: Home is the first tab on iOS and Android
On iOS and Android, the signed-in shell SHALL open on Home. The tabs SHALL read Home, Library, Search and You, in that order. Library SHALL be the same Library tab as before this change, and Stats SHALL leave the tab bar for You. On Android at 600dp and wider, the navigation rail SHALL carry the same four destinations. The web client SHALL be unchanged.

#### Scenario: Signing in lands on Home
- **WHEN** a reader signs in on iOS or Android
- **THEN** Home is the selected tab and shows the reader's layout

#### Scenario: Stats from You
- **WHEN** a reader wants their stats and Stats isn't on Home
- **THEN** they open You and tap Stats

#### Scenario: The web is untouched
- **WHEN** a reader opens the web client at any width
- **THEN** it lands on Library as it does today

### Requirement: Start on Library puts the old first tab back
iOS and Android Settings SHALL have a "Start on Library" toggle, stored only on the device and off by default. It SHALL sit among the settings on You. While it is on, the tabs SHALL be exactly as they were before this change (Library, Search, Stats, You), and Home SHALL not be shown. This toggle is temporary and is removed by a later change.

#### Scenario: Toggle on
- **WHEN** a reader turns on Start on Library and returns to the tabs
- **THEN** the tabs read Library, Search, Stats, You, and Home is not reachable

#### Scenario: Toggle is per device
- **WHEN** a reader turns the toggle on on their iPhone
- **THEN** their Android phone still opens on Home

### Requirement: Home scrolls, and wide screens show two pages side by side
Home SHALL lay widgets on a grid of square cells, 3 columns wide, and SHALL scroll vertically. Home SHALL be a single scroll when a page would be narrower than the narrowest phone (375 points, 360dp), or when a page would hold fewer than four rows. Otherwise Home SHALL be cut into pages one screen tall, shown two side by side: odd pages leading, even pages trailing, scrolling together. Where a hinge divides the screen, opened flat or partly, each page SHALL keep to the screen on its side. No widget SHALL span the hinge or the gap between the two pages.

#### Scenario: Phone
- **WHEN** Home is shown 402 points wide
- **THEN** it is one 3-column scroll with no page breaks

#### Scenario: Landscape phone
- **WHEN** an iPhone is turned sideways, wide enough for two pages but too short for four rows
- **THEN** Home stays one 3-column scroll

#### Scenario: Opening the phone
- **WHEN** a reader opens an iPhone Duo flat and their layout runs longer than two screens
- **THEN** the leading screen shows page 1 and the trailing screen shows page 2

#### Scenario: Holding the open phone upright
- **WHEN** a reader turns an open iPhone Duo upright, so Home is 669 points wide
- **THEN** Home is one 3-column scroll, since each of two pages would be narrower than a phone

#### Scenario: Scrolling a page down
- **WHEN** the reader then scrolls down one page
- **THEN** both screens move together, and they show pages 3 and 4

#### Scenario: Open Pixel Fold
- **WHEN** Home is shown 851dp wide on one continuous screen
- **THEN** it shows two pages side by side, with the navigation rail at the leading edge

#### Scenario: Closing the phone
- **WHEN** a reader closes the phone
- **THEN** Home is one scroll again, with every widget at the same cells

### Requirement: Home is at most two pages wide, and scrolls freely
Home SHALL never be more than two pages, six cells, wide. On one continuous screen, the cells SHALL grow to fill each page's width. The scroll SHALL run free, without snapping to page breaks.

#### Scenario: Tablet
- **WHEN** Home is shown on a tablet 1024 points wide
- **THEN** it shows two pages of 3 columns, the cells grown to fill each page

#### Scenario: Free scroll
- **WHEN** a reader scrolls part of the way down a page and lets go
- **THEN** Home stops where they let go, not at a page break

### Requirement: Pages break between rows, and the last page is shared out
When Home shows pages, it SHALL cut the layout's rows into pages in order, giving each page its next row, and every row SHALL count toward its page, empty or not. A row where a two-row widget starts SHALL start the next page when it would otherwise take the last row of the page it is on, so no widget is cut. The closed page SHALL then hold one row fewer, and the room left at its foot SHALL stay empty and is not a cell. When the last page would sit alone on the leading side, its rows SHALL be split between the two sides at the row boundary nearest its middle that no widget crosses, with the extra row going to the leading side, so the trailing screen isn't left blank. A last page of a single row SHALL stay whole on the leading side.

#### Scenario: A short Home
- **WHEN** the Starting Set (five rows) is shown on an open iPhone Duo
- **THEN** Current Read, Clubs and Requests sit on the leading screen, and Wishlist, Stats and Shelves on the trailing screen

#### Scenario: A widget can't be cut
- **WHEN** the last page holds Series at 3×2, then Scanner at 1×1
- **THEN** Series takes the leading page and Scanner the trailing page

#### Scenario: Pushed past a page break
- **WHEN** a 3×2 widget starts on the last row of a page, and a 1×1 sits under it
- **THEN** the 3×2 starts the next page with its row, the row it leaves stays empty, and the 1×1 stays under it

#### Scenario: An empty row counts toward its page
- **WHEN** a row of the layout has no widget in it
- **THEN** it takes a row of its page like any other, and a 3×2 under it that would take the page's last row starts the next page

### Requirement: Widgets stay where the reader puts them
Home SHALL place each widget at the cell its layout gives it: a column (0 to 2) and a row (0 and down), counted from the top leading cell. A cell no widget covers SHALL stay empty, and no widget SHALL move to fill it. Home SHALL show only the widgets whose feature is available, so a hidden widget's cells are empty on screen. A widget whose saved cells another shown widget covers, or that run past the 3 columns, SHALL be shown at the first cell where it fits, and the widget that holds the cells SHALL not move. The same layout SHALL show every widget at the same cells on every grid width without being edited.

#### Scenario: Blank spaces
- **WHEN** a reader's layout is Shelves 3×1 on the first row, Stats 2×1 on the second with the cell beside it empty, Library 1×1 and Requests 1×1 on the third with the cell between them empty, a whole empty row, then Current Read 3×2, and the reader quits and reopens the app
- **THEN** Home shows exactly that, with the same cells empty, before and after

#### Scenario: A gap stays empty
- **WHEN** a 3-column layout has Clubs 2×1 on the first row and Wishlist 1×1 on the second
- **THEN** the cell beside Clubs is empty, and Wishlist stays on the second row

#### Scenario: Same layout, wider screen
- **WHEN** a layout made on a closed phone is shown with the phone open
- **THEN** the widgets keep their cells and sizes, cut into pages

#### Scenario: A widget comes back to a filled cell
- **WHEN** a hidden widget's feature comes back and another widget now covers the cells it was saved at
- **THEN** it is shown at the first cell where it fits, and the widget that covers its old cells stays put

### Requirement: The top of Home takes the leading book's tone
When the first widget on Home, in reading order (row first, then column), is about one book, the top of the page SHALL take that book's CoverIdentity tone, at the lightness the theme uses for tone washes on dark or light grounds. Current Read leads with its current book, and Clubs with the club's current book. When no single book leads, there SHALL be no wash.

#### Scenario: Hero first
- **WHEN** Current Read is first and showing The Way of Kings
- **THEN** the top of Home is washed in The Way of Kings' tone

#### Scenario: Light theme
- **WHEN** the same Home is shown in the Light or Sepia theme
- **THEN** the wash uses the light-ground lightness, the same rule the Continue Hero card follows

#### Scenario: No book leads
- **WHEN** Requests is the first widget
- **THEN** the top of Home has no wash

### Requirement: Tapping a widget opens what it shows
Tapping a widget's header SHALL open that area's screen. Tapping one item inside a widget (a book, club, shelf or series) SHALL open that item. Search SHALL open the Search tab with the field focused, and Scanner SHALL open the scanner. Library SHALL open with the widget's sort applied, and the Library screen itself is otherwise unchanged.

#### Scenario: Header
- **WHEN** a reader taps the Clubs widget's header
- **THEN** their clubs list opens

#### Scenario: Item
- **WHEN** a reader taps a shelf in the Shelves widget
- **THEN** that shelf opens

### Requirement: Each widget loads, fails and empties on its own
Each widget SHALL load its own data. While a widget loads it SHALL show a skeleton of its own size. If loading fails, it SHALL show its last cached data, or "Couldn't load" with a Retry action inside the widget when it has none. With nothing to show, it SHALL show a one-line nudge that opens the matching screen. One widget's state SHALL never block another.

#### Scenario: One widget fails
- **WHEN** the stats request fails and the other widgets load
- **THEN** Stats shows its cached figures or "Couldn't load" with a Retry action, and the rest of Home is unaffected

#### Scenario: Empty widget
- **WHEN** a reader belongs to no club
- **THEN** the Clubs widget shows a nudge to join or start a club, and tapping it opens clubs

### Requirement: Stats stays reachable from You
On iOS and Android, You SHALL have a Stats row that opens Stats, since Stats leaves the tab bar. Everything else on You, its settings included, SHALL stay as it was before this change, apart from the Start on Library toggle.

#### Scenario: Stats widget removed
- **WHEN** a reader removes the Stats widget from Home
- **THEN** they can still open You and tap Stats

#### Scenario: Library removed from Home
- **WHEN** a reader removes the Library widget from Home
- **THEN** Library is still reachable from its tab

#### Scenario: Requests off
- **WHEN** the server has book requests off
- **THEN** You has no Requests row, as before
