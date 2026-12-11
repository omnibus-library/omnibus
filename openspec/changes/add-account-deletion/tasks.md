# Tasks

## 1. Designs

- [ ] 1.1 Build the Delete account comps on a new `Delete Account` page in Feature Proposals (omnibus-figma skill): the settings entry and the confirmation for web 1440, iOS and Android, plus the wrong-password, last-admin and signed-out-notice states. Verify by linking the chosen frames on #3289, #3200 and omnibus-library/omnibus-android#446 and getting the user's sign-off there.

## 2. Server endpoint

- [ ] 2.1 Add `DeleteAccountRequest { password }` to `shared/` and verify a serde round-trip test in `shared/` passes.
- [ ] 2.2 Add `delete_account_handler` for `DELETE /api/auth/account` in `server/src/auth/handlers.rs`, registered in `auth_routes()` with `#[utoipa::path]`. Refuse impersonation and token or Basic callers first, then check the password with `verify_login`, then call `db::auth::delete_user`, then clear the cookie the way logout does. Verify with integration tests in `server/src/auth/handlers/tests/` named for each scenario: `delete_account_deletes_user_and_clears_cookie_when_password_correct`, `delete_account_returns_403_and_keeps_user_when_password_wrong`, `delete_account_returns_401_when_unauthenticated`, `delete_account_returns_403_when_impersonating`, `delete_account_returns_403_for_api_token_caller`, `delete_account_returns_409_for_last_admin`, `delete_account_deletes_admin_when_another_admin_exists`, and `delete_account_returns_429_when_account_locked`.
- [ ] 2.3 Add `/api/auth/account` to `auth_prefixes` in `server/src/main.rs`, and verify with a `server/src/rate_limit/tests.rs` case that the path is throttled once the auth limit is exceeded.
- [ ] 2.4 Verify the data effects with tests: other sessions and API tokens get `401`, a club-shared note and a review share link are gone, an owned club passes to the earliest member, and a metadata override survives without attribution. Use `server/src/auth/handlers/tests/` against `sqlite::memory:`.
- [ ] 2.5 Run `just openapi-gen`, commit `openapi/openapi.json`, and verify the contract test passes and the route's docs list what deletion removes and keeps.

## 3. Web

- [ ] 3.1 Add `deleteAccount` to `frontend-js/src/api/account.ts` and its handler to `frontend-js/src/testing/settingsHandlers.ts`. Verify with a vitest unit test for the request shape.
- [ ] 3.2 Add `DeleteAccountCard.tsx` after `SessionsCard` in `Settings.tsx`, built to the signed-off comp with the Danger style. On `204` it clears the query cache and lands on sign-in with the deleted-account notice. Verify with a `Settings.security.stories.tsx` story whose `play` covers the disabled button, cancel, wrong password, last admin and success.
- [ ] 3.3 Add a Playwright flow under `ui_tests/playwright/tests/flows/` that registers a throwaway reader, deletes the account from Settings, and checks that signing in again fails. Verify with `just e2e-ci` on that spec.
- [ ] 3.4 Add a `Delete your account` section with a stable anchor to `site/src/docs/settings.html`, covering web, iOS and Android, to serve as Play's deletion link. Verify with `just site-docs-check`.

## 4. iOS

- [ ] 4.1 Add `AuthService.deleteAccount(password:)` and `AppState.deleteAccount(password:)`. On `204` it runs `changeServer`'s local wipe but keeps the server URL and never drains the outbox. Verify with `omnibusTests` cases for success (outbox, downloads and filters emptied, phase `.needsLogin`) and for each refusal (nothing wiped, still signed in).
- [ ] 4.2 Add the Delete account row and confirmation sheet to `AccountView.swift` per the comp, with the server's message inline and the deleted-account notice on the sign-in screen. Verify with an `omnibusUITests` case or an `ios-validate` tour screenshot attached to #3200, and `just ios-test`.

## 5. Android

- [ ] 5.1 Add the delete call to `AuthRepository` and `DefaultAuthRepository.kt`. Verify with unit tests for `204` and each refusal.
- [ ] 5.2 Add Delete account beside Remove library on `LibraryDetailScreen` with its confirm dialog, per the comp, calling the server of the library shown. Verify with a `LibraryDetailScreenTest` device test and a view-model unit test covering success, wrong password and last admin, following `clients/android/docs/conventions/`.
- [ ] 5.3 On `204`, remove an inactive library through `DefaultLibraryRemoval`. For the active library, clear its token, switch to another library with `setActive` and the switching route, and remove the dead one from the new process, or land on add-library when none is left. Verify with tests for the three Android scenarios (inactive, active with another left, only library) and that the other library's token, downloads and queued writes are untouched.

## 6. Close out

- [ ] 6.1 Fold the chosen comps into Account & Admin and move any new parts into DS · Components (omnibus-figma skill: Folding shipped work in, then Components on approval). Verify the Feature Proposals page is set to `Shipped`.
- [ ] 6.2 Check end to end on one server: delete an account from each client in turn, and confirm the other clients signed in as that reader drop to sign-in. Verify by recording the result on #3203.

## Workflow follow-up

- Archive the change once #3289, #3200 and omnibus-library/omnibus-android#446 have merged.
