# Design

## Context

See proposal.md. The "Card" requirement was added in `add-reading-activity-card`, in the same PR as this change. It left the card's width and the legend's alignment open.

## Goals / Non-Goals

**Goals:**
- A card that hugs its content on wide windows and fills the width on narrow ones.
- A legend whose end lines up with the chart's end in both cases.

**Non-Goals:**
- Specifying the card's visual style.

## Decisions

- **The legend aligns to the chart's trailing edge, not the card's.** On a wide window the card has padding, so the two differ. The chart's edge is what the reader's eye follows. On a narrow phone, the chart's visible trailing edge is the card's inner edge, so the rule gives the same result as before.
- **The card is as wide as its content, capped at the page width.** This makes the narrow case follow from the same rule: the content is wider than the page, so the card fills it.

## Risks / Trade-offs

- [The empty-activity text could be wider than the chart on a very narrow chart] → Not possible with 26 columns, since the chart is wider than the text.
