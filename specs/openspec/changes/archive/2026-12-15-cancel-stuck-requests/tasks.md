# Tasks

## 1. Server: cancel and undo a stuck request

- [x] 1.1 Add `stuck` to the states `cancel` matches in `db/src/requests/store/change.rs` and update its `///`; verify with new cases in `db/src/requests/store/tests/change.rs`: `cancel_moves_a_stuck_request_to_cancelled_when_it_found_nothing` and `cancel_refuses_a_request_already_cancelled`
- [x] 1.2 Skip `ensure_room` in `undo_cancel` when `prior_state` is `stuck`; verify with `undo_cancel_restores_a_stuck_request_with_its_reason_and_detail` and `undo_cancel_restores_a_stuck_request_when_a_new_request_for_the_book_is_live` in the same file
- [x] 1.3 Prove a cancelled Stopped-moving request's download reaches the removal list after the grace and a not-found one's doesn't; verify with `claim_due_cancels_removes_the_download_of_a_request_cancelled_from_stuck` in `db/src/requests/poller/tests/removal.rs`, with no poller code change
- [x] 1.4 Change `post_cancel_request`'s 409 body to "this request is already cancelled or downloaded" and its `#[utoipa::path]` 409 description in `server/src/backend/requests.rs`; verify with `post_cancel_request_cancels_a_stuck_request` (200) and `post_cancel_request_says_why_when_already_cancelled` (409 body) in `server/src/backend/requests/tests/cancel.rs`
- [x] 1.5 Run `just openapi-gen` and commit `openapi/openapi.json`; verify `cargo test -p omnibus spec_matches_committed_openapi_json` passes

## 2. Web: Cancel on a stuck lane

- [x] 2.1 Let `isCancellable` in `frontend-js/src/pages/BookRequest/requestView.ts` return true for `stuck` (leave `isLive` alone); verify with a `stuck` row in the `isCancellable` table in `requestView.test.ts`
- [x] 2.2 In `BookRequest.tsx`, put a stuck lane's Cancel request in the Stuck block's `rq-actions` row after Try again, so the two sit side by side; verify with a `BookRequest.stories.tsx` story whose `play` finds Cancel request on a stuck lane for an asker without Pick versions, and none on another reader's
- [x] 2.3 Extend `ui_tests/playwright/tests/flows/book_request.spec.ts` with a step that cancels a not-found request and sees it Cancelled with Undo; verify with `just e2e-ci tests/flows/book_request.spec.ts`

## 3. iOS: Cancel on a stuck lane

- [x] 3.1 Let `BookRequestFlow.isCancellable` return true for `.stuck`; verify with a case in `omnibus-ios/omnibusTests/BookRequestFlowTests.swift` and `just ios-test`
- [x] 3.2 In the `.stuck` case of `RequestLane.swift`, put Cancel request in one `HStack` with Try again, after it, labelled for another reader's request, and keep it out of the separate actions row; verify with an `ios-validate` screenshot of a stuck lane

## 4. Android: Cancel on a stuck lane

- [x] 4.1 Let `isCancellable` in `clients/android/app/src/main/java/com/omnibus/omnibus/feature/requests/RequestRules.kt` return true for `RequestState.Stuck`; verify with an `it("offers Cancel on a stuck request")` in `RequestRulesTest.kt` under "whether Cancel is offered", and `./gradlew test`
- [x] 4.2 In `RequestLane.kt`, put a stuck lane's Cancel request in one `Row` with Try again, after it, and keep it out of `LaneActionRow`; verify on an emulator against `just mock-requests --local`

## 5. Docs and design

- [x] 5.1 In `site/src/docs/book-requests.html` (Following a request, Stuck), say the requester or anyone who can pick versions can cancel a stuck request; verify with `just site-docs-check`
- [x] 5.2 Add a stuck-request cancel scenario to `docs/wishlists.md`, next to S7; verify it reads against the spec's scenarios
- [x] 5.3 Fold the stuck lane with Cancel request into Core and move any new parts into DS · Components, following the omnibus-figma skill (Folding shipped work in, then Components on approval); verify the frames carry the shipped status

## Workflow follow-up

- Ship sections 1–5 as one PR, closing #3319.
- Archive the change after it merges.
