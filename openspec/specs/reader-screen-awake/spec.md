# reader-screen-awake Specification

## Purpose

How long the iPhone's screen stays on while a book is open in the reader, on [iOS], so a reader taking in a page isn't interrupted by the screen locking.

## Requirements

### Requirement: [iOS] The screen stays on for 4 minutes after the last touch with a book open
While a book is open in the reader, whether an EPUB, a PDF or a comic, the screen SHALL stay on until 4 minutes have passed since the reader last touched it, even if the iPhone's Auto-Lock is set shorter.

#### Scenario: Reading an EPUB without touching the screen
- **GIVEN** Auto-Lock is set to 30 seconds
- **WHEN** a reader opens an EPUB and leaves the screen untouched for 3 minutes
- **THEN** the screen is still on

#### Scenario: Reading a PDF or a comic
- **WHEN** a reader opens a PDF or a comic and leaves the screen untouched for 3 minutes
- **THEN** the screen is still on

### Requirement: [iOS] A touch starts the 4 minutes again
Every touch on the screen while a book is open SHALL start the 4 minutes again from that touch, whether it lands on the page, on the reader's controls or on a sheet over the reader.

#### Scenario: Turning a page
- **GIVEN** a book has been open for 3 minutes without a touch
- **WHEN** the reader taps to turn the page
- **THEN** the screen stays on for 4 more minutes from that tap

#### Scenario: Using a sheet over the reader
- **WHEN** the reader opens the contents or the settings over the book and touches them
- **THEN** each touch starts the 4 minutes again

### Requirement: [iOS] Coming back to the app starts the 4 minutes again
When the app becomes active again with a book open, as when the reader unlocks the iPhone onto it, the 4 minutes SHALL start again from that moment.

#### Scenario: Unlocking onto an open book
- **GIVEN** a book is open and the iPhone has locked
- **WHEN** the reader unlocks the iPhone and returns to the app
- **THEN** the screen stays on for 4 minutes from then, without a touch being needed

### Requirement: [iOS] Auto-Lock applies once the 4 minutes are up
When 4 minutes pass with no touch, the app SHALL stop holding the screen on, and the iPhone's Auto-Lock setting SHALL apply as the reader set it. The app SHALL NOT change that setting.

#### Scenario: Leaving a book open and walking away
- **GIVEN** Auto-Lock is set to 1 minute
- **WHEN** a reader leaves a book open for 4 minutes with no touch
- **THEN** the screen locks after a further minute, as it would anywhere else on the iPhone

### Requirement: [iOS] Closing the book hands the screen back at once
When the reader closes the book, the app SHALL stop holding the screen on straight away, however much of the 4 minutes was left.

#### Scenario: Closing a book a minute after a touch
- **WHEN** a reader touches the screen, then closes the book a minute later
- **THEN** the iPhone's Auto-Lock setting applies from that moment

### Requirement: [iOS] Car Mode keeps its own hold on the screen
Car Mode SHALL keep the screen on for as long as it is open, however long it has been since a touch. A book's 4 minutes running out or its closing SHALL NOT turn that off, and leaving Car Mode SHALL NOT turn off a hold an open book still has.

#### Scenario: Car Mode left open
- **WHEN** Car Mode is open and the reader doesn't touch the screen for 10 minutes
- **THEN** the screen is still on

#### Scenario: A book's 4 minutes run out under Car Mode
- **GIVEN** a book is open and Car Mode is open
- **WHEN** 4 minutes pass since the last touch on the book
- **THEN** the screen is still on, held by Car Mode

#### Scenario: Leaving Car Mode over a book that was just touched
- **GIVEN** a book was touched a minute ago and Car Mode is open
- **WHEN** the reader leaves Car Mode
- **THEN** the screen stays on for the 3 minutes left of the book's 4
