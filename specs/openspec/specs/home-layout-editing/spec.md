# home-layout-editing Specification

## Purpose

How a reader changes their Home in the iOS and Android apps, and how the layout is kept on the device across launches, app updates and damage to the stored copy.

## Requirements

### Requirement: The pencil turns on edit mode
Home SHALL have a pencil button that turns on edit mode, which replaces it with + and Done. In edit mode every widget SHALL show a − badge on its top left and an outline in the page's ink colour. On iOS the widgets SHALL also jiggle, except the one whose size picker is open. Android SHALL not jiggle. With reduced motion on, iOS SHALL not jiggle either.

#### Scenario: Enter edit mode on iOS
- **WHEN** a reader taps the pencil on iOS
- **THEN** every widget shows a − badge and an outline in the page's ink and jiggles, and the pencil becomes + and Done

#### Scenario: Reduced motion
- **WHEN** the device has reduced motion on
- **THEN** edit mode shows the badges and outlines without the jiggle

### Requirement: Tapping a widget in edit mode opens its size picker
In edit mode, tapping a widget SHALL open its size picker: one choice per size the widget allows, each previewed with what that size adds, the current size marked. A widget with settings SHALL have an Options row under the sizes, showing the current setting and opening a menu of its values, the current one marked. On iOS the picker SHALL be a popover and on Android a bottom sheet. It SHALL NOT offer removal. A size SHALL apply where the widget sits, only when every cell it would cover is on the 3 columns and is empty or the widget's own. Otherwise the widget SHALL keep its size and nothing else SHALL change.

#### Scenario: Resize
- **WHEN** a reader picks 3×2 for Shelves and the row under it is empty
- **THEN** Shelves becomes 3×2 where it sits, the row under it is covered, and nothing else moves

#### Scenario: A size that doesn't fit
- **WHEN** Clubs 2×1 has Requests 1×1 beside it and a reader picks 3×1 for Clubs
- **THEN** Clubs stays 2×1 and nothing changes

#### Scenario: Options
- **WHEN** a reader taps "Sort · Newest Added ›" in the Library picker and picks Title
- **THEN** the Library widget shows its covers by Title and reads "TITLE" at its top right

### Requirement: Removed widgets go back to Add a Widget
Tapping a widget's − badge SHALL remove it from Home and leave its cells empty, and no other widget SHALL move. Add a Widget SHALL list every available widget that isn't on Home, the removed one included. Edit mode SHALL have no tray of removed widgets.

#### Scenario: Remove and restore
- **WHEN** a reader removes Stats at 2×1, then taps + and picks Stats
- **THEN** the size page starts on 2×1, and adding it puts Stats in the first gap it fits, which is its old cells while nothing else covers them

#### Scenario: Removing leaves a gap
- **WHEN** a reader removes Stats from between two widgets
- **THEN** its cells are empty and no other widget moves

### Requirement: + adds a widget at the size the reader picks
In edit mode, the + button and an empty outline with a + after the last widget SHALL both open Add a Widget, a sheet of the widgets not on Home. Picking one SHALL open a second page of the sheet to choose its size, starting on its last size, or its smallest if it has never been placed. Adding it SHALL put it at the first gap it fits, scanning rows from the top and columns from the leading edge, and below the last row when no gap fits. The size page SHALL show the widget as Home draws it, with the reader's own data, at the size picked: its skeleton while that data loads, and its empty or error state as Home shows them.

#### Scenario: Add from +
- **WHEN** a reader taps +, picks Series, chooses 2×1 and taps Add
- **THEN** Series is added at 2×1 in the first gap it fits, or below the last widget when none does

#### Scenario: Preview on the size page
- **WHEN** a reader picks Series in Add a Widget and taps 2×1 on its size page
- **THEN** the page shows the Series widget at 2×1 with the reader's own series, and its skeleton until they have loaded

### Requirement: A long-press drag moves a widget onto empty cells
In edit mode, a long-press on a widget SHALL pick it up, and nothing else SHALL move while it is held. Its target SHALL be the cell whose top leading corner is nearest the held widget's top leading corner, among the cells where the widget's width fits the 3 columns. Dropping the widget SHALL move it, and no other widget, to the target when every cell it would cover is on the target's page and is empty or the widget's own, and the cells it left SHALL stay empty. The cell under the + outline counts as empty. Otherwise there SHALL be no target: no slot is shown, and letting go SHALL put the widget back where it was.

#### Scenario: Move into a gap
- **WHEN** a reader drags Requests onto empty cells
- **THEN** Requests takes those cells, the cells it left stay empty, and no other widget moves

#### Scenario: A drop over another widget
- **WHEN** a reader lets go of a widget where it would cover another widget
- **THEN** no slot is shown, the drop is refused, and the widget returns to where it was

