# Spec Delta

## Purpose

Defines what counts as a finished book in reading stats and goals, now that a reader can finish a book more than once or stop partway.

## ADDED Requirements

### Requirement: Every finished read counts as a completion
Books finished, the yearly goal, books per month, the finished list, completion superlatives and the chart builder's books-finished measure SHALL count each finished read once, dated at its end time. A book finished twice SHALL count twice. Journal entries at 100% SHALL keep counting as they do today. An undated finished read SHALL count in all-time figures only.

#### Scenario: A reread in the same year
- **WHEN** a reader finishes a book in March and finishes a reread of it in November
- **THEN** that year's books-finished count and goal progress both include the book twice

#### Scenario: Status moved back to Unread
- **WHEN** a reader marks a finished book Unread
- **THEN** its finished read still counts toward books finished

#### Scenario: Placeholder read from Rereading
- **WHEN** a reader chooses Rereading on a book they never finished, which records an undated finished read
- **THEN** the all-time finished count includes it and no year or month does

### Requirement: The goal says rereads count
Where web and iOS show the yearly goal, they SHALL state "Rereads count toward it."

#### Scenario: Viewing the goal
- **WHEN** a reader opens their yearly goal on web or iOS
- **THEN** the text "Rereads count toward it." is shown with it

### Requirement: DNF reads are not completions
A DNF read SHALL NOT count toward books finished, the goal or any completion figure. The time spent and the pages covered while reading a DNF book SHALL count toward reading time, pages, streaks and daily goals as before.

#### Scenario: Giving up on a book after a long session
- **WHEN** a reader reads for an hour and then marks the book DNF
- **THEN** books finished is unchanged and the hour stays in reading time and that day's streak

### Requirement: Stats show how far a DNF read got
Where stats list a reader's reads, web and iOS SHALL be able to show DNF reads beside finished ones, labelled "DNF at N%". N is the furthest whole-book percent the reader reached between the read's start and end, rounded down. A DNF read with no recorded position SHALL be labelled "DNF".

#### Scenario: Gave up at a third
- **WHEN** a reader got 34.8% through a book in a read that ended DNF
- **THEN** the stats list that read as "DNF at 34%"

### Requirement: Household stats follow the same rules
Stats a reader views for another household member SHALL count completions and DNF reads by the same rules.

#### Scenario: Viewing a partner's rereads
- **WHEN** a reader views a household member who finished a book twice this year
- **THEN** that member's books finished this year includes it twice
