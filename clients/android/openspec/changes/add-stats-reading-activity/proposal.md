# Proposal

## Why

The Stats tab is still an "under construction" placeholder, so a reader can't see any of their stats on Android. This change fills it with its first real content: the reading activity chart, a calendar grid of how much the reader read and listened each day.

There is no GitHub issue for this change yet.

## What Changes

- The Stats tab's placeholder is replaced by a "Stats" page with an "Activity" chart. It covers the last 26 weeks (about six months), as on iOS, with one square per day, shaded by the time read and listened that day, with month labels and a Less/More legend.
- The page has loading, error and retry states. The chart reloads when the page comes back on screen and on pull to refresh.
- The last loaded chart is saved on the device for each library and username, and shown when the server can't be reached.
- The chart follows the iOS client's, with two Android differences:
  - iOS hides the chart when the reader has no activity. It is the only content on this page, so Android shows an empty grid with a line of text instead.
  - Android gives screen readers a text summary of the chart.

## Out of Scope

- Every other part of the iOS Stats tab: the streak, reading goals, the four-week strip, the period switcher and its tiles, the drill-in sheets, the reading clock, the genre chart, standouts, top authors and tags, finished books, in-progress books, books per month, and the library's size and make-up.
- Viewing another reader's stats.
- Tapping a day to see its figures. The iOS chart doesn't respond to taps either.
- The iOS two-page layout on wide windows. With only one chart there is nothing to put on a second page.
- Adding reading or listening that is still waiting to be sent to the server. The chart shows what the server has.
- The You tab, which keeps its placeholder.

## Capabilities

### New Capabilities

- `reading-activity`: the reading activity chart on the Stats tab: what it shows, its states, when it reloads, and what is shown offline.

### Modified Capabilities

None. `openspec/specs/` has no specs yet, and no spec under `omnibus/docs/features/` or `omnibus/docs/specs/` covers the Stats tab.

## Impact

- **App code:** a new stats data package and stats feature package; the Stats entry in `SignedInShellScreen`; removal of the Stats half of the under-construction placeholder (page, illustration, strings, tests and screenshot reference).
- **Server API:** reads the existing `GET /api/stats`. No server change.
- **Database:** `OmnibusDatabase` gets a new table and moves from schema version 1 to 2, with a migration and its test.
- **Documents:** `omnibus/docs/engineering/local-storage.md` lists what the device stores, so it needs the new table and a version bump.
- **Dependencies:** none added.
