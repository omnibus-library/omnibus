# account-deletion Specification

## Purpose

Lets a signed-in reader permanently delete their own account from any client, as the App Store and Google Play require of apps that create accounts. Covers the REST contract, what deletion removes and keeps, and how the web, iOS and Android clients offer it.

## Requirements

### Requirement: Readers can delete their own account
The REST API SHALL accept `DELETE /api/auth/account` from a signed-in reader, with their current password in the request body. When the password is correct, the server SHALL delete that reader's account immediately and permanently, and answer `204 No Content`. There SHALL be no grace period and no way to restore the account. Binds: REST API.

#### Scenario: Correct password deletes the account
- **WHEN** a signed-in reader sends `DELETE /api/auth/account` with their correct current password
- **THEN** the server answers `204 No Content`
- **AND** the account no longer exists, so signing in with that username and password fails

#### Scenario: Unauthenticated request
- **WHEN** a request without a valid session sends `DELETE /api/auth/account`
- **THEN** the server answers `401 Unauthorized` and deletes nothing

### Requirement: A wrong password deletes nothing
When the account is not locked and the password in the request does not match, the REST API SHALL answer `403 Forbidden` with a message saying the password is incorrect, and SHALL delete nothing. A wrong password SHALL NOT be answered `401`, because clients treat `401` as a session that has ended. Binds: REST API.

#### Scenario: Wrong password
- **WHEN** a signed-in reader whose account is not locked sends `DELETE /api/auth/account` with the wrong password
- **THEN** the server answers `403 Forbidden` with a message saying the password is incorrect
- **AND** the account, its data and its session are unchanged

### Requirement: Password attempts are rate limited and count toward the lockout
Password checks on `DELETE /api/auth/account` SHALL go through the same per-IP rate limit as sign-in, and each wrong password SHALL count toward the same per-account lockout as a failed sign-in. That way the endpoint can't be used to guess a password faster than sign-in allows. Binds: REST API.

#### Scenario: Per-IP limit exceeded
- **WHEN** one IP sends more `DELETE /api/auth/account` requests than the sign-in rate limit allows
- **THEN** the server answers `429 Too Many Requests` and deletes nothing

#### Scenario: Wrong deletes lock sign-in
- **WHEN** a signed-in reader sends enough wrong passwords to `DELETE /api/auth/account` to reach the lockout threshold
- **THEN** the account is locked, and sign-in with the correct password is refused as it is for any locked account

### Requirement: A locked account is told the truth
While the account is locked by failed password attempts, from sign-in or from this endpoint, the REST API SHALL answer every `DELETE /api/auth/account` with `429 Too Many Requests`, a `Retry-After` header and a message saying the account is locked after too many failed password attempts. It SHALL do so whatever password is sent, without checking or counting it, and SHALL delete nothing. Binds: REST API.

#### Scenario: Correct password while locked
- **WHEN** the reader's account is locked and they send `DELETE /api/auth/account` with the correct password, on any attempt inside the lock window
- **THEN** the server answers `429 Too Many Requests` with `Retry-After` and a message saying the account is locked, and deletes nothing

#### Scenario: Wrong password while locked
- **WHEN** the reader's account is locked and they send the wrong password
- **THEN** the server answers the same `429` with the same message, and the lock window does not move

### Requirement: Only the reader themselves can delete through this endpoint
The REST API SHALL refuse the request with `403 Forbidden` and a message when the session is an admin impersonating the reader. It SHALL do the same when the caller is authenticated by an API token or HTTP Basic credentials rather than a signed-in session. Admins keep `DELETE /api/users/{user_id}` for deleting other accounts. Binds: REST API.

#### Scenario: Admin impersonating the reader
- **WHEN** an admin impersonating a reader sends `DELETE /api/auth/account`, even with the reader's correct password
- **THEN** the server answers `403 Forbidden` with a message saying impersonation must end first, and deletes nothing

#### Scenario: API token or Basic caller
- **WHEN** a caller authenticated by an API token or HTTP Basic credentials sends `DELETE /api/auth/account`
- **THEN** the server answers `403 Forbidden` with a message saying to sign in with a password, and deletes nothing

