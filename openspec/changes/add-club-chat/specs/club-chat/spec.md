# Spec Delta

## Purpose

Builds on `add-book-clubs`. Gives each club one running conversation, in the shape of a Slack channel, where members talk, reply in threads, and see what happens in the club as it happens.

## ADDED Requirements

### Requirement: Each club has one chat across all its books
A club SHALL have exactly one chat that spans every book it reads. Only members and server admins SHALL read or post in it. Binds: REST API, web, iOS.

#### Scenario: A new book does not start a new chat
- **WHEN** a club finishes one book and starts another
- **THEN** the chat continues, with the earlier messages still above

#### Scenario: An invitee tries to read the chat
- **WHEN** a user with only a pending invitation requests the chat
- **THEN** the request is refused

### Requirement: The chat reads newest at the bottom and pages backward
Clients SHALL show the chat with the newest message at the bottom, and SHALL load older messages as the reader scrolls up. The API SHALL page messages backward from a given message. Binds: REST API, web, iOS.

#### Scenario: Scrolling up loads history
- **WHEN** a member scrolls to the top of the loaded messages
- **THEN** the next older page of messages loads above them

### Requirement: Messages are formatted text
A message SHALL carry Markdown text, rendered the way reviews are, with no images. A message with no visible text SHALL be refused. Binds: REST API, web, iOS.

#### Scenario: Posting an empty message
- **WHEN** a member posts a message with only whitespace
- **THEN** it is rejected and nothing is posted

### Requirement: Messages can open a thread of replies
Any top-level message, including a poll, SHALL be able to collect replies in a thread one level deep; a reply SHALL NOT itself have replies. The chat SHALL show the thread's reply count under its message, and opening it SHALL show the thread in a side panel on web and a pushed screen on iOS. Binds: REST API, web, iOS.

#### Scenario: Replying in a thread
- **WHEN** a member replies to a message
- **THEN** the reply appears in that message's thread and the reply count under the message goes up by one

#### Scenario: Replying to a reply
- **WHEN** a request tries to reply to a reply
- **THEN** it is rejected

### Requirement: A message can be marked as a spoiler
A message or reply SHALL carry an optional spoiler flag. Clients SHALL blur a flagged message's text until the reader taps or clicks to show it. Binds: REST API, web, iOS.

#### Scenario: Reading a spoiler-flagged message
- **WHEN** a member views a message flagged as a spoiler
- **THEN** its text is blurred until they choose to show it

### Requirement: Authors edit and delete their own messages
An author SHALL be able to edit or delete their own messages and replies; an edited message SHALL show that it was edited. The owner and server admins SHALL be able to delete anyone's message, but not edit it. A deleted message that has replies SHALL leave a placeholder so its thread still reads; one with no replies SHALL disappear. Binds: REST API, web, iOS.

#### Scenario: Editing a message
- **WHEN** an author edits their message
- **THEN** every member sees the new text marked as edited

#### Scenario: Deleting a message that has replies
- **WHEN** a message with replies is deleted
- **THEN** it shows as a deleted placeholder and its replies remain

#### Scenario: A member edits someone else's message
- **WHEN** a member edits a message they did not write
- **THEN** the request is forbidden

### Requirement: Club happenings appear as event lines
The chat SHALL show a small event line, not a message, when a book is started, a book is finished, a member joins, a member leaves or is removed, ownership is handed over, or the club is renamed. Event lines SHALL NOT have threads. Binds: REST API, web, iOS.

#### Scenario: Starting a book posts an event
- **WHEN** the owner starts a book
- **THEN** the chat shows a line naming who started which book, marking where the new book begins

#### Scenario: Renaming the club posts an event
- **WHEN** the owner renames the club
- **THEN** the chat shows a line with the old and new names

### Requirement: New chat activity arrives live
While a member has a club's chat open, new messages, replies, edits, deletions, event lines and poll changes in that club SHALL reach their client without a reload, over a server-sent event stream that uses the same sign-in as the REST API. A client that reconnects SHALL catch up on anything it missed. Binds: REST API, web, iOS.

#### Scenario: Another member posts
- **WHEN** one member posts while another has the chat open
- **THEN** the message appears for the second member without a reload

#### Scenario: Reconnecting after a dropped stream
- **WHEN** a client's stream drops and reconnects
- **THEN** it receives every message posted while it was disconnected, with none shown twice

#### Scenario: A removed member's stream
- **WHEN** a member is removed while their stream is open
- **THEN** their stream receives nothing further from the club

### Requirement: The chat has no reactions, mentions or notifications
The chat SHALL NOT offer reactions, @mentions, unread counts, or notifications of any kind. Binds: web, iOS.

#### Scenario: A new message while the chat is closed
- **WHEN** a message is posted while a member is elsewhere in the app
- **THEN** nothing notifies or badges that member

### Requirement: Leaving a club keeps the member's messages
A member who leaves or is removed SHALL lose access to the chat, while their messages and replies remain under their name. Binds: REST API, web, iOS.

#### Scenario: A member leaves
- **WHEN** a member leaves a club
- **THEN** remaining members still see their earlier messages under their name

### Requirement: The chat goes with its club
Deleting a club SHALL delete its chat. While the clubs switch is off, the chat SHALL be unavailable and kept, and SHALL return unchanged when clubs are turned back on. Binds: REST API.

#### Scenario: Clubs turned off and on
- **WHEN** an admin turns clubs off and later back on
- **THEN** every message is as it was

### Requirement: The assistant reads the chat and can post for the user
The MCP tools SHALL read a club's chat and threads for the signed-in user. They SHALL let the assistant post a message or a thread reply on the user's behalf, only with explicit confirmation, and SHALL NOT edit or delete messages. Binds: MCP, REST API.

#### Scenario: Assistant reads a thread
- **WHEN** the assistant reads a message's thread in a club the user belongs to
- **THEN** it returns the replies the user would see

#### Scenario: Assistant gives a take on the book
- **WHEN** the user approves a message the assistant drafted about the club's book
- **THEN** it is posted in the club's chat as the user's message

#### Scenario: Posting without confirmation
- **WHEN** the assistant calls the post tool without confirmation
- **THEN** nothing is posted and the tool asks for the user's approval

### Requirement: A message the assistant posts is labelled
Every client SHALL show a message or reply the assistant posted, to everyone in the club, as written by the member's assistant. Binds: REST API, web, iOS, MCP.

#### Scenario: Reading an assistant's message
- **WHEN** a member reads a message another member's assistant posted
- **THEN** it shows that member as its author and is marked as written by their assistant
