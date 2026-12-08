# Proposal

## Why

The card requirement in `reading-activity` doesn't say how wide the card is. On a wide window the card should wrap its content, and the legend should end where the chart ends. As written, a card could stretch across the page and leave the legend far from the last column.

## What Changes

- The card is only as wide as the chart and legend inside it, and no wider than the page.
- The card lines up with the leading edge of the "Activity" label.
- The legend's trailing edge lines up with the trailing edge of the chart, so the word "More" ends under the last column.

## Out of Scope

- The card's colors, corner radius and padding.
- Any change to the chart, the shading or the months.
- App code. The code has no card yet.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `reading-activity`: the "Card", "Legend" and "Fitting the window" requirements.

## Impact

- **Specs only:** `openspec/specs/reading-activity/spec.md`.
- **App code:** none in this change.
