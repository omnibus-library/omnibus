# Spec Delta

## MODIFIED Requirements

### Requirement: Time range recap
The time range recap MUST be one full-width band with its own surface, set apart from the page background. Along its top it MUST show four tabs, "Week", "Month", "Year" and "Lifetime" (shown in capitals), with the chosen tab marked. Below the tabs it MUST show the range label, and below that the cards for the chosen range, on a surface raised from the band's. The range MUST change only when the reader taps a tab. Swiping the band MUST NOT change it.

#### Scenario: Picking a range
- **WHEN** the reader taps "YEAR"
- **THEN** the "YEAR" tab is marked and the recap's cards show the year so far

#### Scenario: Swiping the recap
- **WHEN** the reader swipes sideways across the recap
- **THEN** the chosen range does not change

## ADDED Requirements

### Requirement: Recap band edges
The recap band MUST reach both sides of the window, with square corners and no border at its sides. A hairline MUST run along its top and its bottom. Its contents MUST sit within the page gutter, so its cards line up with the general stats cards.
The reason is that a card's rounded corners and side borders look cut off where they meet the screen edge.

#### Scenario: Phone
- **WHEN** the recap is on screen on a phone
- **THEN** its surface reaches both sides of the window, and its cards start and end at the page gutter

#### Scenario: Unfolded foldable
- **WHEN** the recap is on screen in a window with room for two cards
- **THEN** its surface still reaches both sides of the window, and its cards start and end in line with the general stats cards
