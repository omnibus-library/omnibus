# Proposal

## Why

App Store guideline 5.1.1(v) and Google Play both require an app that creates accounts to let people delete their account from inside the app. The iOS and Android apps keep in-app registration, so they need a delete option. Today there is nothing for them to call: only an admin can delete an account, through `DELETE /api/users/{user_id}`.

## What Changes

- A new self-service REST endpoint, `DELETE /api/auth/account`. A signed-in reader confirms with their current password and their account is deleted at once, with no grace period and no undo.
- The endpoint goes through the same per-IP rate limit as sign-in, counts wrong passwords toward the same per-account lockout, tells a locked account the truth, refuses during an admin's impersonation, and refuses the server's last admin.
- Deleting an account removes everything personal to it, including content other readers could see (shared notes, shared highlights, reviews and their share links). Library-wide changes the reader made stay, with no one attributed.
- The web, iOS and Android clients each get a Delete account option in their account settings. It opens a confirmation that lists what is removed and what stays, and asks for the password. On success the client signs out and wipes everything it stored locally for that account.
- Self-delete is always available. There is no admin setting to turn it off, and no notification to admins.

## Capabilities

### New Capabilities
- `account-deletion`: a reader deleting their own account, covering the REST contract, what the deletion removes and keeps, and how every client offers it, confirms it and cleans up afterwards.

### Modified Capabilities

None. No existing spec covers accounts or authentication.

## Impact

- **REST API**: a new `DELETE /api/auth/account` route and request body in `shared/`, regenerated into `openapi/openapi.json`. The route is added to the auth rate-limit path list in `server/src/main.rs`.
- **db**: reuses `db::auth::delete_user`, and adds `confirm_password` beside `verify_login`, sharing its lockout bookkeeping. The existing foreign keys and the `clubs_owner_deleted` trigger already give the deletion behaviour this spec requires, so no migration is needed.
- **Web** (`frontend-js/`): a Delete account card with the profile in Settings, and a deleted-account notice on sign-in.
- **iOS** (`omnibus-ios/`): a Delete account row in `AccountView`, plus `AuthService.deleteAccount`.
- **Android** (`clients/android/`): Delete account on the library detail screen, reusing Remove library's active-library switch.
- **Store listings**: Play needs a web link for deletion requests. That will be a `Delete your account` section in `site/src/docs/settings.html`.
- **Other changes**: `add-book-clubs` gains a line in two requirements saying a deleted account's club notes go, unlike a member who leaves.
- **Out of scope**: hiding Register when a server has registration turned off (#3291), password-less accounts once OIDC sign-in exists (#2329), and admin notifications.
- Tracked by #3289 (server and web), #3200 (iOS) and #3296 (Android), under the App Store Release roadmap #3203.