### Requirement: The last admin can't delete their account
When the reader is the server's only admin, the REST API SHALL answer `409 Conflict` with the message "Cannot remove the last administrator", and SHALL delete nothing. Binds: REST API.

#### Scenario: Only admin tries to delete
- **WHEN** the server's only admin sends `DELETE /api/auth/account` with their correct password
- **THEN** the server answers `409 Conflict` with "Cannot remove the last administrator"
- **AND** the account and its data are unchanged

### Requirement: Deletion ends every way of signing in to the account
Deleting an account SHALL end all of its sessions on every device, revoke its API tokens, remove its Kobo devices and delete its KOReader sync keys. The response to the delete SHALL clear the caller's session cookie. Binds: REST API, Kobo, KOReader.

#### Scenario: Another signed-in device
- **WHEN** a reader deletes their account from one device while also signed in on another
- **THEN** the other device's next request is answered `401 Unauthorized`

#### Scenario: API token after deletion
- **WHEN** a client uses an API token that belonged to the deleted account
- **THEN** the server answers `401 Unauthorized`

#### Scenario: KOReader after deletion
- **WHEN** a KOReader device syncs with the deleted account's sync key
- **THEN** the server refuses it as bad credentials

### Requirement: Deletion removes everything personal to the reader
Deletion SHALL remove the reader's personal data: reading progress, sessions and stats, reading goals, bookmarks, annotations, shared notes and shared highlights, journal entries, reviews and their public share links, shelves including the wishlist, book requests, club memberships and invitations, avatar, and preferences. Notes and highlights the reader shared with others SHALL be removed too, not kept under a placeholder name. Binds: REST API.

#### Scenario: Shared note disappears for other readers
- **WHEN** a reader who shared a note with a club deletes their account
- **THEN** the club's other members no longer see that note

#### Scenario: Public review link stops working
- **WHEN** a reader who shared a review by public link deletes their account
- **THEN** the share link no longer serves the review

#### Scenario: Pending book request is removed
- **WHEN** a reader with a pending book request deletes their account
- **THEN** the request no longer appears to admins

### Requirement: Clubs outlive a deleted member
Deleting an account is not leaving a club: unlike a member who leaves or is removed, a deleted account's shared notes go (see the requirement above). Books it suggested to or started in a club stay, unattributed. A club it owned SHALL pass to the member who joined earliest; a club with no other members SHALL be deleted, and notes shared only with that club SHALL become private. Binds: REST API.

#### Scenario: Owned club with other members
- **WHEN** a reader who owns a club with other members deletes their account
- **THEN** the club still exists, and the member who joined earliest is its owner

#### Scenario: Owned club with no other members
- **WHEN** a reader who is the only member of a club they own deletes their account
- **THEN** the club no longer exists

#### Scenario: Suggestion survives its author
- **WHEN** a reader who suggested a book to a club deletes their account
- **THEN** the suggestion is still in the club, with no suggester shown

### Requirement: Library-wide changes the reader made are kept
Deletion SHALL keep the reader's changes to the shared library: metadata edits, merges, books added to other readers' shelves, physical copies they checked in, and duplicate and cleanup decisions. They stay unattributed, and the library is otherwise unchanged. Binds: REST API.

#### Scenario: Metadata edit survives
- **WHEN** a reader who edited a book's metadata deletes their account
- **THEN** the book still shows the edited metadata to every other reader

#### Scenario: Merged books stay merged
- **WHEN** a reader who merged two books deletes their account
- **THEN** the merged book stays merged

### Requirement: Self-deletion is always available
Self-deletion SHALL be available to every account with a password, on every server, whatever its settings. There SHALL be no admin setting that turns it off, including turning registration off. Binds: REST API.

#### Scenario: Registration turned off
- **WHEN** an admin has turned self-registration off and a reader sends `DELETE /api/auth/account` with their correct password
- **THEN** the account is deleted

### Requirement: Clients offer Delete account in account settings
The web, iOS and Android clients SHALL each offer a Delete account option among the signed-in reader's own account settings, styled as a destructive action; exactly where is left to the designs. On web it sits with the reader's profile in Settings, on iOS on the Account screen, and on Android on the library's detail screen. Binds: web, iOS, Android.

#### Scenario: Reader finds the option
- **WHEN** a signed-in reader opens their account settings on web, iOS or Android
- **THEN** a destructive Delete account option is there

