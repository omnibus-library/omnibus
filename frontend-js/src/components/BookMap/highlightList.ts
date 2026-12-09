// Finding and ordering notes on the Book Map: the colour filter, search over what a reader
// sees (never a link's address or a hidden spoiler), and the five sorts. Pure, like `bookMap.ts`.
import type { HighlightColor } from "../../api";
import { plural } from "../../format";
import { HIGHLIGHT_COLORS } from "../ColorChips/ColorChips";
import type { MapNote } from "./bookMap";
import { cfiDocSteps, compareDocSteps } from "./cfiOrder";

/** What a search looks in. */
export type SearchScope = "both" | "passages" | "notes";

export const SCOPES: { key: SearchScope; label: string }[] = [
  { key: "both", label: "Passages & notes" },
  { key: "passages", label: "Passages" },
  { key: "notes", label: "Notes" },
];

export type SortKey = "book" | "newest" | "oldest" | "colour" | "notes";

export const SORTS: { key: SortKey; label: string }[] = [
  { key: "book", label: "Book order" },
  { key: "newest", label: "Newest first" },
  { key: "oldest", label: "Oldest first" },
  { key: "colour", label: "Colour" },
  { key: "notes", label: "With notes first" },
];

const rendered = new Map<string, string>();

/** A note's text as the reader sees it: the server's HTML without spoilers or link addresses, else the note as written. */
export function noteText(note: Pick<MapNote, "note" | "noteHtml">): string {
  if (note.noteHtml === null) return note.note ?? "";
  const known = rendered.get(note.noteHtml);
  if (known !== undefined) return known;
  const doc = new DOMParser().parseFromString(note.noteHtml, "text/html");
  for (const spoiler of doc.querySelectorAll(".spoiler")) spoiler.remove();
  const text = doc.body.textContent ?? "";
  rendered.set(note.noteHtml, text);
  return text;
}

/** Whether `query` appears, ignoring case, in the passage, the note, or either; a blank query matches. */
export function matchesQuery(
  note: Pick<MapNote, "text" | "note" | "noteHtml">,
  query: string,
  scope: SearchScope,
): boolean {
  const q = query.trim().toLowerCase();
  if (!q) return true;
  const inPassage =
    scope !== "notes" && (note.text ?? "").toLowerCase().includes(q);
  return (
    inPassage ||
    (scope !== "passages" && noteText(note).toLowerCase().includes(q))
  );
}

export type NoteFilters = {
  color: HighlightColor | null;
  query: string;
  scope: SearchScope;
};

/** The notes of the chosen colour that match the search. */
export function filterNotes<N extends MapNote>(
  notes: readonly N[],
  { color, query, scope }: NoteFilters,
): N[] {
  return notes.filter(
    (n) =>
      (color === null || n.color === color) && matchesQuery(n, query, scope),
  );
}

const LAST = Number.POSITIVE_INFINITY;

type Place =
  | { by: "position"; bp: number }
  | { by: "cfi"; steps: number[] }
  | { by: "none" };

const PLACE_RANK = { position: 0, cfi: 1, none: 2 } as const;

// One kind of place per note, so mixing kinds can't make the order loop.
function placeOf(n: MapNote): Place {
  const steps = n.anchor ? cfiDocSteps(n.anchor) : null;
  if (steps) return { by: "cfi", steps };
  return n.positionBp === null
    ? { by: "none" }
    : { by: "position", bp: n.positionBp };
}

// Within one document: by CFI or by basis points between notes of a kind; placed by position, then by CFI, then neither.
function withinDocument(a: MapNote, b: MapNote): number {
  const [pa, pb] = [placeOf(a), placeOf(b)];
  if (pa.by === "cfi" && pb.by === "cfi")
    return compareDocSteps(pa.steps, pb.steps);
  if (pa.by === "position" && pb.by === "position") return pa.bp - pb.bp;
  return PLACE_RANK[pa.by] - PLACE_RANK[pb.by];
}

/** Book order: by spine document, then place within it, then when made; unplaced notes last. */
export function compareBookOrder(a: MapNote, b: MapNote): number {
  return (
    (a.spineIndex ?? LAST) - (b.spineIndex ?? LAST) ||
    withinDocument(a, b) ||
    a.createdAt - b.createdAt ||
    a.id - b.id
  );
}

const colourRank = (c: HighlightColor) => HIGHLIGHT_COLORS.indexOf(c);

/** The notes in the chosen order; ties fall back to book order. */
export function sortNotes<N extends MapNote>(
  notes: readonly N[],
  sort: SortKey,
): N[] {
  const by: Record<SortKey, (a: N, b: N) => number> = {
    book: compareBookOrder,
    newest: (a, b) => b.createdAt - a.createdAt || b.id - a.id,
    oldest: (a, b) => a.createdAt - b.createdAt || a.id - b.id,
    colour: (a, b) =>
      colourRank(a.color) - colourRank(b.color) || compareBookOrder(a, b),
    notes: (a, b) =>
      Number(b.note !== null) - Number(a.note !== null) ||
      compareBookOrder(a, b),
  };
  return [...notes].sort(by[sort]);
}

/** The one line a search sums up in: "14 matches in 7 chapters". */
export function matchSummary(
  matches: number,
  chapters: number,
  unit = "chapter",
): string {
  return `${matches} match${matches === 1 ? "" : "es"} in ${chapters} ${unit}${plural(chapters)}`;
}
