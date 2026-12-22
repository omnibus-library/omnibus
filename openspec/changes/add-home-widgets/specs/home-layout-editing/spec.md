# Spec Delta

## Purpose

How a reader changes their Home in the iOS and Android apps, and how the layout is kept on the device across launches, app updates and damage to the stored copy.

## ADDED Requirements

### Requirement: The pencil turns on edit mode
Home SHALL have a pencil button that turns on edit mode, which replaces it with + and Done. In edit mode every widget SHALL show a − badge on its top left and an outline in the page's ink colour. On iOS the widgets SHALL also jiggle, except the one whose size picker is open. Android SHALL not jiggle. With reduced motion on, iOS SHALL not jiggle either.

#### Scenario: Enter edit mode on iOS
- **WHEN** a reader taps the pencil on iOS
- **THEN** every widget shows a − badge and an outline in the page's ink and jiggles, and the pencil becomes + and Done

#### Scenario: Reduced motion
- **WHEN** the device has reduced motion on
- **THEN** edit mode shows the badges and outlines without the jiggle

### Requirement: Tapping a widget in edit mode opens its size picker
In edit mode, tapping a widget SHALL open its size picker: one choice per size the widget allows, each previewed with what that size adds, the current size marked. A widget with settings SHALL have an Options row under the sizes, showing the current setting and opening a menu of its values, the current one marked. On iOS the picker SHALL be a popover and on Android a bottom sheet. It SHALL NOT offer removal.

#### Scenario: Resize
- **WHEN** a reader picks 3×1 for Clubs
- **THEN** Clubs becomes 3×1 and the grid repacks around it

#### Scenario: Options
- **WHEN** a reader taps "Sort · Newest Added ›" in the Library picker and picks Title
- **THEN** the Library widget shows its covers by Title and reads "TITLE" at its top right

### Requirement: Removed widgets go back to Add a Widget
Tapping a widget's − badge SHALL remove it from Home. Add a Widget SHALL list every available widget that isn't on Home, the removed one included. Edit mode SHALL have no tray of removed widgets.

#### Scenario: Remove and restore
- **WHEN** a reader removes Stats at 2×1, then taps + and picks Stats
- **THEN** the size page starts on 2×1, and adding it puts Stats back at the end of the layout

### Requirement: + adds a widget at the size the reader picks
In edit mode, the + button and an empty outline with a + after the last widget SHALL both open Add a Widget, a sheet of the widgets not on Home. Picking one SHALL open a second page of the sheet to choose its size, starting on its last size, or its smallest if it has never been placed. Adding it SHALL put it at the end of the layout.

#### Scenario: Add from +
- **WHEN** a reader taps +, picks Series, chooses 2×1 and taps Add
- **THEN** Series is added at 2×1 at the end of the layout

### Requirement: A long-press drag reorders widgets
In edit mode, a long-press on a widget SHALL pick it up, and dropping it SHALL move it to that place in the layout order. The grid SHALL repack live as it moves.

#### Scenario: Move the hero down
- **WHEN** a reader drags Current Read below Clubs
- **THEN** the layout order becomes Clubs, Current Read, and the page wash follows Clubs' book

#### Scenario: Drag across to the other screen
- **WHEN** Home shows two pages side by side and a reader drags a widget from page 1 onto page 2
- **THEN** the widget moves later in the layout order, and closing the phone shows it at that place in the single scroll

### Requirement: The layout is saved on the device
The layout SHALL be stored on the device only: an ordered list of widgets, each with its size and options, plus the last size of each removed widget. It SHALL NOT be sent to the server or synced. Every edit SHALL be saved when Done is tapped, and edit mode SHALL work offline.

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

### Requirement: An unreadable layout resets with a toast
If the stored layout can't be read at all, Home SHALL fall back to the Starting Set, save it in place of the damaged copy, and show the toast "Home was reset to its starting layout" once. Nothing SHALL be reported to the server.

#### Scenario: Corrupt layout
- **WHEN** the stored layout can't be decoded
- **THEN** Home shows the Starting Set and the toast "Home was reset to its starting layout", and the next launch shows no toast
