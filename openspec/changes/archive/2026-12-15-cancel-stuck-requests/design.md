# Design

## Context

See proposal.md for why. Cancel today is one conditional `UPDATE` (`cancel` in `db/src/requests/store/change.rs`) that records `prior_state`, `cancelled_by` and a `cancel_at` ten seconds out, and only matches `looking`, `choose`, `chosen` or a download still running. `undo_cancel` copies `prior_state` back, after `ensure_room` checks the reader's live count and that no other live request exists for the same book and format. When the grace ends, the poller's `claim_due_cancels` moves any `client_hash` onto the removal list. It doesn't look at `prior_state`, so it already handles a request cancelled from Stuck.

Cancel doesn't clear `stuck_reason` or `stuck_detail`, so a request cancelled from Stuck still has both.

Each client gates Cancel with `canCancel(viewer, request) && isCancellable(request)`, where `isCancellable` is "downloading, or `isLive`". `isLive` also drives the polling, the grouping and the counts, so it must not change.

## Goals / Non-Goals

**Goals:**
- One server rule and one client rule per platform, with no new route, wire field or migration.

**Non-Goals:**
- Re-reading the lane after a refused cancel. The clearer 409 message covers the race; the clients' existing polling catches the lane up.
- Asking for confirmation before cancelling a Stuck request. Undo is the safety net here, as it is for every other cancel.

## Decisions

- **Add `stuck` to the states `cancel` matches.** Every stuck reason qualifies. A `couldnt_add` request's finished download is removed after the grace, like any cancelled download. That is what cancelling means, and Try again is still there for a reader who wants the add retried. The alternative, only `not_found` and `search_failed`, would leave readers stuck on the two reasons with a download still in the client, which are the ones most worth clearing.
- **`undo_cancel` skips `ensure_room` when `prior_state` is `stuck`.** A Stuck request isn't live, so putting one back can't break the live cap. It can't duplicate a live request either: a reader may already hold a live request for the same book while an old one sits Stuck. Running the check would refuse an undo that harms nothing. The grace check (`cancel_at > now`) still applies.
- **409 wording: "this request is already cancelled or downloaded".** After this change those are the only states left that a cancel refuses. The clients already show the server's text after "Couldn't cancel: ", so no client wording changes.
- **Clients: `isCancellable` adds `stuck`; `isLive` stays as it is.** The label follows the early-state rule: a Stuck lane says **Cancel request**, since nothing it holds is moving. The Cancel sits in one row with Try again, after it, in the ghost style other lanes use; without Try again it sits alone in that row. Today every client draws Try again in the stuck body and Cancel in a separate actions row below it, which would stack them, so each moves the stuck lane's Cancel into Try again's row: web's Stuck block, iOS's `.stuck` case in `RequestLane.swift`, and Android's stuck body in `RequestLane.kt`.
- **One implementation PR.** The server, web, iOS and Android changes ship together, so no client offers a Cancel the server would refuse.

## Risks / Trade-offs

- [An older client against a new server] still hides Cancel on Stuck lanes. Nothing breaks, and it gains the button when it updates.
- [A new client against an older server] would offer Cancel and get a 409. All clients in this repo ship with the server, but a stale iOS or Android build could see this. The new 409 text only arrives with the new server, so an old server still says "can't be cancelled". This is accepted: it is the behaviour every client has today.
- [Cancelling a `couldnt_add` request] deletes a finished download that a later Try again might have used. Undo covers a mistaken press within the grace.
