# Android Auto Playback

## Purpose

Let a listener resume the audiobooks shown on Home and control the shared audiobook session from Android Auto.

## ADDED Requirements

### Requirement: Android Auto media app discovery

Omnibus MUST be available as a media app on a projected Android Auto head unit when the phone's installed build is eligible for discovery. Opening or closing the Android Auto media connection MUST NOT by itself start or stop audiobook playback. The car MUST offer Continue Listening and control the same playback session as the phone.

#### Scenario: Find the sideloaded build

- **WHEN** the listener connects the phone with the sideloaded Omnibus build and Android Auto is configured to allow the build
- **THEN** Omnibus is available as an Android Auto media app

#### Scenario: Connect or disconnect without a playback request

- **WHEN** Android Auto connects or disconnects without issuing a playback request
- **THEN** Omnibus issues no play or pause action in response to the connection change

### Requirement: Continue Listening in the car

Continue Listening MUST take the cards presented as audiobooks from Home's current Continue list, preserving order, cover, and saved progress. A request MUST be scoped to the active library and account. Omnibus MUST distinguish an empty list from a failed read and MUST keep the existing playback session available when a list read fails.

#### Scenario: Show the same audiobook cards as Home

- **WHEN** Home's Continue list contains both reading and listening cards
- **THEN** the car shows the listening cards in the same order, with their book details and progress

#### Scenario: Open Omnibus with no recent audiobooks

- **WHEN** the Continue list is empty or contains only reading cards and no audiobook is loaded
- **THEN** the car offers no playable title and no audiobook starts

#### Scenario: Continue Listening is unavailable

- **WHEN** recent progress cannot be read
- **THEN** the car indicates the list is unavailable and any loaded audiobook remains available through the existing playback session

#### Scenario: Refresh after an account or library change

- **WHEN** the account or active library changes while the car is connected
- **THEN** the old cards are removed and only cards from the active account and library are available

### Requirement: Select a Continue Listening card

Selecting a card MUST open Now Playing and resume that audiobook using the phone's normal saved-position and file selection. If that book is already loaded, the session MUST continue it at its current position. The car MUST reject a selection from an expired list or a different account or library. Opening the list alone MUST leave playback as it was.

#### Scenario: Resume an audiobook with the phone app closed

- **WHEN** the listener selects a Continue Listening card without a book loaded on the phone
- **THEN** the shared player loads that audiobook at its saved position and Android Auto opens Now Playing

#### Scenario: Select the audiobook already playing

- **WHEN** the listener selects a Continue Listening card for the audiobook already loaded on the phone
- **THEN** Android Auto opens Now Playing at the current position without reloading the book

#### Scenario: Reject a stale entry

- **WHEN** a controller selects a card outside the current Continue Listening list
- **THEN** the player's book and position do not change

### Requirement: Now Playing cover and chapter timeline

For the loaded audiobook, Omnibus MUST supply the book title, author when known, cover thumbnail, and current chapter title when available to Android Auto. Omnibus MUST supply the current chapter's elapsed position and total runtime to the host for its scrubber and MUST map a scrubber seek to the corresponding position in that chapter. For an audiobook without chapter markers, the scrubber MUST represent the whole audiobook. Progress and metadata MUST update when the chapter or book changes.

#### Scenario: Show the loaded audiobook and chapter

- **WHEN** the loaded book is at 9:14 in a chapter of 24:16
- **THEN** Now Playing shows the book's cover and identifies the book and chapter, with the scrubber at 9:14 of 24:16

#### Scenario: Show the book without a cover

- **WHEN** the loaded book has no cover
- **THEN** Now Playing uses the phone player's generated artwork for the book

#### Scenario: Scrub within the current chapter

- **WHEN** the listener moves the car's scrubber to 0:25 in a chapter that starts at 1:00 in the book
- **THEN** both the phone and car report the same playback at 1:25 in the book, which is 0:25 into that chapter

#### Scenario: Open a book without chapter markers

- **WHEN** the loaded audiobook has no chapter markers
- **THEN** Now Playing shows the audiobook's elapsed position and total runtime and offers no chapter controls

#### Scenario: Change the current chapter or book on the phone

- **WHEN** the listener changes the chapter or opens another audiobook on the phone
- **THEN** the car updates the metadata, timeline, and chapter-control availability to match the phone

### Requirement: Shared playback controls

Omnibus MUST offer Play, Pause, Back 15 seconds, Forward 30 seconds, Previous chapter, and Next chapter for the loaded audiobook when applicable. All actions MUST operate on the same playback session as the phone.

#### Scenario: Pause and resume from the car

- **WHEN** the listener pauses a playing audiobook from the car and then presses Play
- **THEN** the car and phone show it pause and resume at the same position

#### Scenario: Skip by time across a chapter boundary

- **WHEN** the listener presses Back 15 seconds or Forward 30 seconds near a chapter boundary
- **THEN** playback moves by 15 seconds back or 30 seconds forward in book time, clamped to the book bounds, and Now Playing reflects the resulting chapter and position

#### Scenario: Navigate by chapter

- **WHEN** the listener presses Next chapter or Previous chapter
- **THEN** Next chapter moves to the next chapter's start when there is one, and Previous chapter moves to the current chapter's start if more than three seconds in or already in the first chapter, otherwise to the previous chapter's start

#### Scenario: Reach the last chapter

- **WHEN** the loaded audiobook reaches its last chapter
- **THEN** Next chapter is unavailable and cannot move playback

#### Scenario: Skip using the car's hardware controls

- **WHEN** the car sends an existing previous-track or next-track hardware action
- **THEN** it applies the existing Back 15 seconds or Forward 30 seconds behavior respectively

### Requirement: Transport control presentation

Omnibus MUST request the phone player's control order below the scrubber, with the host's Play/Pause toggle in the center. App-provided controls MUST use the phone player's iconography and accessible action labels. Android Auto MAY move chapter actions into overflow.

#### Scenario: Show the transport row

- **WHEN** both chapter actions are available and the host can display the full row
- **THEN** the requested order below the scrubber is Previous chapter, Back 15 seconds, Play or Pause, Forward 30 seconds, and Next chapter

#### Scenario: Invoke chapter actions from overflow

- **WHEN** the head unit places either chapter action in overflow
- **THEN** the overflow action behaves the same as its transport-row counterpart
