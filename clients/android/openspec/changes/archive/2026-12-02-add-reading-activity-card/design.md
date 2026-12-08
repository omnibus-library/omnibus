# Design

## Context

See proposal.md for the motivation. The web client's chart is a card with a header and summary figures. Android's chart covers 26 weeks, not a year, and has no summary figures.

## Goals / Non-Goals

**Goals:**
- State that the chart, month labels and legend live in one card.
- Keep every other chart rule unchanged.

**Non-Goals:**
- Specifying the card's visual style.

## Decisions

- **The "Activity" label stays outside the card.** The label belongs to the page (the `stats-page` spec), and the page will gain more sections. The web client puts its title inside the card, but it has no section label.
- **The card doesn't scroll sideways.** Only its contents do, so the card's edges and the legend stay put, as the legend did before.
- **The legend moves inside the card.** It describes the squares, so it goes with them.

## Risks / Trade-offs

- [The spec requires a card that the code doesn't have yet] → The change that builds the card must land before, or with, the next release that includes this spec. Until then spec and code disagree.
