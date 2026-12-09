# Proposal

## Why

The `reading-activity` spec holds a "Stats page" requirement that describes the page itself: its title, its section label and its scrolling. The Stats page will hold more than the chart, so those rules need their own spec, separate from the chart.

## What Changes

- A new `stats-page` spec owns the page-level behavior of the Stats tab: the "Stats" title, the "Activity" section label, no placeholder text, and vertical scrolling.
- The "Stats page" requirement is removed from `reading-activity`, which keeps only the chart.
- No app behavior changes.

## Out of Scope

- Moving the loading, error, reload and sideways-scroll requirements out of `reading-activity`. They describe how the chart loads and fits, and stay with it until another section needs them.
- New page behavior, such as range tabs or a grid of stat cards. They are added to `stats-page` by the changes that build them.

## Capabilities

### New Capabilities

- `stats-page`: the Stats tab as a page: its title, its sections and how it scrolls.

### Modified Capabilities

- `reading-activity`: the "Stats page" requirement is removed, because `stats-page` now owns it.

## Impact

- **Specs only:** `openspec/specs/stats-page/spec.md` is created and `openspec/specs/reading-activity/spec.md` loses one requirement.
- **App code:** none.
