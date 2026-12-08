# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`.

- `feature/stats/ui/RangeRecap.kt`: `RangeRecap` fills the width of `StatsSections` (which has no side padding), clips to `RoundedCornerShape(Radius.xl)`, fills `palette.bg1`, draws a 1dp `palette.line` border all round, and pads its contents by `Spacing.screen` at the start, end and bottom. The tabs' 1dp rule under them sits inside that padding.
- `feature/stats/ui/StatsScreen.kt`: `StatsSections` pads the header and general stats by `Spacing.screen`, and passes the recap no modifier, so it is already full width.
- `feature/stats/ui/StatsGrid.kt`: `recapCardSurface()` and `statsCard()` give the recap's cards their `bg2` surface. They don't change.

## Goals / Non-Goals

**Goals:**
- The recap reads as a full-width section, not a card cut off by the screen.
- The recap's cards keep their width and stay in line with the general stats cards.

**Non-Goals:**
- Changing the recap's surface color, tabs, label or cards.
- Changing the general stats cards or the header.

## Mockups

Mock renders, not the app. The dashed red lines mark the page gutter.

Phone, dark and light:

![Recap band on a phone](mockups/recap-band-phone.png)

Unfolded, dark and light:

![Recap band unfolded](mockups/recap-band-unfolded.png)

## Decisions

### Hairlines drawn at the top and bottom, not a border

`RangeRecap` drops `clip(shape)` and `border(...)`. It keeps `background(palette.bg1)` and draws two 1dp `palette.line` rules, one at the top and one at the bottom, with `drawBehind`. That is a few lines in place, with no new shape or component. The alternative was a border with zero-width sides, but Compose's `border` has no per-side widths.

The inner padding stays `Spacing.screen`, so the recap's cards line up with the page title and the general stats cards, as now. The rule under the tabs stays inside that padding, as in the mockups.

### Full width in every window

The band spans the window on an unfolded foldable too. The page has no maximum content width today, so the band and the general stats cards stay on the same gutter at every width.

## Risks / Trade-offs

- [In the dark theme, `line` on `bg0` above the band is faint, so the band's top edge is mostly the change of surface] → Accepted. That matches how the old border read against `bg0`, and the surface step alone sets the band apart.
- [A band is the only full-width surface on the page] → Accepted. It's what sets the range's stats apart from the all-time ones below, which the spec asks for.
