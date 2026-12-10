import { queryOptions, skipToken } from "@tanstack/react-query";
import type { BookUuid, UserId } from "./core";
import { ok, send } from "./core";
import {
  getBookSharedNotes,
  getClubNotes,
  getPutHighlightAudienceUrl,
  getPutHighlightsAudienceUrl,
} from "./generated/omnibus";
import type {
  NoteAudience as NoteAudienceWire,
  SharedNotesOutput,
} from "./generated/schemas";

/** Who can see a highlight: only its author, some of the author's clubs, or every reader. */
export type NoteAudience = NoteAudienceWire;

/** An audience to give a highlight; `clubIds` names the clubs when `audience` is `club`, and is empty otherwise. */
export type AudienceChoice = {
  audience: NoteAudience;
  clubIds: readonly number[];
};

export const ONLY_ME: AudienceChoice = { audience: "private", clubIds: [] };
export const EVERYONE: AudienceChoice = { audience: "everyone", clubIds: [] };

/** One or more clubs as an audience choice, their ids kept sorted and once each. */
export const clubAudience = (...clubIds: number[]): AudienceChoice => ({
  audience: "club",
  clubIds: [...new Set(clubIds)].sort((a, b) => a - b),
});

/** Whether two choices name the same audience: for clubs, the same set of them. */
export const sameAudience = (a: AudienceChoice, b: AudienceChoice) =>
  a.audience === b.audience &&
  a.clubIds.length === b.clubIds.length &&
  a.clubIds.every((id) => b.clubIds.includes(id));

/** The wire body of an audience change, as `SetAudience` takes it; only a club audience names clubs. */
export const audienceBody = (choice: AudienceChoice) => ({
  audience: choice.audience,
  ...(choice.audience === "club" ? { club_ids: [...choice.clubIds] } : {}),
});

type SharedNoteWire = SharedNotesOutput["notes"][number];

/** Another reader's note, unlocked for you. */
export function toSharedNote(wire: SharedNoteWire) {
  return {
    id: wire.id,
    bookUuid: wire.book_uuid as BookUuid,
    author: {
      id: wire.author.user_id as UserId,
      name: wire.author.name,
      hasAvatar: wire.author.has_avatar,
    },
    byAssistant: wire.by_assistant,
    audience: wire.audience,
    /** The clubs it is shared with that you're in, by name; empty unless `audience` is `club`. */
    clubs: wire.clubs ?? [],
    color: wire.color,
    text: wire.text ?? null,
    note: wire.note ?? null,
    noteHtml: wire.note_html ?? null,
    spineIndex: wire.spine_index ?? null,
    chapterTitle: wire.chapter_title ?? null,
    positionBp: wire.book_position_bp,
    createdAt: wire.created_at,
  };
}

export type SharedNote = ReturnType<typeof toSharedNote>;

/** The notes you can read, and how many are still ahead of you. */
export type SharedNotes = { notes: SharedNote[]; lockedCount: number };

const toSharedNotes = (wire: SharedNotesOutput): SharedNotes => ({
  notes: wire.notes.map(toSharedNote),
  lockedCount: wire.locked_count,
});

/** Other members' notes shared with club `id` on its current book. */
export const clubNotesQuery = (id: number | null) =>
  queryOptions({
    queryKey: ["clubs", "club", id, "notes"],
    queryFn:
      id === null
        ? skipToken
        : async () => toSharedNotes(ok(await getClubNotes(id))),
  });

/** Other readers' notes on a book that you may see: shared with everyone, or with a club you're in. */
export const bookSharedNotesQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "shared-notes"],
    queryFn: async () =>
      toSharedNotes(ok(await getBookSharedNotes(encodeURIComponent(uuid)))),
  });

/** Gives one of your highlights an audience. A refusal is an `ApiError` whose message says why. */
export const setHighlightAudience = (id: number, choice: AudienceChoice) =>
  send(
    getPutHighlightAudienceUrl(String(id)),
    "PUT",
    audienceBody(choice),
  ).then(() => {});

/** Gives several of your highlights one audience; all or nothing. */
export const setHighlightsAudience = (ids: number[], choice: AudienceChoice) =>
  send(getPutHighlightsAudienceUrl(), "PUT", {
    highlight_ids: ids,
    ...audienceBody(choice),
  }).then(() => {});
