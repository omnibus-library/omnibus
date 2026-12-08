# Proposal

## Why

The `reading-activity` spec doesn't say what the chart sits in. The chart is to be shown in a card, as the web client's activity chart is, so the card has to be specified before it is built.

## What Changes

- The chart, its month labels and its legend are shown together in a card below the "Activity" label.
- The legend is inside the card, and the card is what is aligned with the section label on a wide window.
- Only the squares and month labels scroll sideways, inside the card. The card stays still.
- The web client's card also holds a title, a subtitle and three summary figures (days read, share of the year, best run). None of that is added here.

## Out of Scope

- The card's colors, corner radius, padding and elevation. They follow the app's theme, and this change doesn't set values.
- Summary figures, a card title or a subtitle.
- App code. The code has no card yet, so it disagrees with the spec until the change that builds it.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `reading-activity`: a new "Card" requirement, and the "Legend" and "Fitting the window" requirements reworded to place the legend and sideways scroll inside the card.

## Impact

- **Specs only:** `openspec/specs/reading-activity/spec.md`.
- **App code:** none in this change. The stats chart in `feature/stats/` will need to be wrapped in a card to meet the spec.