### Requirement: Clients confirm before deleting
Choosing Delete account SHALL open a confirmation before anything is sent. It SHALL list what is removed and what stays, say that this can't be undone, and ask for the current password. Its Delete account button SHALL stay disabled until a password is entered. Cancelling SHALL send nothing. Binds: web, iOS, Android.

#### Scenario: Confirmation content
- **WHEN** a reader chooses Delete account
- **THEN** the confirmation lists what is removed (reading progress and stats, highlights and notes including shared ones, journal and reviews including share links, shelves and wishlist, book requests, club memberships, with owned clubs passing to another member)
- **AND** it lists what stays (library edits, books, and books suggested to clubs)
- **AND** it says the deletion can't be undone

#### Scenario: Button waits for a password
- **WHEN** the password field is empty
- **THEN** the Delete account button is disabled

#### Scenario: Reader cancels
- **WHEN** the reader dismisses the confirmation
- **THEN** no request is sent and nothing changes

### Requirement: Clients sign out and clear local data after deleting
After a `204` response, the client SHALL discard everything it stores locally for that account and return to the sign-in screen with a one-line notice that the account was deleted (Android lands where its own requirement says). Local data includes downloaded books, cached covers, the session token, filters and the offline outbox of writes waiting to sync. Queued offline writes SHALL be discarded, not sent. Binds: web, iOS, Android.

#### Scenario: Successful deletion on a phone
- **WHEN** an iOS or Android reader with downloaded books and queued offline writes deletes their account
- **THEN** the app shows the sign-in screen with a notice that the account was deleted
- **AND** no downloaded books, covers, queued writes or session token from that account remain on the device

#### Scenario: Successful deletion on the web
- **WHEN** a web reader deletes their account
- **THEN** the browser shows the sign-in page with a notice that the account was deleted

### Requirement: Android deletes the account of one library only
On Android, Delete account SHALL act on the library whose detail screen it was chosen from, whether or not that library is the active one. It SHALL delete only the account on that library's server, and only that library's local data. Every other library SHALL keep its account, its sign-in and its local data. Binds: Android.

#### Scenario: Deleting from an inactive library
- **WHEN** a reader with two libraries deletes their account from the detail screen of the inactive one
- **THEN** only that server's account is deleted and that library is removed from the app
- **AND** the active library is unchanged and still signed in

### Requirement: Android moves on from a deleted library
After deleting, Android SHALL remove that library from the app. If it was the active library, the app SHALL switch to another library and show the deleted-account notice there. If no other library remains, it SHALL show the sign-in screen with the notice. Binds: Android.

#### Scenario: Deleting from the active library with another library left
- **WHEN** a reader with two libraries deletes their account from the active library
- **THEN** only that server's account is deleted, and the app switches to the other library and shows the deleted-account notice
- **AND** the other library's account, downloads and queued writes are untouched

#### Scenario: Deleting from the only library
- **WHEN** a reader with one library deletes their account
- **THEN** the app shows the sign-in screen with the deleted-account notice

### Requirement: Clients show refusals inline and keep the reader signed in
When the server refuses the deletion, the client SHALL show why inside the confirmation and keep the reader signed in, with nothing deleted locally: the server's message for a wrong password, the last admin or impersonation, and for a `429` a message saying to try again, with the wait taken from `Retry-After`. If the response is lost after the server has deleted the account, the client SHALL let the next `401` take it through its normal signed-out flow. Binds: web, iOS, Android.

#### Scenario: Wrong password in the app
- **WHEN** the reader enters the wrong password and confirms
- **THEN** the confirmation stays open and shows that the password is incorrect
- **AND** the reader is still signed in, and nothing is removed locally

#### Scenario: Locked account in the app
- **WHEN** the server answers `429` with `Retry-After: 600`
- **THEN** the confirmation says the account is locked and to try again in 10 minutes

#### Scenario: Last admin in the app
- **WHEN** the server's only admin confirms Delete account
- **THEN** the confirmation shows "Cannot remove the last administrator"

#### Scenario: Response lost after the server deleted the account
- **WHEN** the delete request reaches the server but its response never arrives
- **THEN** the client's next request gets `401 Unauthorized` and the client goes through its normal signed-out flow
