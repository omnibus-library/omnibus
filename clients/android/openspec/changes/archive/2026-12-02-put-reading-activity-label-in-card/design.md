# Design

## Context

See proposal.md. An earlier change in this PR put the chart in a card and kept the label outside it, on the page.

## Goals / Non-Goals

**Goals:**
- Each card carries its own label, so the page spec doesn't need to change when a card is added.

**Non-Goals:**
- Specifying how other cards on the page are labelled.

## Decisions

- **The label stays in capitals.** The request changed its words and place, not its style, so the existing "shown in capitals" treatment carries over.
- **The label doesn't scroll.** It is in the card's top left, outside the part of the card that scrolls sideways, as the legend is.
- **The card lines up with the page title.** With no label above the card, the title is the nearest leading edge.

## Risks / Trade-offs

- [The label makes the card taller than the chart alone] → Intended. The card wraps its content.
