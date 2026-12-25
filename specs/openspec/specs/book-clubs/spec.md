# book-clubs Specification

## Purpose

Lets a small group of readers on one Omnibus server form a club: who is in it, who can find it, who runs it, and how an admin turns the whole feature on or off.

## Requirements

### Requirement: Any user can create a club
Any signed-in user SHALL be able to create a club with a name, an optional description, and a visibility of open or private, and becomes its owner and first member. Binds: REST API, web, iOS.

#### Scenario: Creating a private club
- **WHEN** a user creates a club named "Sunday Readers" with visibility private
- **THEN** the club exists with that user as owner and sole member
- **AND** the club appears in that user's list of clubs

#### Scenario: A club without a name is refused
- **WHEN** a user creates a club with an empty or whitespace-only name
- **THEN** the request is rejected with a validation error and no club is created

### Requirement: A club's image is its current book's cover
A club SHALL have no uploaded image; clients SHALL show the current book's cover as the club's image, and a neutral placeholder when it has no current book. Binds: web, iOS.

#### Scenario: Club with no current book
- **WHEN** a club has no current book
- **THEN** clients show the placeholder image for it

### Requirement: Open clubs can be browsed and joined
Any signed-in user SHALL be able to list open clubs they are not in and join one directly. Private clubs SHALL NOT appear in this list. Binds: REST API, web, iOS.

#### Scenario: Joining an open club
- **WHEN** a user joins an open club from the browse list
- **THEN** they become a member without needing an invitation

#### Scenario: Private clubs stay hidden from browsing
- **WHEN** a user who is neither a member nor invited lists browsable clubs
- **THEN** no private club is in the list

### Requirement: A private club is invisible to outsiders
A private club and everything in it SHALL be readable only by its members, users with a pending invitation to it, and server admins. Any other user SHALL get the same not-found response as for a club that does not exist. Binds: REST API, MCP.

#### Scenario: An outsider requests a private club
- **WHEN** a user who is not a member, not invited, and not an admin requests a private club by id
- **THEN** the response is not found, indistinguishable from a missing club

#### Scenario: An invitee previews a private club
- **WHEN** a user with a pending invitation requests the club
- **THEN** they see its name, description, owner and members, but not its notes

### Requirement: Members invite users, who accept or decline
Any member SHALL be able to invite another user on the server. An invitation SHALL NOT make anyone a member until they accept it; they MAY decline it, which removes it. Binds: REST API, web, iOS.

#### Scenario: Accepting an invitation
- **WHEN** an invited user accepts the invitation
- **THEN** they become a member and the invitation is gone

#### Scenario: Declining an invitation
- **WHEN** an invited user declines
- **THEN** the invitation is removed and they are not a member

#### Scenario: Inviting someone already in the club
- **WHEN** a member invites a user who is already a member or already invited
- **THEN** the request is rejected and no duplicate invitation exists

### Requirement: Pending invitations are listed for the invitee
A user's pending invitations SHALL be listed with the club's name, who invited them, and accept and decline actions, at the top of the Clubs page on web and iOS. Binds: REST API, web, iOS.

#### Scenario: Invitation awaits on the Clubs page
- **WHEN** a user with a pending invitation opens Clubs
- **THEN** the invitation is shown above their clubs with accept and decline

### Requirement: One owner runs the club
Each club SHALL have exactly one owner. Only the owner or a server admin SHALL edit the club's name, description and visibility, remove members, and delete the club. The owner SHALL be able to hand ownership to another member. Binds: REST API, web, iOS.

#### Scenario: A member tries to remove another member
- **WHEN** a member who is not the owner or an admin removes another member
- **THEN** the request is forbidden and membership is unchanged

#### Scenario: Handing over ownership
- **WHEN** the owner hands ownership to another member
- **THEN** that member becomes the owner and the former owner remains a member

#### Scenario: An admin moderates a club they are not in
- **WHEN** a server admin removes a member from a club they do not belong to
- **THEN** the member is removed

### Requirement: Leaving a club keeps what the member wrote
A member SHALL be able to leave a club; a removed or departed member SHALL lose access to the club, while their suggestions and the notes they shared with the club remain, shown under their name. Deleting an account is not leaving: the account-deletion capability removes a deleted account's notes and keeps its suggestions unattributed. The owner SHALL NOT leave until they hand ownership on or delete the club. Binds: REST API, web, iOS.

#### Scenario: A member leaves
- **WHEN** a member leaves a club
- **THEN** they can no longer read it, and the notes they shared with it still show under their name to remaining members

#### Scenario: The owner tries to leave
- **WHEN** the owner leaves without handing ownership on
- **THEN** the request is rejected with a message saying to hand ownership on or delete the club

### Requirement: Deleting a club removes it entirely
Deleting a club SHALL remove the club, its memberships, invitations, books and up-next list. Highlights shared with that club and no other SHALL return to only their author; highlights shared with other clubs too SHALL stay shared with those. None are deleted. Clients SHALL ask for confirmation first. Binds: REST API, web, iOS.

#### Scenario: Club deleted with shared notes
- **WHEN** the owner deletes a club where a member shared highlights with it
- **THEN** the club is gone and those highlights remain, visible only to their author

### Requirement: An admin switch turns clubs on or off
A server setting SHALL turn clubs on or off, on by default, changeable only by admins. While off, every club route SHALL answer that the feature is unavailable, clients SHALL hide the Clubs navigation item on the web and the Clubs row under You on iOS, club-shared notes SHALL be hidden, and no club data SHALL be deleted. Binds: REST API, web, iOS, MCP.

#### Scenario: Turning clubs off and on again
- **WHEN** an admin turns clubs off and later back on
- **THEN** while off, clubs are hidden everywhere, and once on, every club and note is as it was

#### Scenario: A non-admin changes the switch
- **WHEN** a user who is not an admin tries to change the setting
- **THEN** the request is forbidden

### Requirement: Clubs are online-only on every client
Clients SHALL NOT cache club data for offline use. When the server cannot be reached, the club screens SHALL show an offline state promptly rather than waiting out a request timeout. Binds: web, iOS.

#### Scenario: Opening Clubs with the server unreachable
- **WHEN** a user opens Clubs on iOS while the app already knows the server is unreachable
- **THEN** the offline state is shown at once, without a request timeout

### Requirement: The assistant can list and read the user's clubs
The MCP tools SHALL list the signed-in user's clubs and pending invitations and read a club's details and members, with exactly the visibility the user has in the apps. Binds: MCP.

#### Scenario: Assistant lists clubs
- **WHEN** the assistant lists clubs for a user
- **THEN** it returns the clubs that user belongs to and none of the private clubs they cannot see

### Requirement: The assistant can act as a member for the user
The MCP tools SHALL let the assistant, on the signed-in user's behalf, join an open club, leave a club, and accept or decline the user's invitations, under the same rules as the apps. They SHALL NOT create, edit or delete clubs, invite users, remove members, hand over ownership, or change the admin switch. Binds: MCP.

#### Scenario: Assistant accepts an invitation
- **WHEN** the assistant accepts a pending invitation for the user
- **THEN** the user becomes a member, exactly as if they had accepted in the app

#### Scenario: Assistant tries an owner action
- **WHEN** the assistant is asked to remove a member from a club the user owns
- **THEN** no tool can do it, and the user is pointed to the app
