# stats-streak Specification

## Purpose

Shows the signed-in reader, at the top of the Stats page, how many days in a row they have been reading, a strip of their recent days, and how many books they have finished this year.

## Requirements

### Requirement: Header layout
The header MUST show the run, the longest-run line and the spark in one column, with the year count beside them at the trailing edge, aligned to the spark's bottom. When the header is narrower than 480dp, the year count MUST sit below the spark instead, so the spark keeps the full width. The header MUST show the reader's stats for all time, whatever range the recap shows.

#### Scenario: Phone
- **WHEN** the header is 372dp wide
- **THEN** the year count sits below the spark, and the spark spans the header's width

#### Scenario: Unfolded foldable
- **WHEN** the header is 688dp wide
- **THEN** the year count sits beside the spark, at the trailing edge

#### Scenario: Changing the recap's range
- **WHEN** the reader picks another range in the recap
- **THEN** nothing in the header changes

### Requirement: Run
A run is the number of days in a row, ending today or yesterday, on which the reader read or listened. Above the run, the header MUST show "You are on a run" (shown in capitals, in the accent color), or "No run right now" when the run is 0. The run MUST be shown large as "{n} day." for 1 and "{n} days." otherwise, with the full stop in a muted color.
The reason for counting a run that ended yesterday is that a reader who hasn't read yet today hasn't broken it.

#### Scenario: Read yesterday, not yet today
- **WHEN** the reader read on each of the last three days before today, and not yet today
- **THEN** the header shows "YOU ARE ON A RUN" and "3 days."

#### Scenario: No run
- **WHEN** the reader last read three days ago
- **THEN** the header shows "NO RUN RIGHT NOW" and "0 days."

### Requirement: Longest run
Below the run, the header MUST show "Your longest ever is {n} days." with the reader's longest run on record, or "That is the longest run you have recorded." when the current run is at least as long. It MUST say "1 day" for a longest run of one. It MUST show nothing there when the reader has no run on record.

#### Scenario: Longer run in the past
- **WHEN** the current run is 1 day and the longest on record is 5
- **THEN** the line reads "Your longest ever is 5 days."

#### Scenario: Current run is the longest
- **WHEN** the current run is 6 days and the longest on record is 6
- **THEN** the line reads "That is the longest run you have recorded."

### Requirement: Spark days
Below the longest-run line, the header MUST show a spark: one bar per day, ending today on the right. It MUST show as many whole weeks as fit across the header's width with each bar at least 8dp wide and 2dp between bars, and the bars MUST stretch to fill the width. Under the spark it MUST show "{n} weeks ago" (or "1 week ago") at the left and "today" at the right.

#### Scenario: Phone
- **WHEN** the header is 372dp wide
- **THEN** the spark shows 35 bars and reads "5 weeks ago" under its left end

#### Scenario: Wider window
- **WHEN** the header is wide enough for 8 weeks of bars but not 9
- **THEN** the spark shows 56 bars and reads "8 weeks ago"

### Requirement: Spark bars
Each bar's height MUST be its day's reading and listening time, relative to the busiest day the spark shows. A day with no reading or listening MUST show a short neutral stub. Bars for the days of the current run MUST use the accent color, and other days a neutral color.

#### Scenario: Run highlighted
- **WHEN** the reader is on a 3-day run that includes today
- **THEN** the last three bars are accent and the others are neutral

#### Scenario: Idle day
- **WHEN** the reader didn't read or listen on a day the spark shows
- **THEN** that day's bar is a short neutral stub, not a gap

### Requirement: Year count
At the header's trailing edge, the header MUST show "{yyyy} so far" (shown in capitals), with this year, and below it "{n} books", or "1 book", counting the books the reader has finished this year. The year count MUST NOT be shown when the server doesn't send it.

#### Scenario: Books this year
- **WHEN** the reader has finished 18 books in 2026 and today is in 2026
- **THEN** the header shows "2026 SO FAR" and "18 books"

### Requirement: Screen reader summary
A screen reader MUST read the spark as one item, saying "Daily reading, last {n} weeks. {a} active days.", where a is the number of days the spark shows with reading or listening, with "1 week" and "1 active day" for one. The run, the longest-run line and the year count MUST be read as text.

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to a 5-week spark with 12 active days
- **THEN** TalkBack reads "Daily reading, last 5 weeks. 12 active days."
