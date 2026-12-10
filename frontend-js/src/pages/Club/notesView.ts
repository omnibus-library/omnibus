import type {
  AudienceChoice,
  ClubPerson,
  Highlight,
  HighlightColor,
  SharedNote,
} from "../../api";
import { type Chapter, lastIndexWhere } from "../BookDetail/readout";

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
      (h) =>
        h.audience.audience === "club" && h.audience.clubIds.includes(clubId),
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

const last = Number.POSITIVE_INFINITY;

/** Book order: by spine document, then place within it, then when made; anything unplaced goes last. */
export const inBookOrder = (notes: readonly ClubNote[]): ClubNote[] =>
  [...notes].sort(
    (a, b) =>
      (a.spineIndex ?? last) - (b.spineIndex ?? last) ||
      (a.positionBp ?? last) - (b.positionBp ?? last) ||
      a.createdAt - b.createdAt ||
      a.id - b.id,
  );

/** The chapter a note sits in: its 1-based number and title from the table, else the title the note carries. */
export function chapterOf(
  note: Pick<ClubNote, "spineIndex" | "chapterTitle">,
  chapters: readonly Chapter[] | null,
): { key: string; ordinal: number | null; title: string | null } {
  const { spineIndex, chapterTitle } = note;
  if (chapters && spineIndex !== null) {
    // One spine document can hold several chapters; the note's own title tells them apart.
    const named = chapters.findIndex(
      (c) => c.spineIndex === spineIndex && c.title === chapterTitle,
    );
    const i =
      named >= 0
        ? named
        : lastIndexWhere(chapters, (c) => c.spineIndex <= spineIndex);
    const chapter = chapters[i];
    if (chapter)
      return { key: `ch-${i}`, ordinal: i + 1, title: chapter.title };
  }
  return {
    key: `t-${note.chapterTitle ?? ""}`,
    ordinal: null,
    title: note.chapterTitle,
  };
}

/** A note's place, as its card's footer names it: `Ch. 3`, else its chapter's title. */
export function placeLabel(
  note: Pick<ClubNote, "spineIndex" | "chapterTitle">,
  chapters: readonly Chapter[] | null,
): string | null {
  const { ordinal, title } = chapterOf(note, chapters);
  return ordinal !== null ? `Ch. ${ordinal}` : title;
}

export type NotePart = {
  key: string;
  ordinal: number | null;
  title: string | null;
  notes: ClubNote[];
};

/** Notes in book order, under the chapter each sits in. */
export function noteParts(
  notes: readonly ClubNote[],
  chapters: readonly Chapter[] | null,
): NotePart[] {
  const parts = new Map<string, NotePart>();
  for (const note of inBookOrder(notes)) {
    const { key, ordinal, title } = chapterOf(note, chapters);
    const part = parts.get(key) ?? { key, ordinal, title, notes: [] };
    part.notes.push(note);
    parts.set(key, part);
  }
  return [...parts.values()];
}

/** Whether a note's passage, note, chapter or author holds `query`, ignoring case; a blank query matches all. */
export function matchesNote(note: ClubNote, query: string): boolean {
  const q = query.trim().toLowerCase();
  if (!q) return true;
  return [note.text, note.note, note.chapterTitle, note.author.name].some(
    (field) => field?.toLowerCase().includes(q),
  );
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
