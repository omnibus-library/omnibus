# Design

## Context

Paths are relative to `app/src/main/java/com/omnibus/omnibus/`.

- `feature/stats/ui/ActivityChart.kt` draws the squares and month labels on one `Canvas` inside a reversed `horizontalScroll`, so scroll position zero is the newest week. Sizes are constants: `CELL = 11.dp`, `GAP = 3.dp`, `CELL_CORNER = 2.5.dp`. The card wraps its content's width.
- `define-stats-page-layout` adds `StatsGrid`, which gives each card a fixed width and stretches cards in a row to the tallest with `Modifier.fillMaxRowHeight()`.
- `ui/components/EdgeFade.kt` fades content under a system bar, top or bottom only.

## Goals / Non-Goals

**Goals:**
- The card follows the grid like every other card.
- A scrolled chart shows that there is more beyond its edges.

**Non-Goals:**
- Changing the 26-week range, the shading or the summary.

## Decisions

### Squares sized from the card's height

The chart measures the height it is given, takes off the fixed heights of the month label row and its gap, and solves `7 × cell + 6 × gap = available`, with `gap = cell × 3/11`. The cell is never under 11dp. The corner radius scales with the cell (2.5/11). On a phone the card is alone in its row, so its height is its natural height and the squares stay at 11dp.

The card's own `wrapContentWidth` is removed, and it fills the width `StatsGrid` gives it. Inside, the chart's `Canvas` width is `26 × cell + 25 × gap`. When that is narrower than the card, the canvas sits at the leading edge and the scroll has nothing to do.

The legend keeps its 9dp squares and stays aligned to the trailing edge of the chart's visible area, which is the "Legend" requirement as it stands.

### Fades drawn over the scroll

Each side gets a 28dp horizontal gradient from the card's surface color to transparent, drawn over the scroll area with `drawWithContent`. A side's fade shows only when the scroll can move that way: `canScrollForward` and `canScrollBackward`, mapped to leading and trailing through the reversed scroll. The fades cover the month labels too, because they are inside the same scroll.

`EdgeFade.kt` only handles top and bottom against `bg0`, so it isn't reused. This is a few lines of drawing, not a component.

### No upper size

The tallest card that can share the row is Recently finished with four rows, which puts the squares near 30dp. That is large but still reads as a calendar, so there is no cap.

## Risks / Trade-offs

- [Bigger squares make a wider chart, so a foldable reader scrolls further] → Accepted. It opens on today, and the fade shows the rest is there.
- [The row's height depends on the other card, so the squares change size when that card loads] → Placeholders keep each card at its loaded layout, so the jump happens at most once, when data arrives.
