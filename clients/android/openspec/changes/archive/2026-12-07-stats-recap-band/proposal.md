# Proposal

## Why

The time range recap spans the full window, but it is drawn as a card: its rounded corners and side borders meet the screen edge, so they look cut off. Every other card on the Stats page sits inside the page gutter, so the recap reads as a card that doesn't fit rather than as a deliberate full-width section.

## What Changes

- The recap becomes a full-width band: it spans the window edge to edge, with square corners and no side borders. A hairline runs along its top and bottom.
- Its surface, tabs, range label and cards don't change. Its cards stay on the page gutter, lined up with the page title and the general stats cards.

## Out of Scope

- The general stats cards and the header.
- The recap's tabs, label, cards, loading and error states.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `stats-page`: "Time range recap" replaces "rounded corners" with a full-width band with hairlines at top and bottom, and keeps its contents on the page gutter.

## Impact

- **App code:** `feature/stats/ui/RangeRecap.kt`.
- **Tests:** a new instrumented test for the recap's bounds, and re-recorded screenshot references for the recap and the page.
- **Server:** none.
