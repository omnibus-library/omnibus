# Spec Delta

## Purpose

Home is the screen a signed-in reader lands on in the iOS and Android apps: a grid of widgets for the parts of the library they use, in the order and sizes they chose.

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
- **THEN** Home is one scroll again, with the same widgets in the same order

### Requirement: Home is at most two pages wide, and scrolls freely
Home SHALL never be more than two pages, six cells, wide. On one continuous screen, the cells SHALL grow to fill each page's width. The scroll SHALL run free, without snapping to page breaks.

#### Scenario: Tablet
- **WHEN** Home is shown on a tablet 1024 points wide
- **THEN** it shows two pages of 3 columns, the cells grown to fill each page

#### Scenario: Free scroll
- **WHEN** a reader scrolls part of the way down a page and lets go
- **THEN** Home stops where they let go, not at a page break

### Requirement: Pages break between rows, and the last page is shared out
When Home shows pages, a widget that doesn't fit in the rows left on a page SHALL start the next page, and a later, smaller widget SHALL still fill the gap it left. When the last page would sit alone on the leading side, its rows SHALL be split between the two sides at the row boundary nearest its middle that no widget crosses, with the extra row going to the leading side, so the trailing screen isn't left blank. A last page of a single row SHALL stay whole on the leading side.

#### Scenario: A short Home
- **WHEN** the Starting Set (five rows) is shown on an open iPhone Duo
- **THEN** Current Read, Clubs and Requests sit on the leading screen, and Wishlist, Stats and Shelves on the trailing screen

#### Scenario: A widget can't be cut
- **WHEN** the last page holds Series at 3×2, then Scanner at 1×1
- **THEN** Series takes the leading page and Scanner the trailing page

#### Scenario: Pushed past a page break
- **WHEN** a 3×2 widget comes next and one row is left on the page
- **THEN** it starts the next page, and a later 1×1 may fill the row it left

### Requirement: Widgets pack densely in layout order
Home SHALL place widgets in the order of the reader's layout, each at the first free position that fits it, scanning rows top to bottom and columns from the leading edge. A later, smaller widget SHALL fill a gap an earlier, wider widget left. The same layout SHALL reflow to every grid width without being edited.

#### Scenario: A gap is backfilled
- **WHEN** a 3-column layout is Clubs 2×1, Shelves 3×1, Wishlist 1×1
- **THEN** Wishlist sits beside Clubs on the first row and Shelves takes the second row

#### Scenario: Same layout, wider screen
- **WHEN** a layout made on a closed phone is shown with the phone open
- **THEN** the widgets keep their order and sizes and pack into pages

### Requirement: The top of Home takes the leading book's tone
When the first widget on Home is about one book, the top of the page SHALL take that book's CoverIdentity tone, at the lightness the theme uses for tone washes on dark or light grounds. Current Read leads with its current book, and Clubs with the club's current book. When no single book leads, there SHALL be no wash.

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

### Requirement: You lists every section
On iOS and Android, You SHALL be the way to everything in the app, and SHALL overlap Home on purpose. It SHALL have a "Browse the entire library" list of Library, Shelves, Series, Stats, Clubs, Wishlist and Requests, in that order, each opening its screen. Clubs SHALL be left out when an admin has turned clubs off, and Requests when the server has book requests off. Everything else on You, its settings included, SHALL stay as it was before this change.

#### Scenario: Library removed from Home
- **WHEN** a reader removes the Library widget from Home
- **THEN** Library is still reachable from You, and from its tab

#### Scenario: Requests off
- **WHEN** the server has book requests off
- **THEN** You has no Requests row
