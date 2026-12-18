# Spec Delta

## Purpose

How a reader changes their Home in the iOS and Android apps, and how the layout is kept on the device across launches, app updates and damage to the stored copy.

## ADDED Requirements

### Requirement: The pencil turns on edit mode
Home SHALL have a pencil button that turns on edit mode, which replaces it with + and Done. In edit mode every widget SHALL show a − badge and a white outline. On iOS the widgets SHALL also jiggle, except the one whose size picker is open. Android SHALL not jiggle. With reduced motion on, iOS SHALL not jiggle either.

#### Scenario: Enter edit mode on iOS
- **WHEN** a reader taps the pencil on iOS
- **THEN** every widget shows a − badge and a white outline and jiggles, and the pencil becomes + and Done

#### Scenario: Reduced motion
- **WHEN** the device has reduced motion on
- **THEN** edit mode shows the badges and outlines without the jiggle

### Requirement: Tapping a widget in edit mode opens its size picker
In edit mode, tapping a widget SHALL open its size picker: one choice per size the widget allows, each previewed with what that size adds, the current size marked. A widget with settings SHALL have an Options row under the sizes, showing the current setting and opening a menu of the others. On iOS the picker SHALL be a popover and on Android a bottom sheet. It SHALL NOT offer removal.

#### Scenario: Resize
- **WHEN** a reader picks 3×1 for Clubs
- **THEN** Clubs becomes 3×1 and the grid repacks around it

#### Scenario: Options
- **WHEN** a reader taps "Sort · Newest Added ›" in the Library picker and picks Title
- **THEN** the Library widget shows its covers by Title and reads "Title" at its top right

### Requirement: Removed widgets wait in the tray
Tapping a widget's − badge SHALL remove it from Home into the Not on Home tray. In edit mode the tray SHALL show every available widget that isn't on Home. Dragging a widget from the tray, or picking it from the sheet + opens, SHALL add it at its last size, or its smallest size if it has never been placed. The tray SHALL be hidden when it is empty.

#### Scenario: Remove and restore
- **WHEN** a reader removes Stats at 2×1, then drags it back from the tray
- **THEN** Stats returns at 2×1 where it was dropped

#### Scenario: Add from +
- **WHEN** a reader taps + and picks Series
- **THEN** Series is added at the end of the layout

### Requirement: A long-press drag reorders widgets
In edit mode, a long-press on a widget SHALL pick it up, and dropping it SHALL move it to that place in the layout order. The grid SHALL repack live as it moves.

#### Scenario: Move the hero down
- **WHEN** a reader drags Current Read below Clubs
- **THEN** the layout order becomes Clubs, Current Read, and the page wash follows Clubs' book

#### Scenario: Drag across to the other screen
- **WHEN** Home shows two pages side by side and a reader drags a widget from page 1 onto page 2
- **THEN** the widget moves later in the layout order, and closing the phone shows it at that place in the single scroll

### Requirement: The layout is saved on the device
The layout SHALL be stored on the device only: an ordered list of widgets, each with its size and options, plus the tray's last sizes. It SHALL NOT be sent to the server or synced. Every edit SHALL be saved when Done is tapped, and edit mode SHALL work offline.

#### Scenario: Offline edit
- **WHEN** a reader with no connection rearranges Home and taps Done
- **THEN** the new layout is kept, and it is still there after the app restarts

#### Scenario: Another device
- **WHEN** the same reader opens Home on a second phone
- **THEN** that phone shows its own layout, the Starting Set if it has none

### Requirement: A saved layout survives app updates
The stored layout SHALL carry a schema version. On load, an entry naming an unknown widget, or a size its widget doesn't allow, SHALL be dropped without a message. A widget the app offers that the stored layout has never seen SHALL start in the tray, and the pencil SHALL carry a dot until edit mode is next opened.

#### Scenario: New widget after an update
- **WHEN** an update adds a widget the stored layout has never seen
- **THEN** Home looks unchanged, the new widget waits in the tray, and the pencil shows a dot until the reader opens edit mode

### Requirement: An unreadable layout resets with a toast
If the stored layout can't be read at all, Home SHALL fall back to the Starting Set, save it in place of the damaged copy, and show the toast "Home was reset to its starting layout" once. Nothing SHALL be reported to the server.

#### Scenario: Corrupt layout
- **WHEN** the stored layout can't be decoded
- **THEN** Home shows the Starting Set and the toast "Home was reset to its starting layout", and the next launch shows no toast
