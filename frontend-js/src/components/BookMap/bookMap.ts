// The Book Map's shape of a book: one column per table-of-contents entry (or per section
// without one), which column each note sits in, dots or bars, and which chapters start open.
// Pure, so the club's Notes tab and the book page's Highlights tab draw the same map.
import type { HighlightColor } from "../../api";
import {
  type Chapter,
  cfiSpineOrdinal,
  chapterIndexForCfi,
  chapterSegments,
  lastIndexWhere,
} from "../../pages/BookDetail/readout";

/** A note or highlight as the map places it; your own carry a CFI, other readers' a position in basis points. */
export type MapNote = {
  id: number;
  color: HighlightColor;
  text: string | null;
  note: string | null;
  noteHtml: string | null;
  spineIndex: number | null;
  chapterTitle: string | null;
  anchor: string | null;
  positionBp: number | null;
  createdAt: number;
};

/** What the map is drawn from: the table of contents, equal sections, or nothing for a one-document book. */
export type BookStructure =
  | { kind: "chapters"; chapters: readonly Chapter[] }
  | { kind: "sections"; count: number }
  | { kind: "single" };

/** One column: its place in the book in percent, and its share of the map's width. */
export type MapColumn = {
  index: number;
  /** What a screen reader and the jump control call it: "Chapter 3", "Section 3". */
  name: string;
  /** The row's short number: "Ch. 3", "Section 3". */
  short: string;
  /** The table of contents' title, else the name. */
  title: string;
  start: number;
  end: number;
  weight: number;
};

/** Above this many notes in any one column, every column is a bar instead of dots. */
export const DOT_LIMIT = 8;
/** Below this many notes, every chapter starts open. */
export const OPEN_ALL_UNDER = 30;
/** The narrowest a column draws, in percent of the map, so a short chapter still shows. */
export const MIN_WEIGHT = 0.8;
/** The key of the group of notes that can't be placed, which sorts after every column. */
export const UNPLACED = Number.MAX_SAFE_INTEGER;

/** The structure to draw: the table of contents when there is one, else `spineCount` sections, else none. */
export function bookStructure(
  chapters: readonly Chapter[] | null,
  spineCount: number | null,
): BookStructure {
  if (chapters && chapters.length > 0) return { kind: "chapters", chapters };
  if (spineCount !== null && spineCount > 1)
    return { kind: "sections", count: spineCount };
  return { kind: "single" };
}

// Runs of entries opening in one spine document, as [first, last] indexes.
function documentRuns(chapters: readonly Chapter[]): [number, number][] {
  const runs: [number, number][] = [];
  chapters.forEach((c, i) => {
    const run = runs.at(-1);
    if (run && chapters[run[1]]?.spineIndex === c.spineIndex) run[1] = i;
    else runs.push([i, i]);
  });
  return runs;
}

/** The map's columns: chapter weights from the progress bar's segments, a shared document split evenly. */
export function mapColumns(structure: BookStructure): MapColumn[] {
  if (structure.kind === "single") return [];
  if (structure.kind === "sections") {
    const span = 100 / structure.count;
    return Array.from({ length: structure.count }, (_, i) => ({
      index: i,
      name: `Section ${i + 1}`,
      short: `Section ${i + 1}`,
      title: `Section ${i + 1}`,
      start: i * span,
      end: (i + 1) * span,
      weight: Math.max(span, MIN_WEIGHT),
    }));
  }
  const { chapters } = structure;
  const segments = chapterSegments(chapters, 100);
  const columns: MapColumn[] = [];
  let start = 0;
  for (const [first, last] of documentRuns(chapters)) {
    const span = segments
      .slice(first, last + 1)
      .reduce((sum, s) => sum + s.weight, 0);
    const share = span / (last - first + 1);
    for (let i = first; i <= last; i++) {
      columns.push({
        index: i,
        name: `Chapter ${i + 1}`,
        short: `Ch. ${i + 1}`,
        title: chapters[i]?.title ?? `Chapter ${i + 1}`,
        start,
        end: start + share,
        weight: Math.max(share, MIN_WEIGHT),
      });
      start += share;
    }
  }
  return columns;
}

