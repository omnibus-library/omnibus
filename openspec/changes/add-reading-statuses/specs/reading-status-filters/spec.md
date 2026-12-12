# Spec Delta

## Purpose

Lets a reader find books by reading status: in smart-shelf rules, and in the library filter bar on web and iOS.

## ADDED Requirements

### Requirement: Smart-shelf status rules take every status
A smart shelf's `status` rule SHALL accept any of the six statuses, with the operators `is` and `is not`. The rule SHALL use the shelf owner's statuses. `is unread` SHALL match only books whose status is `unread`, which includes books the owner never touched. It SHALL NOT match Want to read or DNF books.

#### Scenario: A DNF shelf
- **WHEN** a reader creates a smart shelf with the rule "status is dnf"
- **THEN** it holds exactly the books whose status for that reader is DNF

#### Scenario: Unread no longer catches Want to read
- **WHEN** a smart shelf has the rule "status is unread" and the owner marks one of its books Want to read
- **THEN** that book leaves the shelf

#### Scenario: Excluding finished books
- **WHEN** a smart shelf has the rule "status is not finished"
- **THEN** it holds every book whose status is anything other than Finished, Rereading included

#### Scenario: Unknown status value
- **WHEN** a client saves a status rule with the value `paused`
- **THEN** the API rejects it as an invalid rule

### Requirement: The library filter bar filters by status
The library filter bar on web and iOS SHALL offer a Status filter listing all six statuses. It SHALL include or exclude books by the asking reader's status, with values combined like every other filter field: any value matches within a clause, and clauses all apply. A filtered view saved as a shelf SHALL keep its Status clauses.

#### Scenario: Showing Want to read books
- **WHEN** a reader filters the library to Status: Want to read
- **THEN** only books they marked Want to read are listed

#### Scenario: Hiding DNF and Finished
- **WHEN** a reader excludes DNF and Finished
- **THEN** books with either status are hidden and all others are listed

#### Scenario: Filters are per reader
- **WHEN** two readers apply Status: Reading on the same library
- **THEN** each sees the books they are reading themselves
