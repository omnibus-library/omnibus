# Spec Delta

## Purpose

Builds on `add-book-clubs` and `add-club-chat`. Lets club members ask the group a question in the chat — which night, which book — and see who chose what.

## ADDED Requirements

### Requirement: Any member can post a poll in the chat
Any member SHALL be able to post a poll as a chat message with a question and two or more options. A poll SHALL be able to collect a thread of replies like any message. Binds: REST API, web, iOS.

#### Scenario: Posting a poll
- **WHEN** a member posts a poll with a question and three options
- **THEN** it appears in the chat as a poll every member can vote in

#### Scenario: A poll with one option
- **WHEN** a member posts a poll with fewer than two options
- **THEN** it is rejected

### Requirement: Options are text or library books
Each poll SHALL have options that are either all text or all library books. A book option SHALL be a book with a library record, and clients SHALL show its cover and title. Binds: REST API, web, iOS.

#### Scenario: A book poll
- **WHEN** a member posts a poll whose options are three library books
- **THEN** members see each option as that book's cover and title

#### Scenario: Mixing kinds
- **WHEN** a poll mixes text and book options
- **THEN** it is rejected

### Requirement: The creator chooses single or multiple choice
The poll's creator SHALL choose whether each voter picks exactly one option or any number of options. Binds: REST API, web, iOS.

#### Scenario: Single-choice vote
- **WHEN** a voter in a single-choice poll picks a second option
- **THEN** their vote moves to the second option

#### Scenario: Multiple-choice vote
- **WHEN** a voter in a multiple-choice poll ticks two options
- **THEN** both count as their votes

### Requirement: Votes show who voted
Every member SHALL see each option's vote count and the names of who voted for it. Binds: REST API, web, iOS, MCP.

#### Scenario: Seeing votes
- **WHEN** a member opens a poll
- **THEN** each option shows its voters by name

### Requirement: Votes can change until the poll closes
A voter SHALL be able to change or withdraw their vote while the poll is open. Once closed, no vote SHALL change. Binds: REST API, web, iOS.

#### Scenario: Voting on a closed poll
- **WHEN** a member votes after the poll has closed
- **THEN** the request is rejected and the results are unchanged

### Requirement: A poll closes by hand or at its end time
A poll SHALL close when its creator, the club owner or a server admin closes it, or when its optional end time passes. A closed poll SHALL show its final results and that it is closed. Closing a book poll SHALL NOT change the club's current book or up-next list. Binds: REST API, web, iOS.

#### Scenario: A poll reaches its end time
- **WHEN** a poll's end time passes
- **THEN** it reads as closed with its final results, with no one acting

#### Scenario: A member closes someone else's poll
- **WHEN** a member who is not the creator, owner or an admin closes a poll
- **THEN** the request is forbidden

#### Scenario: A book poll closes
- **WHEN** a book poll closes with a clear winner
- **THEN** the club's current book and up-next list are unchanged

### Requirement: The assistant can read, vote in and start polls
The MCP tools SHALL read polls and their results, and SHALL let the assistant vote and start a poll on the signed-in user's behalf, only with explicit confirmation. They SHALL NOT edit or close polls. A poll the assistant starts SHALL be labelled like any message the assistant posts. Binds: MCP.

#### Scenario: Assistant reads a poll
- **WHEN** the assistant reads a club's chat containing a poll
- **THEN** it returns the poll's options, voters and whether it is closed

#### Scenario: Assistant votes for the user
- **WHEN** the user tells the assistant which option to pick and confirms
- **THEN** the vote is recorded as the user's vote