#### Scenario: A drop across a page cut
- **WHEN** Home shows two pages side by side and a reader lets go of a 2×2 where it would cross from one page to the next
- **THEN** the drop is refused, and the widget returns to where it was

#### Scenario: Move the hero down
- **WHEN** a reader drags Current Read into the empty rows below the last widget
- **THEN** Current Read takes those cells, the rows it left stay empty, and the page wash follows the widget that is now first

#### Scenario: Drag across to the other screen
- **WHEN** Home shows two pages side by side and a reader drags a widget from page 1 onto empty cells of page 2
- **THEN** the widget takes the cells it was dropped on, and closing the phone shows it at those cells in the single scroll

### Requirement: A widget can be moved without dragging
For a reader who can't drag, each widget in edit mode SHALL offer Move earlier and Move later. Each SHALL move the widget to the nearest cell before or after its own, in reading order, where it fits, its own cells counting as empty, and each SHALL be offered only when there is such a cell.

#### Scenario: Move without dragging
- **WHEN** a screen reader user chooses Move later on Clubs, which has an empty cell after its own where it fits
- **THEN** Clubs moves to the nearest such cell, and Move earlier is offered only where a cell before Clubs fits it

### Requirement: Edit mode shows empty cells
In edit mode, each run of empty cells within one row SHALL be drawn as one dashed slot, in the look of the drop slot, behind the widgets. A cell is empty when no widget, no + outline and no drop target covers it, and the cells of the widget being held count as empty. Edit mode SHALL also show two empty rows under the last widget, so any widget can be dropped below everything, and the + outline SHALL sit in the first empty cell after the last cell any widget covers. Outside edit mode, a gap SHALL be plain background. The slots SHALL be decoration: hidden from screen readers and never taking a touch.

#### Scenario: Gaps in edit mode
- **WHEN** a reader turns on edit mode on a layout with empty cells
- **THEN** each run of empty cells within a row is drawn as one dashed slot

#### Scenario: Gaps outside edit mode
- **WHEN** edit mode is off
- **THEN** the same cells are plain background

#### Scenario: Room below the last widget
- **WHEN** a reader turns on edit mode
- **THEN** two empty rows of dashed slots sit under the last widget, with the + outline in the first empty cell after it

### Requirement: The layout is saved on the device
The layout SHALL be stored on the device only: a list of widgets, each with its size, options and cell (column and row), plus the last size of each removed widget. It SHALL NOT be sent to the server or synced. Every edit SHALL be saved when Done is tapped, and edit mode SHALL work offline.

#### Scenario: Offline edit
- **WHEN** a reader with no connection rearranges Home and taps Done
- **THEN** the new layout is kept, and it is still there after the app restarts

#### Scenario: Another device
- **WHEN** the same reader opens Home on a second phone
- **THEN** that phone shows its own layout, the Starting Set if it has none

### Requirement: A saved layout survives app updates
The stored layout SHALL carry a schema version. On load, an entry naming an unknown widget, or a size its widget doesn't allow, SHALL be dropped without a message. A widget the app offers that the stored layout has never seen SHALL start in Add a Widget, and the pencil SHALL carry a dot until edit mode is next opened.

#### Scenario: New widget after an update
- **WHEN** an update adds a widget the stored layout has never seen
- **THEN** Home looks unchanged, the new widget waits in Add a Widget, and the pencil shows a dot until the reader opens edit mode

### Requirement: A saved layout holds each widget's cell
On load, an entry whose column isn't a whole number from 0 to 2, or whose row isn't a whole number from 0 to 1000, SHALL be dropped without a message. A whole number written with a fraction, such as 1.0, counts as that number, and a string or a true or false does not. An entry whose cells overlap another's, or run past the 3 columns, SHALL be kept, and Home SHALL show it at the first cell where it fits. A layout saved before cells were stored (an ordered list) SHALL be placed once, each widget at the first cell where it fits in its order, and saved back with its cells, so Home shows it as it did in one scroll. A widget hidden at the upgrade SHALL keep its cells and come back to them.

#### Scenario: An ordered layout from before
- **WHEN** a reader opens Home with a layout saved as an ordered list: Clubs 2×1, Shelves 3×1, Wishlist 1×1
- **THEN** Home shows Clubs at the first cell, Wishlist beside it and Shelves under them, as before, and the layout is saved back with those cells

#### Scenario: An entry in a taken cell
- **WHEN** a stored entry's cells overlap another entry's
- **THEN** both load, the one listed first keeps its cells, and the other is shown at the first cell where it fits

### Requirement: An unreadable layout resets with a toast
If the stored layout can't be read at all, Home SHALL fall back to the Starting Set, save it in place of the damaged copy, and show the toast "Home was reset to its starting layout" once. Nothing SHALL be reported to the server.

#### Scenario: Corrupt layout
- **WHEN** the stored layout can't be decoded
- **THEN** Home shows the Starting Set and the toast "Home was reset to its starting layout", and the next launch shows no toast
