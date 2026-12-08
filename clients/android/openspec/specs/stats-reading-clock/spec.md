# stats-reading-clock Specification

## Purpose

Shows the signed-in reader, in the Stats page's time range recap, when in the day and the week they read and listen in the chosen range.

## Requirements

### Requirement: Clock card
The recap MUST show a card labelled "Your reading clock" (shown in capitals) with a dial of the day's hours, the peak hour in the dial's centre, a sentence about when the reader reads, and one bar per weekday. When the card is at least 520dp wide, the dial MUST sit to the left of the sentence and the bars. When it is narrower, the dial MUST sit centred above them. The card MUST show the chosen range.

#### Scenario: Phone
- **WHEN** the card fills a phone's row
- **THEN** the dial is centred above the sentence and the weekday bars

### Requirement: Local hours
Time MUST be placed at the hour of the day it was read or listened, on the clock of the place where it was recorded, not the device's current time zone. Time recorded without a time zone MUST NOT be placed on the dial or the weekday bars.

#### Scenario: Reading while travelling
- **WHEN** the reader read at 9pm in New York and now opens the app in London
- **THEN** that time is counted at 9pm

### Requirement: Dial
The dial MUST show 24 ticks around a circle, one per hour, with midnight at the top and hours running clockwise. Each tick's length MUST be its hour's time relative to the busiest hour's, and an hour with no time MUST still show a short tick. Ticks over 70% of the busiest hour MUST use the accent color; over 35% a darker accent; over 5% a darker one still; and the rest a neutral color.

#### Scenario: Busiest hour
- **WHEN** the reader's busiest hour is 7am
- **THEN** the 7am tick is the longest and in the accent color

### Requirement: Peak hour
The dial's centre MUST show the busiest hour in the accent color, as "{h}am" or "{h}pm" on a 12-hour clock ("12am" for midnight, "12pm" for noon), with "Peak hour" (shown in capitals) below it. When two hours tie, it MUST show the later one.

#### Scenario: Peak in the morning
- **WHEN** most of the reader's time falls between 7 and 8 in the morning
- **THEN** the centre shows "7am" over "PEAK HOUR"

### Requirement: Sentence
The card MUST show "{lead} — {p}% of your recorded time lands {span}." for the part of the day with the most time, where p is that part's share of the dial's time, rounded down. When two parts tie, it MUST use the later one.

| Hours | Lead | Span |
|---|---|---|
| 5am–noon | "You read early" | "before noon" |
| Noon–5pm | "Afternoons are yours" | "between noon and 5pm" |
| 5pm–10pm | "Evenings are yours" | "between 5pm and 10pm" |
| 10pm–5am | "You read late" | "after 10pm" |

#### Scenario: Morning reader
- **WHEN** 48.7% of the reader's time in the range falls between 5am and noon, more than in any other part
- **THEN** the sentence reads "You read early — 48% of your recorded time lands before noon."

### Requirement: Weekday bars
Below the sentence, the card MUST show seven rows, "Mon" to "Sun", each with a bar and the day's total time. Each bar's length MUST be its day's time relative to the busiest day's, and the busiest day's bar MUST use the accent color. A day with no time MUST show an empty bar and "—".

#### Scenario: Weekday totals
- **WHEN** the reader read 3 hours 48 minutes on Tuesdays in the range, more than any other day
- **THEN** the Tue row reads "3 h 48 m" with a full accent bar

### Requirement: No local time
When none of the range's time has a recorded local hour, the card MUST show "No activity with a recorded local time in this period yet." in place of the dial, the sentence and the bars.

#### Scenario: Empty range
- **WHEN** the reader hasn't read or listened this week and the recap shows Week
- **THEN** the card shows its label and "No activity with a recorded local time in this period yet."

### Requirement: Time without a time zone
When at least one minute of the range's time was recorded without a time zone, the card MUST end with "{duration} of activity was recorded without a timezone and isn't shown here." It MUST NOT be shown for less than a minute.

#### Scenario: Unzoned time
- **WHEN** 1 hour 5 minutes of the range's time has no time zone
- **THEN** the card ends with "1 h 5 m of activity was recorded without a timezone and isn't shown here."

#### Scenario: Under a minute
- **WHEN** 40 seconds of the range's time has no time zone
- **THEN** the note isn't shown

### Requirement: Screen reader summary
A screen reader MUST read the dial as one item, saying "Reading clock. Peak hour {hour}.", and then the sentence and each weekday row as text, such as "Tue, 3 h 48 m".

#### Scenario: TalkBack
- **WHEN** a TalkBack user moves to the dial with a 7am peak
- **THEN** TalkBack reads "Reading clock. Peak hour 7am." and does not stop on individual ticks
