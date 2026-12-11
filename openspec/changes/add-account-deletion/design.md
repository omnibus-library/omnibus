# Design

## Context

See proposal.md for why. What already exists:

- `db::auth::delete_user` (`db/src/auth/users.rs`) deletes the `users` row in one `BEGIN IMMEDIATE` transaction and refuses the last admin with `AuthError::LastAdmin`. Only the admin route `DELETE /api/users/{user_id}` calls it.
- `PRAGMA foreign_keys = ON` is set on every connection. Every table that references `users` either cascades (sessions, devices, Kobo devices, API tokens, progress, annotations, journal, reviews and `review_shares`, shelves, wishlist, book requests, club membership) or sets the reference to NULL (metadata overrides, merge log, `shelf_books.added_by_user_id`, physical copies, dedup and cleanup logs, club invitation inviter, club books and suggestions). Trigger `clubs_owner_deleted` hands an owned club to its earliest-joined member, or deletes it when there's no other member, and `clubs_deleted_unshare_notes` makes notes shared only with that club private again. The data requirements in the spec already hold today, so the work is the endpoint and the clients.
- `change_password_handler` (`server/src/auth/handlers.rs`) is the closest model. It answers a wrong password with `403` (because clients read `401` as a dead session) and refuses token and Basic principals.
- The per-IP auth limiter covers only the paths in `auth_prefixes` in `server/src/main.rs`. The per-account lockout lives in `db::auth::verify_login` (`db/src/auth/login.rs`), and `change_password` doesn't use it.

## Goals / Non-Goals

**Goals:**
- One endpoint that every client calls, with refusals clients can show as they come.
- No schema change, since the cascade already does the deletion.

**Non-Goals:**
- Confirming password-less accounts. There are none until OIDC sign-in (#2329), which will need a different confirmation.
- Soft delete, restore, data export, or notifying admins.
- Hiding Register on servers with registration turned off (a separate ticket).

## Decisions

**Path `DELETE /api/auth/account`, not `/api/account`.** The per-IP limiter is a layer on the auth router, matched by path prefix. Putting the route there means a one-line addition to `auth_prefixes`, instead of a second limiter layer on the REST router. The `/api/account/*` profile routes stay unthrottled, which is right for them.

**A wrong password is `403`, deliberately unlike sign-in's `401`.** A signed-in client reads `401` as an ended session and signs out, which would turn a typo into a sign-out. `change_password_handler` makes the same choice.

**Confirm the password through `verify_login`, not `verify_password`.** `verify_login(username, password)` already counts failures toward the lockout and stays timing-equal. It answers `InvalidCredentials` for a wrong password, even on a locked account, and `AccountLocked` only when the password is right. Reusing it gives the endpoint sign-in's exact lockout behaviour without new code. The handler maps `InvalidCredentials` to `403` (not sign-in's `401`, for the reason `change_password_handler` gives) and `AccountLocked` through `auth_error_to_response` to `429` with `Retry-After`. The alternative was adding lockout bookkeeping to `verify_password`, which would also change how password changes behave, and that's out of scope.

**Check the guards before the password.** Impersonation (`AuthUser.impersonator_id`) and a token or Basic caller (`AuthUser.session_kind`) are refused with `403` before the password is checked, so neither one counts toward the reader's lockout.

**Last admin stays in `delete_user`.** The `LastAdmin` check runs inside the delete transaction, so two admins deleting themselves at the same moment can't leave the server with no admin. The handler maps it to `409`.

**Request body in `shared/`.** `DeleteAccountRequest { password }`, following the wire-type rule in `.claude/rules/13-openapi.md`. A `DELETE` with a JSON body is valid HTTP and all three clients' HTTP stacks send one. The alternative, a `POST /api/auth/account/delete`, reads worse and gains nothing.

**The response clears the cookie.** The `users` row cascade already deletes every session. The handler also sends the same expired `Set-Cookie` that logout sends, so the browser drops the cookie right away instead of waiting for its next request to be refused.

**Client clean-up reuses each client's existing wipe:**
- **iOS:** `AppState` gets `deleteAccount(password:)`. On `204` it runs the local half of `changeServer` (`OfflineStore.shared.resetForServerChange()`, `DownloadManager.shared.forgetAll()`, `LibraryFilterStore.shared.clear()`, `MyClubs.shared.reset()`, widget and Spotlight refresh) but keeps the server URL. It must not run `signOut()`, because that drains the outbox first, and the spec says queued writes are discarded.
- **Android:** the action sits beside Remove library on `LibraryDetailScreen` and calls the server of the library that screen shows, so it works from any library and touches no other. For an inactive library, on `204` it runs Remove library's own teardown through `DefaultLibraryRemoval` (token, library rows, downloads). `remove` refuses the active library in-process, so for the active one the app clears its token right away (nothing else can call with it), switches to another library through `LibrariesRepository.setActive` and the existing switching route, and removes the dead library from the new process, where it is no longer active. With no other library, it clears the token and library rows and lands on add-library. Rejected: making `remove` handle the active library in-process, which is the case that check exists to stop.
- **Web:** a `DeleteAccountCard` in `frontend-js/src/pages/Settings/`, after `SessionsCard`. It uses the Danger button style from DESIGN.md. On `204` it clears the query cache and navigates to the sign-in page with a notice.

**Placement and copy are for the comps.** The spec fixes the content: what is removed, what stays, can't be undone, password, disabled button. The Figma comps (omnibus-figma skill) decide the layout for each client before any client code starts.

## Risks / Trade-offs

- [The response is lost after the server commits the delete] → Every client's next request gets `401` and goes through its normal signed-out flow. Local data then stays until the next sign-in's account-switch wipe, and that's acceptable.
- [A stolen unlocked device can delete the account] → The password is required and checked through the lockout.
- [Readers lose shared content other people valued, like club notes and reviews] → That's the decision. The confirmation names it, so nobody is surprised.
- [Kobo and KOReader devices keep books they already synced] → Those files are on hardware the server doesn't control. Kobo sync stops because its device rows go with the account, and KOReader sync stops because its credential check fails. The spec doesn't promise anything about the device itself.
- [Failed delete attempts share the per-IP auth budget with sign-in] → Intended: guessing through this endpoint costs the same budget as guessing through sign-in.

## Migration Plan

No migration. The server ships first, then each client ships its option, and a client that is older than the server simply doesn't offer it. Rolling back means reverting the PRs. Deleted accounts can't be restored, and the confirmation says so.
