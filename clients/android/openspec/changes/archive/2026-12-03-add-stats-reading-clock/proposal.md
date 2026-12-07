# Proposal

## Why

The recap's totals say how much the reader read in a range, but not when. A reading clock shows the hours and weekdays they read, which readers recognise and which explains their habits.

## What Changes

- The recap gains a "Your reading clock" card: a 24-hour dial with the peak hour, a sentence such as "You read early — 48% of your recorded time lands before noon.", and bars for each weekday.
- Hours are local to where each session was recorded.
- Time recorded without a time zone is left off, with a note when there is at least a minute of it.

## Out of Scope

- Tapping the dial or a weekday.

## Capabilities

### New Capabilities

- `stats-reading-clock`: the reading clock card in the time range recap.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (the card, its dial drawing and pure helpers), `data/stats/` (hour, weekday and unzoned fields from the range summary).
- **Server:** none.
