-- Book clubs: a small group of readers on one server. A club is `open` (listed
-- to everyone, joined directly) or `private` (seen only by members, invitees
-- and admins). Exactly one member owns it; `owner_user_id` is always also a
-- row in `club_members`, which `db::clubs` keeps true on every write.
CREATE TABLE clubs (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    name          TEXT    NOT NULL,
    description   TEXT    NOT NULL DEFAULT '',
    visibility    TEXT    NOT NULL DEFAULT 'private' CHECK (visibility IN ('open', 'private')),
    owner_user_id INTEGER NOT NULL REFERENCES users(id),
    created_at    INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    updated_at    INTEGER NOT NULL DEFAULT (strftime('%s','now'))
);

CREATE INDEX idx_clubs_owner ON clubs(owner_user_id);
CREATE INDEX idx_clubs_visibility ON clubs(visibility);

-- Who is in a club. Deleting the club or the reader removes the row.
CREATE TABLE club_members (
    club_id   INTEGER NOT NULL REFERENCES clubs(id) ON DELETE CASCADE,
    user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    joined_at INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    PRIMARY KEY (club_id, user_id)
);

-- The primary key leads on club_id; this serves "my clubs" and the user cascade.
CREATE INDEX idx_club_members_user ON club_members(user_id);

-- A pending invitation: accepting turns it into a membership, declining or
-- cancelling deletes it. One per (club, invitee). The inviter is kept for the
-- invitee's "Theo invited you" line and forgotten if their account goes.
CREATE TABLE club_invitations (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    club_id         INTEGER NOT NULL REFERENCES clubs(id) ON DELETE CASCADE,
    invitee_user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    inviter_user_id INTEGER REFERENCES users(id) ON DELETE SET NULL,
    created_at      INTEGER NOT NULL DEFAULT (strftime('%s','now')),
    UNIQUE (club_id, invitee_user_id)
);

CREATE INDEX idx_club_invitations_invitee ON club_invitations(invitee_user_id);

-- Deleting the owner's account must not take the club from everyone else: the
-- longest-standing other member inherits it, and a club with no one else in it
-- goes with its owner. Runs before the delete so the members are still there.
CREATE TRIGGER clubs_owner_deleted BEFORE DELETE ON users
BEGIN
    UPDATE clubs
    SET owner_user_id = (
            SELECT m.user_id FROM club_members m
            WHERE m.club_id = clubs.id AND m.user_id <> OLD.id
            ORDER BY m.joined_at, m.user_id
            LIMIT 1
        ),
        updated_at = strftime('%s','now')
    WHERE owner_user_id = OLD.id
      AND EXISTS (SELECT 1 FROM club_members m WHERE m.club_id = clubs.id AND m.user_id <> OLD.id);
    DELETE FROM clubs WHERE owner_user_id = OLD.id;
END;

-- The admin switch, on by default. A missing row also reads as on.
INSERT INTO settings (key, value) VALUES ('clubs_enabled', '1')
ON CONFLICT(key) DO NOTHING;
