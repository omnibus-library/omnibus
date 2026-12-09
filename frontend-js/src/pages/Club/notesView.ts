import type {
  AudienceChoice,
  ClubPerson,
  Highlight,
  HighlightColor,
  SharedNote,
} from "../../api";
import {
  type BookStructure,
  columnOf,
  mapColumns,
} from "../../components/BookMap/bookMap";

/** A note as the club page shows it: a member's, unlocked for you, or one of your own. */
export type ClubNote = {
  id: number;
  mine: boolean;
  author: ClubPerson;
  byAssistant: boolean;
  color: HighlightColor;
  text: string | null;
  note: string | null;
  noteHtml: string | null;
  spineIndex: number | null;
  chapterTitle: string | null;
  /** Where it ends in the book, in basis points; your own notes don't carry one. */
  positionBp: number | null;
  createdAt: number;
  /** Your own note's range, for Open in book. */
  anchor: string | null;
  /** Your own note's audience, for Who can see it. */
  audience: AudienceChoice | null;
};

/** Other members' unlocked notes, as the club page shows them. */
export const fromShared = (notes: readonly SharedNote[]): ClubNote[] =>
  notes.map((n) => ({
    id: n.id,
    mine: false,
    author: n.author,
    byAssistant: n.byAssistant,
    color: n.color,
    text: n.text,
    note: n.note,
    noteHtml: n.noteHtml,
    spineIndex: n.spineIndex,
    chapterTitle: n.chapterTitle,
    positionBp: n.positionBp,
    createdAt: n.createdAt,
    anchor: null,
    audience: null,
  }));

/** Your highlights shared with club `clubId`: the club's notes route leaves them out, so they come from your own list. */
export const ownClubNotes = (
  highlights: readonly Highlight[],
  clubId: number,
  me: ClubPerson,
): ClubNote[] =>
  highlights
    .filter(
      (h) => h.audience.audience === "club" && h.audience.clubId === clubId,
    )
    .map((h) => ({
      id: h.id,
      mine: true,
      author: me,
      byAssistant: h.byAssistant,
      color: h.color,
      text: h.text,
      note: h.note,
      noteHtml: h.noteHtml,
      spineIndex: h.spineIndex,
      chapterTitle: h.chapterTitle,
      positionBp: null,
      createdAt: h.createdAt,
      anchor: h.anchor,
      audience: h.audience,
    }));

/** A note's place, as its card's footer names it: the map column's `Ch. 3`, else the chapter title it carries. */
export function placeLabel(
  note: Pick<ClubNote, "anchor" | "spineIndex" | "chapterTitle">,
  structure: BookStructure,
): string | null {
  const column = columnOf(note, structure);
  const named = column === null ? undefined : mapColumns(structure)[column];
  return named?.short ?? note.chapterTitle;
}

/** The most recently made note, or null with none. */
export const latestNote = (notes: readonly ClubNote[]): ClubNote | null =>
  notes.reduce<ClubNote | null>(
    (newest, n) =>
      newest === null ||
      n.createdAt > newest.createdAt ||
      (n.createdAt === newest.createdAt && n.id > newest.id)
        ? n
        : newest,
    null,
  );

/** The distinct authors of some notes, in the order they first appear. */
export function authorsOf(notes: readonly ClubNote[]): ClubPerson[] {
  const seen = new Map<number, ClubPerson>();
  for (const n of notes)
    if (!seen.has(n.author.id)) seen.set(n.author.id, n.author);
  return [...seen.values()];
}
