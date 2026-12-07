# Proposal

## Why

The totals and charts in the recap describe a range in aggregate. Readers also want its records: the biggest book, the fastest read, the best day. They make a range memorable and are what readers share.

## What Changes

- The recap ends with up to eight standout tiles: Longest book, Shortest book, Fastest read, Longest sitting, Biggest day, Busiest week, Most-read author and Most-read subject.
- Each shows only when the range has it. The first one shown is tinted toward the accent.
- A note explains how Fastest read counts days.
- Headlines wrap to two lines rather than being cut off in a tile.

## Out of Scope

- Tapping a standout to open its book, author or subject.

## Capabilities

### New Capabilities

- `stats-standouts`: the standout tiles at the end of the time range recap.

### Modified Capabilities

None.

## Impact

- **App code:** `feature/stats/` (tiles and pure helpers), `data/stats/` (superlatives, busiest week and top authors and tags from the range summary).
- **Server:** none.
