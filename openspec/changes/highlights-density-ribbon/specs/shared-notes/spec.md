# Spec Delta

## MODIFIED Requirements

### Requirement: The club's Notes tab maps the club's notes
The club page's Notes tab SHALL open with the Book Map's ribbon of the book. The ribbon SHALL draw the unlocked notes in their colours and the pin "You · N%" at the reader's place. Its loupe SHALL show the members' avatars on a chapter, up to three, then "+N". The ribbon SHALL jump like the Book Map's at every width, with no separate "Jump to chapter" control. Locked notes SHALL never appear on the ribbon or in the loupe. Binds: web, iOS.

#### Scenario: Notes ahead stay off the map
- **WHEN** three of the club's notes lie past the member's place
- **THEN** the ribbon, the loupe and the chapter rows show none of them, and one line at the list's foot reads "3 notes ahead of you"

### Requirement: The club's notes filter by colour and search like the Book Map
The tab SHALL offer the Book Map's one-tap colour filters and its search over passages, notes or both. Matches SHALL be marked, tinted on the ribbon with each chapter's count in the loupe, and summed up in one line. Binds: web, iOS.

#### Scenario: Searching a club's notes
- **WHEN** a member searches "fire" and it matches four notes in two chapters
- **THEN** only those two chapters show, open, the ribbon tints their matching slices and greys the rest, and one line reads "4 matches in 2 chapters"
