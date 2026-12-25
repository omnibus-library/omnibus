# request-summary Specification

## Purpose

A REST endpoint that counts book requests by state, for the signed-in reader or for everyone, so a client can summarise requests without listing them.

## Requirements

### Requirement: Requests are counted by state
`GET /api/requests/summary` SHALL return one count for each request state: looking, choose, chosen, on its way, ready, stuck and cancelled. A state with no requests SHALL count 0. Cancelled SHALL count only requests cancelled in the last 30 days. Every other state SHALL count every request currently in it.

#### Scenario: Counts
- **WHEN** a reader has two requests on their way, one ready and none in any other state
- **THEN** the response has on its way 2, ready 1, and 0 for every other state

#### Scenario: Old cancellations drop out
- **WHEN** a request was cancelled 45 days ago
- **THEN** it is not in the cancelled count

### Requirement: The summary is scoped to Mine or Everyone
The endpoint SHALL take `scope`, either `mine` or `everyone`, defaulting to `mine`. `mine` SHALL count the signed-in reader's own requests, and `everyone` SHALL count every reader's requests, since requests are public on the server. Any signed-in reader SHALL be able to ask for either scope.

#### Scenario: Default scope
- **WHEN** a reader calls the endpoint without `scope`
- **THEN** only their own requests are counted

#### Scenario: Everyone
- **WHEN** a reader calls it with `scope=everyone`
- **THEN** every reader's requests are counted

### Requirement: The summary follows the requests switch and sign-in
The endpoint SHALL answer 404 while the server has book requests off, as every requests route does. It SHALL answer 401 to a caller who isn't signed in, and 400 when `scope` isn't `mine` or `everyone`.

#### Scenario: Requests off
- **WHEN** the server has book requests off
- **THEN** the endpoint answers 404

#### Scenario: Bad scope
- **WHEN** a reader calls it with `scope=household`
- **THEN** the endpoint answers 400
