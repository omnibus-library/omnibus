# stats-books-by-month Specification

## Purpose

Shows the signed-in reader, in the Stats page's general stats, how many books they finished in each of the last 12 months.

## Requirements

### Requirement: Books by month card
General stats MUST show a card labelled "Books finished · trailing 12 months" (shown in capitals), with "avg {x} / month" at its top right, where x is the mean over the 12 months to one decimal. Below them it MUST show one column per month, oldest on the left and the current month on the right. The card MUST NOT change with the recap's range.

#### Scenario: Average
- **WHEN** the reader finished 18 books in the last 12 months
- **THEN** the card reads "avg 1.5 / month"

### Requirement: Month columns
Each column MUST show the month's count above a bar and the month's initial below it, such as "N" for November. Each bar's height MUST be the month's count relative to the busiest month's. A month with no books MUST show a short stub and "0".

#### Scenario: Quiet months
- **WHEN** the reader finished 18 books in November and none in the other months
- **THEN** November's bar is full height with "18" above it, and every other month shows a stub and "0"

### Requirement: Highlighted months
The current month's bar and initial MUST use the accent color. The busiest month, when it isn't the current one, MUST use a darker accent. When months tie for busiest, it MUST be the latest of them. Other bars MUST use a neutral color.

#### Scenario: Current and busiest
- **WHEN** today is in December and November was the busiest month
- **THEN** December's bar and "D" are accent, and November's bar is a darker accent

### Requirement: Screen reader summary
A screen reader MUST read the chart as one item, saying "Books finished, last 12 months. {n} in total, most in {Month}.", or "Books finished, last 12 months. None finished." when every month is 0. It MUST NOT stop on individual months.

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to a chart with 18 books, most in November
- **THEN** TalkBack reads "Books finished, last 12 months. 18 in total, most in November."
