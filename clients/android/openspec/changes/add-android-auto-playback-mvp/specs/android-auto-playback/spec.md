# Android Auto Playback

## Purpose

Let a listener control the audiobook loaded on their phone from Android Auto's Now Playing screen.

## ADDED Requirements

### Requirement: Android Auto media app discovery

Omnibus MUST be available as a media app on a projected Android Auto head unit when the phone's installed build is eligible for discovery. Opening or closing the Android Auto media connection MUST NOT by itself start or stop audiobook playback. The car MUST control the audiobook the listener opened on the phone. Without a loaded book, the car MUST NOT start a book or present a browsable audiobook catalog.

#### Scenario: Find the sideloaded build

- **WHEN** the listener connects the phone with the sideloaded Omnibus build and Android Auto is configured to allow the build
- **THEN** Omnibus is available as an Android Auto media app

#### Scenario: Connect or disconnect without a playback request

- **WHEN** Android Auto connects or disconnects without issuing a playback request
- **THEN** Omnibus issues no play or pause action in response to the connection change

#### Scenario: Open Omnibus with no book loaded

- **WHEN** the listener opens Omnibus in Android Auto or requests Play with no audiobook loaded on the phone
- **THEN** no audiobook starts, and the car offers no catalog or playable book selection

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
