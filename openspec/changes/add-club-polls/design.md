# Design

## Context

- Builds on `add-club-chat`: a poll is a `club_messages` row of kind `poll`, so it sits in the chat's order, takes a thread, and travels the same SSE stream.
- Book options use the same library-record rule as club books in `add-book-clubs` (`resolve_book_id_by_uuid`).

## Goals / Non-Goals

**Goals:**
- Polls that need no background job and stay correct across restarts.

**Non-Goals:**
- Anonymous polls, ranked choice, and acting on a book poll's result.

## Decisions

### Data model

`club_polls` (keyed by message: question, `multiple`, `closes_at`, `closed_at`, `closed_by`), `club_poll_options` (text label or `book_uuid`, ordered), `club_poll_votes` (option, user). The db layer refuses a poll that mixes text and book options.

*Alternative considered:* polls as their own table outside messages. Rejected because a poll must sit in the chat's order, take a thread, and travel the same live stream; making it a message kind gives all three for free.

### Poll end times need no job

A poll is closed when `closed_at` is set or `closes_at <= now`. Reads compute it, votes after `closes_at` are rejected, and clients render the closed state from `closes_at`. There's no background task to schedule, nothing to miss across restarts, and no event to push when the time passes.

### Votes ride the chat stream

Each vote and close stamps the poll message with the next `change_seq`, so open chats redraw the poll without a new stream type.

### The assistant votes and starts polls for the user

`vote_in_poll` and `start_club_poll` call the ordinary routes and refuse without `confirm: true`. A started poll carries `by_assistant` like any assistant-posted message; a vote is simply the user's vote.

### REST surface

`/api/clubs/{id}/polls` (create), `/api/clubs/{id}/polls/{poll}/votes` (set or withdraw), `/api/clubs/{id}/polls/{poll}/close`. Limits: 2–20 options.

## Risks / Trade-offs

- [Clock skew makes a poll look open on one client and closed on another] → The server's answer to a vote is authoritative; clients redraw from it.
- [A book poll implies the club will read the winner] → Copy on the closed poll says nothing changes; the owner starts books as before.

## Migration Plan

Additive migrations; nothing reads them until a poll is posted. Rollback is the clubs switch.
