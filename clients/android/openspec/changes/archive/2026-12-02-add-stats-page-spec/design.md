# Design

## Context

`openspec/specs/` is flat, and `reading-activity` is the only spec. OpenSpec has no parent and child specs, so the page and the chart are two sibling capabilities. See proposal.md for why.

## Goals / Non-Goals

**Goals:**
- Each rule has one owning spec.
- No behavior changes: every rule in the removed requirement appears in `stats-page`.

**Non-Goals:**
- Adding `docs/features/` specs. The `docs/features/` specs follow `docs/conventions/specs.md`, which this change doesn't touch.

## Decisions

- **Page spec names no chart.** The old "Opening the tab" scenario said the page shows the chart. In `stats-page` it says the page shows the "Activity" section, and `reading-activity` says what is in it. Reason: the page spec then doesn't change each time a section is added.
- **Only the "Stats page" requirement moves.** Loading, errors and reloading are worded around the chart, and it isn't yet clear whether they will be per section or per page. Moving them now would be a guess.

## Risks / Trade-offs

- [The two specs can drift, since nothing links them] → Each says what it owns, and `reading-activity`'s Purpose already says the chart is on the Stats tab.
