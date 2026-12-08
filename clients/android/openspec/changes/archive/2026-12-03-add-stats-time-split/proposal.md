# Proposal

## Why

The recap says how much the reader read in a range but not what. A breakdown by genre, with how their time split between reading and listening, answers what the range was made of.

## What Changes

- The recap gains a "Where the time went" card: a donut of the range's books by genre (the top four plus Other), a legend with whole-percent shares that add up to 100, and the number of tagged books.
- A note counts the range's books without a genre.
- Below the donut, two bars split the range's time between reading and listening.

## Out of Scope

- Tapping a genre.
- Ranked lists of top authors and tags.

## Capabilities

### New Capabilities

- `stats-time-split`: the "Where the time went" card in the time range recap.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (the card, the donut drawing and pure helpers), `data/stats/` (genre fields from the range summary).
- **Server:** none.
