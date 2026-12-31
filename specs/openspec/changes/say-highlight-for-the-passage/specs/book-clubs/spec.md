# Spec Delta

## MODIFIED Requirements

### Requirement: A private club is invisible to outsiders
A private club and everything in it SHALL be readable only by its members, users with a pending invitation to it, and server admins. Any other user SHALL get the same not-found response as for a club that does not exist. Binds: REST API, MCP.

#### Scenario: An outsider requests a private club
- **WHEN** a user who is not a member, not invited, and not an admin requests a private club by id
- **THEN** the response is not found, indistinguishable from a missing club

#### Scenario: An invitee previews a private club
- **WHEN** a user with a pending invitation requests the club
- **THEN** they see its name, description, owner and members, but not its highlights

### Requirement: Leaving a club keeps what the member wrote
A member SHALL be able to leave a club; a removed or departed member SHALL lose access to the club, while their suggestions and the highlights they shared with the club remain, shown under their name. Deleting an account is not leaving: the account-deletion capability removes a deleted account's highlights and keeps its suggestions unattributed. The owner SHALL NOT leave until they hand ownership on or delete the club. Binds: REST API, web, iOS.

#### Scenario: A member leaves
- **WHEN** a member leaves a club
- **THEN** they can no longer read it, and the highlights they shared with it still show under their name to remaining members

#### Scenario: The owner tries to leave
- **WHEN** the owner leaves without handing ownership on
- **THEN** the request is rejected with a message saying to hand ownership on or delete the club

### Requirement: An admin switch turns clubs on or off
A server setting SHALL turn clubs on or off, on by default, changeable only by admins. While off, every club route SHALL answer that the feature is unavailable, clients SHALL hide the Clubs navigation item on the web and the Clubs row under You on iOS, club-shared highlights SHALL be hidden, and no club data SHALL be deleted. Binds: REST API, web, iOS, MCP.

#### Scenario: Turning clubs off and on again
- **WHEN** an admin turns clubs off and later back on
- **THEN** while off, clubs are hidden everywhere, and once on, every club and highlight is as it was

#### Scenario: A non-admin changes the switch
- **WHEN** a user who is not an admin tries to change the setting
- **THEN** the request is forbidden