// The entry for a note with no CFI: among entries opening in its document, the one it names.
function columnBySpine(
  chapters: readonly Chapter[],
  spineIndex: number,
  title: string | null,
): number {
  const same = chapters.flatMap((c, i) =>
    c.spineIndex === spineIndex ? [i] : [],
  );
  if (same.length > 0)
    return same.find((i) => chapters[i]?.title === title) ?? same[0] ?? 0;
  // A note before the first entry counts in the first column.
  return Math.max(
    lastIndexWhere(chapters, (c) => c.spineIndex <= spineIndex),
    0,
  );
}

/** The column a note sits in: by its CFI where it has one, else by its document and chapter title; `null` when it can't be placed. */
export function columnOf(
  note: Pick<MapNote, "anchor" | "spineIndex" | "chapterTitle">,
  structure: BookStructure,
): number | null {
  const ordinal = note.anchor ? cfiSpineOrdinal(note.anchor) : null;
  if (structure.kind === "single") return null;
  if (structure.kind === "sections") {
    const spine = ordinal !== null ? ordinal - 1 : note.spineIndex;
    return spine === null ? null : Math.min(spine, structure.count - 1);
  }
  const { chapters } = structure;
  if (note.anchor && ordinal !== null)
    return chapterIndexForCfi(chapters, note.anchor) ?? 0;
  if (note.spineIndex === null) return null;
  return columnBySpine(chapters, note.spineIndex, note.chapterTitle);
}

/** A column's notes, or the unplaced ones under `UNPLACED`. */
export type ColumnGroup<N> = { key: number; notes: N[] };

/** Notes under their columns, in column order with the unplaced last, each keeping the order given. */
export function groupByColumn<N extends MapNote>(
  notes: readonly N[],
  structure: BookStructure,
): ColumnGroup<N>[] {
  const groups = new Map<number, N[]>();
  for (const note of notes) {
    const key = columnOf(note, structure) ?? UNPLACED;
    groups.set(key, [...(groups.get(key) ?? []), note]);
  }
  return [...groups.entries()]
    .sort(([a], [b]) => a - b)
    .map(([key, list]) => ({ key, notes: list }));
}

/** Dots while no column holds more than `DOT_LIMIT` notes, else bars scaled to the busiest. */
export function mapMode(counts: readonly number[]): "dots" | "bars" {
  return Math.max(0, ...counts) > DOT_LIMIT ? "bars" : "dots";
}

/** The column holding `percent` of the book, or `null` without a place or columns. */
export function columnAtPercent(
  columns: readonly MapColumn[],
  percent: number | null,
): number | null {
  if (percent === null || columns.length === 0) return null;
  return Math.max(
    lastIndexWhere(columns, (c) => c.start <= percent),
    0,
  );
}

/** Every chapter under `OPEN_ALL_UNDER` notes; else the nearest with notes at or before the reader's column, else the first. */
export function initialOpenChapters(
  groups: readonly ColumnGroup<unknown>[],
  position: number | null,
): Set<number> {
  const total = groups.reduce((sum, g) => sum + g.notes.length, 0);
  if (total < OPEN_ALL_UNDER) return new Set(groups.map((g) => g.key));
  const placed = groups.filter((g) => g.key !== UNPLACED);
  const before =
    position === null
      ? undefined
      : placed.filter((g) => g.key <= position).at(-1);
  const pick = before ?? placed[0] ?? groups[0];
  return new Set(pick ? [pick.key] : []);
}

/** The rows to list: the lead chapters first, every other one folded into one row; all of them when nothing leads. */
export function chapterRows<G extends { key: number }>(
  groups: readonly G[],
  lead: ReadonlySet<number>,
): { rows: G[]; folded: G[] } {
  const rows = groups.filter((g) => lead.has(g.key));
  if (rows.length === 0 || rows.length === groups.length)
    return { rows: [...groups], folded: [] };
  return { rows, folded: groups.filter((g) => !lead.has(g.key)) };
}
