# book-request-cancellation Specification

## Purpose

Says which book requests a reader can cancel, who can cancel them, what Undo restores during the grace, and what happens to a download once a cancel is final. Binds the REST API, web, iOS and Android.

## Requirements

### Requirement: Cancellable requests
The REST API SHALL cancel a request that is looking, waiting on a pick, picked, still downloading, or Stuck for any reason. It SHALL refuse with 409 a request that is already cancelled or fully downloaded, and the response body SHALL say which.

#### Scenario: A stuck request that found nothing is cancelled
- **WHEN** the reader who made a request stuck as Couldn't find it cancels it
- **THEN** the API answers 200, the request reads `cancelled`, and it carries a `cancel_at`

#### Scenario: A stuck request on a stalled download is cancelled
- **WHEN** someone who can pick versions cancels a request stuck as Stopped moving
- **THEN** the API answers 200 and the request reads `cancelled`

#### Scenario: A request already cancelled is refused
- **WHEN** a reader cancels a request that is already `cancelled`
- **THEN** the API answers 409 with a message saying the request is already cancelled or downloaded

#### Scenario: A fully downloaded request is refused
- **WHEN** a reader cancels a request whose download is complete
- **THEN** the API answers 409 and the request is unchanged

### Requirement: Who can cancel
Only the reader who made a request, a reader who can pick versions, or an admin SHALL be able to cancel it. A Stuck request SHALL follow the same rule as any other.

#### Scenario: Another reader without Pick versions is refused
- **WHEN** a reader who can't pick versions cancels another reader's stuck request
- **THEN** the API answers 403 and the request stays Stuck

### Requirement: Undo restores a stuck request
Undo within the grace SHALL put a request cancelled from Stuck back to Stuck with the same reason and detail. It SHALL do so even when the reader holds the most live requests allowed or has since started another request for the same book and format.

#### Scenario: Undo puts back the reason and detail
- **WHEN** a reader undoes the cancel of a request stuck as Couldn't find it, within the grace
- **THEN** the request reads `stuck` with reason `not_found` and the same detail as before

#### Scenario: Undo after a new request for the same book
- **WHEN** a reader cancels a stuck ebook request, requests the ebook again, then undoes the first cancel within the grace
- **THEN** the first request is Stuck again and the new request is unchanged

#### Scenario: Undo after the grace is refused
- **WHEN** a reader undoes the cancel of a stuck request after its `cancel_at`
- **THEN** the API answers 409 and the request stays cancelled

### Requirement: A cancelled download is removed
When the grace of a cancelled request ends, a download it still has in the download client SHALL be removed, whatever state the request was cancelled from.

#### Scenario: A stalled download is removed after the grace
- **WHEN** a request stuck as Stopped moving is cancelled and its grace ends
- **THEN** its download is removed from the download client

#### Scenario: A request with no download leaves the client alone
- **WHEN** a request stuck as Couldn't find it is cancelled and its grace ends
- **THEN** nothing is removed from the download client

### Requirement: Clients offer Cancel on a stuck request
Web, iOS and Android SHALL offer **Cancel request** on a Stuck lane to a viewer who may cancel it, in the same row as Try again and after it when that is offered. The button SHALL look like the Cancel on other lanes, and SHALL name the requester and book for a screen reader when the request is another reader's.

#### Scenario: A requester without Pick versions can clear their stuck request
- **WHEN** a reader who can't pick versions opens their own stuck request
- **THEN** the lane shows Cancel request, and pressing it cancels the request and offers Undo

#### Scenario: A chooser sees both buttons
- **WHEN** a reader who can pick versions opens any stuck request
- **THEN** the lane shows Try again and Cancel request

#### Scenario: Another reader's stuck request offers no Cancel
- **WHEN** a reader who can't pick versions opens another reader's stuck request
- **THEN** the lane shows no Cancel request
