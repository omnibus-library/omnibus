# Proposal

## Why

The chart's label is "Activity" and it sits above the card, as a label of the Stats page. It should read "Reading Activity" and sit inside the card, top left, so the card is self-describing and the page doesn't own a label for one card's content.

## What Changes

- The label is "Reading Activity" (still shown in capitals) and sits in the card's top left corner, above the chart.
- The card's leading edge lines up with the page title, since there is no label above it any more.
- The `stats-page` spec no longer names the label. It only requires the "Stats" title.

## Out of Scope

- The label's font, size and color.
- Any other change to the card, the chart or its legend.
- App code. The code has no card yet.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `reading-activity`: the "Card" and "Fitting the window" requirements.
- `stats-page`: the "Stats page" requirement loses the "Activity" label.

## Impact

- **Specs only:** `openspec/specs/reading-activity/spec.md` and `openspec/specs/stats-page/spec.md`.
- **App code:** none in this change.
