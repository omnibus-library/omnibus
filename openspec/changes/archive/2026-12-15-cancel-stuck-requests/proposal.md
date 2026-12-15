# Proposal

## Why

A book request that ends Stuck can't be cancelled: the server answers 409 and every client hides Cancel on it. A reader who can't pick versions sees only "Waiting for someone who can pick versions to try again", so a request that found nothing sits on the book page for good. A reader who taps Cancel just as a search goes stuck gets "Couldn't cancel: this request can't be cancelled", which doesn't say why (#3319).

## What Changes

- A Stuck request can be cancelled, whatever its reason: Couldn't find it, the search failing, Stopped moving or Couldn't add it.
- Undo works the same as for any other cancel. Within the grace it puts the request back to Stuck with the same reason and detail.
- Once the grace ends, a download still in the client (Stopped moving, Couldn't add it) is removed, as it is for any cancelled download.
- Web, iOS and Android offer **Cancel request** on a Stuck lane beside Try again. It goes to the reader who made the request and to anyone who can pick versions, the same people who can cancel today.
- A cancel the server refuses says why: the request is already cancelled or already downloaded.
- REST API: `POST /api/requests/{id}/cancel` accepts a stuck request; its 409 now means only already cancelled or fully downloaded. No route or wire type changes.
- Out of scope:
  - deleting a cancelled request, or the file-less book a request made;
  - changing how a search builds its query, or how stuck requests are retried;
  - Kobo, KOReader and MCP, which don't cancel requests.

## Capabilities

### New Capabilities
- `book-request-cancellation`: which requests can be cancelled and by whom, the Undo grace and what it restores, what happens to a download after a cancel, and where the clients offer Cancel.

### Modified Capabilities

## Impact

- `db`: `cancel` and `undo_cancel` in `db/src/requests/store/change.rs`.
- `server`: `post_cancel_request` in `server/src/backend/requests.rs` (409 wording and docs), then `openapi/openapi.json`.
- Web: `isCancellable` in `frontend-js/src/pages/BookRequest/requestView.ts` and the Stuck lane in `BookRequest.tsx`.
- iOS: `BookRequestFlow.isCancellable` and the Stuck lane in `RequestLane.swift`.
- Android: `isCancellable` in `RequestRules.kt` and the Stuck lane in `RequestLane.kt`.
- Docs: `site/src/docs/book-requests.html` and `docs/wishlists.md`.
- Implementation ships as one PR across the server and all three clients.
