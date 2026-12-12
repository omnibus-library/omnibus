# Tasks

## 1. Designs

- [x] 1.1 Build the Delete account comps on a new `Delete Account` page in Feature Proposals (omnibus-figma skill): the settings entry and the confirmation for web 1440, iOS and Android, plus the wrong-password, locked, last-admin and deleted-account-notice states. Verify by linking the chosen frames on #3289, #3200 and #3296 and getting the user's sign-off there.

## 2. Server endpoint

- [x] 2.1 Add `db::auth::confirm_password(pool, user_id, password)` to `db/src/auth/login.rs`, extracting `verify_login`'s failed-attempt `UPDATE` into one private helper both call. Verify with `db/src/auth/login/tests.rs`: `confirm_password_returns_locked_without_checking_password_while_locked`, `confirm_password_does_not_move_the_lock_window`, `confirm_password_counts_a_wrong_password_toward_the_lockout`, `confirm_password_locks_after_the_threshold`, `confirm_password_accepts_the_correct_password`; the existing `verify_login` tests still pass.
- [x] 2.2 Add `DeleteAccountRequest { password }` to `shared/` (2.3's tests exercise it), and `delete_account_handler` for `DELETE /api/auth/account` in `server/src/auth/handlers.rs`, registered in `auth_routes()` with `#[utoipa::path]`. It refuses impersonation and token or Basic callers first, then calls `confirm_password`, then `db::auth::delete_user` (its `LastAdmin` through `auth_error_to_response`), then clears the cookie the way logout does.
- [x] 2.3 Verify 2.2 with integration tests in `server/src/auth/handlers/tests/`: `delete_account_deletes_user_and_clears_cookie_when_password_correct` (also asserting another session and an API token of that user now get `401`), `delete_account_returns_403_and_keeps_user_when_password_wrong`, `delete_account_returns_401_when_unauthenticated`, `delete_account_returns_403_when_impersonating`, `delete_account_returns_403_for_api_token_caller`, `delete_account_returns_403_for_basic_caller`, `delete_account_returns_409_cannot_remove_last_administrator`, `delete_account_returns_429_with_retry_after_for_any_password_while_locked`, `delete_account_wrong_passwords_lock_sign_in`, and `delete_account_allowed_when_registration_disabled`.
- [x] 2.4 Add `/api/auth/account` to `auth_prefixes` in `server/src/main.rs`. Verify with an assert in `server/src/server/tests.rs` that `build_router_limiters(..).auth_prefixes` contains it.
- [x] 2.5 Verify the data effects at the db level with one test beside `delete_user_removes_row_and_cascades` in `db/src/auth/users/tests/admin.rs`: a club-shared note, a review share link, a book request and a KOReader sync key are gone; a metadata override, a merge log row and a club suggestion remain with their user column NULL. The club handoff is already covered by `deleting_the_owners_account_hands_the_club_to_the_longest_member`.
- [x] 2.6 Run `just openapi-gen`, commit `openapi/openapi.json`, and verify the contract test passes and the route's docs list what deletion removes and keeps.

## 3. Web

- [x] 3.1 Add `deleteAccount` to `frontend-js/src/api/account.ts` and its handler to `frontend-js/src/testing/settingsHandlers.ts` (3.2's story exercises them).
- [x] 3.2 Add `DeleteAccountCard.tsx` with the profile in Settings, per the signed-off comp, with the Danger style. On `204` it clears the query cache and navigates to sign-in with the deleted-account parameter. Verify with a Settings story whose `play` covers the disabled button, cancel, wrong password, locked (wait from `Retry-After`), last admin and success.
- [x] 3.3 Teach `Login.tsx` to show the deleted-account notice from that parameter. Verify with a Login story asserting the notice.
- [x] 3.4 Add a Playwright flow under `ui_tests/playwright/tests/flows/` that registers a throwaway reader, deletes the account from Settings, sees the notice, and checks that signing in again fails. Verify with `just e2e-ci` on that spec.
- [x] 3.5 Add a `Delete your account` section with a stable anchor to `site/src/docs/settings.html`, covering web, iOS and Android, to serve as Play's deletion link. Verify with `just site-docs-check`.

## 4. iOS

- [x] 4.1 Extract `changeServer`'s local wipe into `AppState.wipeLocalData()` (token, offline store, downloads, pending count, filters, clubs, the player), and add `AuthService.deleteAccount(password:)` and `AppState.deleteAccount(password:)`, which on `204` calls it, keeps the server URL and never drains the outbox. Verify with `omnibusTests` cases for `APIClient.retryAfter` and `APIClient.httpFailure` (the `429` wait reaches `APIError.tooManyRequests` only from the delete route), and `DeleteAccountUITests` in `omnibusUITests`: a delete refused offline leaves the reader signed in, so the session survives, a delete answered with `204` (`--uitest-delete-account-succeeds`) lands on sign-in with the notice and the server kept and a relaunch finds no session, and Change server lands on Connect with no saved address. No `omnibusTests` case runs the wipe, because it reaches app-wide stores that Swift Testing suites share; the outbox, downloads and filters emptied, and the Home Screen and Spotlight cleared, are checked by an `ios-validate` tour on #3200.
- [x] 4.2 Add the Delete account row and confirmation sheet to `AccountView.swift` per the comp, with refusals inline (the `429` wait from `Retry-After`) and the deleted-account notice on the sign-in screen. Verify with an `omnibusUITests` case or an `ios-validate` tour screenshot attached to #3200, and `just ios-test`.

## 5. Android

- [x] 5.1 Add the delete call to `AuthRepository` and `DefaultAuthRepository.kt`. Verify with unit tests for `204` and each refusal.
- [x] 5.2 Add Delete account to `LibraryDetailScreen` with its confirm dialog, per the comp, calling the server of the library shown. Verify with a `LibraryDetailScreenTest` device test and a view-model unit test covering success, wrong password, locked and last admin, following `clients/android/docs/conventions/`.
- [x] 5.3 On `204`, remove an inactive library through `DefaultLibraryRemoval`. For the active library, clear its token and call `openRemoveActive`, with a flag that skips `removeActive()`'s pre-switch sync and a `PendingOpening` field that shows the deleted-account notice after the restart. Verify with `SwitchingViewModelRemoveActiveTest` and `DefaultLibrarySwitchRemoveActiveTest` cases for the three Android scenarios (inactive, active with another left, only library), and that the other library's token, downloads and queued writes are untouched.

## 6. Close out

- [ ] 6.1 Fold the chosen comps into Account & Admin and move any new parts into DS · Components (omnibus-figma skill: Folding shipped work in, then Components on approval). Verify the Feature Proposals page is set to `Shipped`.
- [ ] 6.2 Check end to end on one server by hand: delete an account from each client in turn, and confirm the other clients signed in as that reader drop to sign-in. Verify by recording the result on #3203.

## Workflow follow-up

- Archive the change once #3289, #3200 and #3296 have merged.
