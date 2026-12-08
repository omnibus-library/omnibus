# stats-time-split Specification

## Purpose

Shows the signed-in reader, in the Stats page's time range recap, which genres the books they read in the chosen range belong to, and how their time split between reading and listening.

## Requirements

### Requirement: Time split card
The recap MUST show a card labelled "Where the time went" (shown in capitals) with a donut of genres and its legend, and below them a reading and listening split. The card MUST show the chosen range.

#### Scenario: Card contents
- **WHEN** the reader read tagged books this month and the recap shows Month
- **THEN** the card shows the donut, a legend row per slice, and the "Read" and "Listened" bars

### Requirement: Genre slices
The donut MUST have one slice for each of the four genres with the most books the reader read or listened to in the range, largest first, and one "Other" slice for the rest. "Other" MUST NOT be shown when there are four genres or fewer. Each slice's share MUST be its books over the total across all genres. A book with several genres counts once in each.

#### Scenario: Six genres
- **WHEN** the range's books span six genres
- **THEN** the donut shows the four largest genres and "Other", which holds the other two

### Requirement: Legend
Beside the donut, or below it when the card is narrower than 400dp, the card MUST list each slice with its color, its name and its share as a whole percent. The shares MUST add up to exactly 100%, by giving the leftover points to the slices with the largest remainders.

#### Scenario: Shares add up
- **WHEN** three genres each have one book
- **THEN** the legend shows 34%, 33% and 33%

### Requirement: Slice colors
The first slice MUST use the accent color, and the next three MUST each be a step further from the accent toward the card's surface. "Other" MUST use a neutral color.

#### Scenario: Slice order
- **WHEN** the donut shows five slices
- **THEN** the largest genre is in the accent color and "Other" is neutral

### Requirement: Donut centre
The donut's centre MUST show the number of the range's books that have a genre, with "tagged" below it. When some of the range's books have no genre, the card MUST show "+{n} books without a genre", or "+1 book without a genre", below the legend.

#### Scenario: Untagged books
- **WHEN** the reader read eight books in the range and six have a genre
- **THEN** the centre shows "6" over "tagged", and the card shows "+2 books without a genre"

### Requirement: No genres
When none of the range's books has a genre, the card MUST show "No tagged reading in this period yet." in place of the donut and its legend.

#### Scenario: Nothing tagged
- **WHEN** none of the books the reader read this week has a genre
- **THEN** the card shows "No tagged reading in this period yet." and still shows the split if there is time

### Requirement: Reading and listening split
Below the donut, the card MUST show two bars side by side: "Read {p}%" and "Listened {p}%", each the share of the range's time spent reading or listening, as whole percents adding up to 100. The split MUST NOT be shown when the range has no reading and no listening time.

#### Scenario: Mostly listening
- **WHEN** the reader read for 36 minutes and listened for 9 hours 24 minutes in the range
- **THEN** the bars read "Read 6%" and "Listened 94%"

### Requirement: Screen reader summary
A screen reader MUST read the donut and its legend as one item, saying "Genres of {n} tagged books." and then each slice's name and share, such as "Dystopian 18%". The split MUST be read as text.

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to a donut of six tagged books with two genres at 50% each
- **THEN** TalkBack reads "Genres of 6 tagged books. Fantasy 50%, Horror 50%."
