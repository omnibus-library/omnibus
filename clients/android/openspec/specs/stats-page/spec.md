# stats-page Specification

## Purpose

Defines the Stats tab as a page: its title, the sections it is made of, and how it scrolls. What each section shows is defined by that section's own spec.

## Requirements

### Requirement: Stats page
The Stats tab MUST show a page titled "Stats" with a section labelled "Activity" (shown in capitals). The title MUST stay on screen in every state of the page. The page MUST scroll vertically when it is taller than the window.

#### Scenario: Opening the tab
- **WHEN** the reader selects the Stats tab
- **THEN** the page shows the title "Stats" and the label "ACTIVITY"
- **AND** no "UNDER CONSTRUCTION" text or illustration is shown

#### Scenario: Short window
- **WHEN** the page is shown on a phone held sideways
- **THEN** the reader can scroll to reach all of the page's content
