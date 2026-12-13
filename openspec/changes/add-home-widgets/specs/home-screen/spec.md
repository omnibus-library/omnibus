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
iOS and Android Settings SHALL have a "Start on Library" toggle, stored only on the device and off by default. It SHALL live on the reader Settings screen. While it is on, the tabs SHALL be exactly as they were before this change (Library, Search, Stats, You), and Home SHALL not be shown. This toggle is temporary and is removed by a later change.

#### Scenario: Toggle on
- **WHEN** a reader turns on Start on Library and returns to the tabs
- **THEN** the tabs read Library, Search, Stats, You, and Home is not reachable

#### Scenario: Toggle is per device
- **WHEN** a reader turns the toggle on on their iPhone
- **THEN** their Android phone still opens on Home

### Requirement: The grid has three columns, six on wide screens
Home SHALL lay widgets on a grid of square cells. Below 600 points or dp of width the grid SHALL have 3 columns. At 600 and wider it SHALL have 6 columns at the same cell size. A device that shows two separate screens SHALL get one 3-column grid per screen, and no widget SHALL span the hinge.

#### Scenario: Phone
- **WHEN** Home is shown 402 points wide
- **THEN** the grid has 3 columns

#### Scenario: Open Pixel Fold
- **WHEN** Home is shown 851dp wide on one continuous screen
- **THEN** the grid has 6 columns, with the navigation rail at the leading edge

#### Scenario: Two-screen device open flat
- **WHEN** Home is shown across two screens separated by a hinge
- **THEN** each screen holds its own 3-column grid and the layout continues from the first screen onto the second

### Requirement: Widgets pack densely in layout order
Home SHALL place widgets in the order of the reader's layout, each at the first free position that fits it, scanning rows top to bottom and columns from the leading edge. A later, smaller widget SHALL fill a gap an earlier, wider widget left. The same layout SHALL reflow to every grid width without being edited.

#### Scenario: A gap is backfilled
- **WHEN** a 3-column layout is Clubs 2×1, Shelves 3×1, Wishlist 1×1
- **THEN** Wishlist sits beside Clubs on the first row and Shelves takes the second row

#### Scenario: Same layout, wider grid
- **WHEN** a layout made on a phone is shown on a 6-column grid
- **THEN** the widgets keep their order and sizes and pack into 6 columns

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
Tapping a widget's header SHALL open that area's screen. Tapping one item inside a widget (a book, club, shelf, series or author) SHALL open that item. Search SHALL open the Search tab with the field focused, and Scanner SHALL open the scanner. Library SHALL open with the widget's sort applied, and the Library screen itself is otherwise unchanged.

#### Scenario: Header
- **WHEN** a reader taps the Clubs widget's header
- **THEN** their clubs list opens

#### Scenario: Item
- **WHEN** a reader taps a shelf in the Shelves widget
- **THEN** that shelf opens

### Requirement: Each widget loads, fails and empties on its own
Each widget SHALL load its own data. While a widget loads it SHALL show a skeleton of its own size. If loading fails, it SHALL show its last cached data, or "Couldn't load · Retry" inside the widget when it has none. With nothing to show, it SHALL show a one-line nudge that opens the matching screen. One widget's state SHALL never block another.

#### Scenario: One widget fails
- **WHEN** the stats request fails and the other widgets load
- **THEN** Stats shows its cached figures or "Couldn't load · Retry", and the rest of Home is unaffected

#### Scenario: Empty widget
- **WHEN** a reader belongs to no club
- **THEN** the Clubs widget shows a nudge to join or start a club, and tapping it opens clubs

### Requirement: You lists every section
On iOS and Android, You SHALL be the way to everything in the app, and SHALL overlap Home on purpose. It SHALL show the reader's identity card, which opens their profile, then a "Browse the entire library" list of Library, Shelves, Series, Authors, Stats, Clubs, Wishlist and Requests, in that order, each opening its screen, then a Settings row. Clubs SHALL be left out when an admin has turned clubs off, and Requests when the server has book requests off.

#### Scenario: Library removed from Home
- **WHEN** a reader removes the Library widget from Home
- **THEN** Library is still reachable from You, and from its tab

#### Scenario: Requests off
- **WHEN** the server has book requests off
- **THEN** You has no Requests row

### Requirement: Reader settings sit behind You's Settings row
Every setting You showed before this change (appearance, reading, offline and downloads, Send to Kindle, hidden formats, sign out and delete account) SHALL move, unchanged, to a Settings screen opened from You's Settings row. An admin's server settings SHALL stay where they are. The Settings screen's own redesign is a later change.

#### Scenario: Changing the theme
- **WHEN** a reader wants to change their theme on iOS
- **THEN** they open You, then Settings, and find Appearance there
