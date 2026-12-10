/**
 * The book map, on a book's Highlights tab and a club's Notes tab: the chapter columns, the column each
 * highlight sits in, whether they draw as dots or bars, and which chapters start open. Other readers' notes
 * ride beside the counted highlights in `notes`, outside every count. A shared spine document's span splits
 * evenly; the minimum visible column width is CSS, since a percentage floor can't promise a pixel at 390px.
 */
import type {
  ChapterList,
  Highlight,
  HighlightColor,
  Progress,
} from "../../api";
import { HIGHLIGHT_COLORS } from "../../components/ColorChips/ColorChips";
import { count } from "../../format";
import { pdfAnchorPage } from "./highlightAnchors";
import { sortHighlights } from "./highlightList";
import {
  type Chapter,
  cfiSpineOrdinal,
  chapterIndexForCfi,
  chapterNow,
  chapterSegments,
  lastIndexWhere,
  newestPercent,
  notAfter,
  steps,
} from "./readout";

/** The map draws dots until a column holds more highlights than this, then bars. */
export const DOT_LIMIT = 12;
/** Under this many highlights in a book, every chapter that has some starts open. */
export const OPEN_ALL_BELOW = 30;
/** The pages in one column of a PDF without an outline. */
export const PAGES_PER_RANGE = 25;

/** The book's columns, every fallback already turned into chapter entries. */
export type BookStructure = {
  format: "epub" | "pdf";
  chapters: readonly Chapter[];
};

/** A map needs at least this many columns; fewer is a single-document book. */
const MIN_COLUMNS = 2;

const entry = ({
  title,
  spineIndex,
  spineCount,
}: {
  title: string;
  spineIndex: number;
  spineCount: number;
}): Chapter => ({
  title,
  percent: (spineIndex / spineCount) * 100,
  spineIndex,
  anchorPath: null,
});

/**
 * A table of contents in reading order: by spine document, then by place inside it, else as listed.
 * A book may list an entry out of order, such as a Contents page kept at the back of the file.
 */
function readingOrder(toc: readonly Chapter[]): Chapter[] {
  // An entry with no readable anchor opens its document, as `chapterIndexForCfi` reads it.
  const anchor = (c: Chapter) =>
    (c.anchorPath ? steps(c.anchorPath) : null) ?? [];
  const byAnchor = (a: number[], b: number[]) =>
    notAfter(a, b) ? (notAfter(b, a) ? 0 : -1) : 1;
  // `sort` is stable, so entries tied on both keep their listed order.
  return [...toc].sort(
    (a, b) => a.spineIndex - b.spineIndex || byAnchor(anchor(a), anchor(b)),
  );
}

const sections = (count: number) =>
  Array.from({ length: count }, (_, i) =>
    entry({ title: `Section ${i + 1}`, spineIndex: i, spineCount: count }),
  );

function pageRanges(pageCount: number): Chapter[] {
  return Array.from(
    { length: Math.ceil(pageCount / PAGES_PER_RANGE) },
    (_, i) => {
      const first = i * PAGES_PER_RANGE;
      const last = Math.min(first + PAGES_PER_RANGE, pageCount);
      return entry({
        title: `Pages ${first + 1}–${last}`,
        spineIndex: first,
        spineCount: pageCount,
      });
    },
  );
}

/**
 * The columns for a book: the alignment's table of contents, else the chapters route's table of contents
 * or outline, else one section per spine document (EPUB) or 25-page ranges (PDF). Each needs two entries
 * to count. `null` for a book with no text or a single document, which gets no map.
 */
export function bookStructure({
  toc,
  list,
  hasEbook,
}: {
  /** `alignmentQuery`'s chapters: `null` without an EPUB, empty without a table of contents. */
  toc: readonly Chapter[] | null;
  list: ChapterList;
  hasEbook: boolean;
}): BookStructure | null {
  if (toc && toc.length >= MIN_COLUMNS)
    return { format: "epub", chapters: readingOrder(toc) };
  if (!list.hasText) return null;
  // The server prefers the EPUB, so a book with one has the EPUB's list; an outline may arrive out of page order.
  const listed = [...list.chapters]
    .sort((a, b) => a.spineIndex - b.spineIndex)
    .map((c) =>
      entry({
        title: c.title,
        spineIndex: c.spineIndex,
        spineCount: list.spineCount,
      }),
    );
  const fallback = hasEbook
    ? sections(list.spineCount)
    : pageRanges(list.spineCount);
  const chapters = listed.length >= MIN_COLUMNS ? listed : fallback;
  if (chapters.length < MIN_COLUMNS) return null;
  return { format: hasEbook ? "epub" : "pdf", chapters };
}

export type MapColumn = {
  /** 0-based; the key for open state. */
  index: number;
  title: string;
  /** This column's share of the map; every column's weight sums to 100. */
  weight: number;
  /** The ones every count reads: the reader's own highlights, or every note on a club's tab. In book order. */
  highlights: Highlight[];
  /** Other readers' notes shown beside them, which no count or open rule reads. In book order. */
  notes: Highlight[];
};

export type BookMap = {
  columns: MapColumn[];
  marks: "dots" | "bars";
  /** Highlights with no readable place, in book order. */
  unplaced: Highlight[];
  /** A PDF-anchored highlight in a book whose map is the EPUB's, in book order. */
  pdfPages: Highlight[];
};

/** `chapterSegments`' weights, with entries opening in one spine document sharing its span evenly. */
function columnWeights(chapters: readonly Chapter[]): number[] {
  const own = chapterSegments(chapters, 100).map((s) => s.weight);
  const runs: number[][] = [];
  chapters.forEach((c, i) => {
    const weight = own[i] ?? 0;
    const run = runs.at(-1);
    if (run && chapters[i - 1]?.spineIndex === c.spineIndex) run.push(weight);
    else runs.push([weight]);
  });
  return runs.flatMap((run) => {
    const share = run.reduce((sum, w) => sum + w, 0) / run.length;
    return run.map(() => share);
  });
}

/** The column a note with no range sits in: the entry its chapter title names among those opening in its document, else by its percent. */
function placeByChapter(
  { spineIndex, chapterTitle, percentThroughBook }: Highlight,
  { format, chapters }: BookStructure,
): number | null {
  if (format === "epub" && spineIndex !== null) {
    const opening = chapters.flatMap((c, i) =>
      c.spineIndex === spineIndex ? [i] : [],
    );
    const named = opening.find((i) => chapters[i]?.title === chapterTitle);
    // A document no entry opens belongs to the entry before it, and one before the first entry to the first.
    return (
      named ??
      opening[0] ??
      Math.max(
        lastIndexWhere(chapters, (c) => c.spineIndex <= spineIndex),
        0,
      )
    );
  }
  if (percentThroughBook === null) return null;
  return Math.max(
    lastIndexWhere(chapters, (c) => c.percent <= percentThroughBook),
    0,
  );
}

/** The column a highlight sits in, `"pdfPages"` for a PDF anchor in an EPUB's map, `null` without a readable place. */
function placeIn(
  highlight: Highlight,
  structure: BookStructure,
): number | "pdfPages" | null {
  const { anchor } = highlight;
  const { format, chapters } = structure;
  if (anchor === null) return placeByChapter(highlight, structure);
  const page = pdfAnchorPage(anchor);
  if (format === "pdf") {
    if (page === null) return null;
    return Math.max(
      lastIndexWhere(chapters, (c) => c.spineIndex <= page),
      0,
    );
  }
  if (page !== null) return "pdfPages";
  if (cfiSpineOrdinal(anchor) === null) return null;
  return chapterIndexForCfi(chapters, anchor) ?? 0;
}

/** Puts each highlight in its column, or in unplaced or PDF pages, and picks the marks; `notes` join their columns uncounted. */
export function buildBookMap(
  highlights: readonly Highlight[],
  structure: BookStructure,
  notes: readonly Highlight[] = [],
): BookMap {
  const weights = columnWeights(structure.chapters);
  const columns = structure.chapters.map(
    (c, index): MapColumn => ({
      index,
      title: c.title.trim() || `Section ${c.spineIndex + 1}`,
      weight: weights[index] ?? 0,
      highlights: [],
      notes: [],
    }),
  );
  const unplaced: Highlight[] = [];
  const pdfPages: Highlight[] = [];
  const bucket = (place: number | "pdfPages" | null) => {
    if (place === "pdfPages") return pdfPages;
    return (
      (place === null ? undefined : columns[place]?.highlights) ?? unplaced
    );
  };
  for (const h of sortHighlights(highlights, "book")) {
    bucket(placeIn(h, structure)).push(h);
  }
  // Every shared note carries its place in the book, so each finds a column.
  for (const n of sortHighlights(notes, "book")) {
    const place = placeIn(n, structure);
    if (typeof place === "number") columns[place]?.notes.push(n);
  }
  const crowded = columns.some((c) => c.highlights.length > DOT_LIMIT);
  return { columns, marks: crowded ? "bars" : "dots", unplaced, pdfPages };
}

/** The columns with anything to list: a highlight, or another reader's note. */
const withHighlights = (map: BookMap) =>
  map.columns.filter((c) => c.highlights.length + c.notes.length > 0);

/**
 * The chapters that start open; `position` is the reader's 0-based column, or `null` when unknown.
 * Only `highlights` count toward the threshold and pick the one chapter past it.
 */
export function initialOpenChapters(
  map: BookMap,
  position: number | null,
): Set<number> {
  const filled = withHighlights(map);
  const counted = filled.filter((c) => c.highlights.length > 0);
  const total =
    counted.reduce((sum, c) => sum + c.highlights.length, 0) +
    map.unplaced.length +
    map.pdfPages.length;
  if (total < OPEN_ALL_BELOW) return new Set(filled.map((c) => c.index));
  const before =
    position === null
      ? -1
      : lastIndexWhere(counted, (c) => c.index <= position);
  const start = counted[before] ?? counted[0];
  return new Set(start ? [start.index] : []);
}

/** The rows to list: the one open chapter alone with the rest folded, else every chapter with highlights. */
export function chapterRows(
  map: BookMap,
  open: ReadonlySet<number>,
): { lead: MapColumn[]; folded: MapColumn[] } {
  const filled = withHighlights(map);
  const only =
    open.size === 1 ? filled.find((c) => open.has(c.index)) : undefined;
  if (!only) return { lead: filled, folded: [] };
  return { lead: [only], folded: filled.filter((c) => c !== only) };
}

export type ReaderMark = {
  /** 0-based: the column the reading position is in, else the one the newest percent falls in. */
  column: number;
  /** How far through that column the marker sits, 0 to 100. */
  fill: number;
  /** The whole-book percent, rounded for "You · N%". */
  percent: number;
};

/** Where the reader's marker sits on the map; `null` when no position has a percent. */
export function readerMark(
  { chapters }: BookStructure,
  progress: Progress,
): ReaderMark | null {
  const percent = newestPercent(progress);
  if (percent === null) return null;
  // A CFI places the reader only while reading is the position the percent came from.
  const now =
    progress.reading?.percent === percent
      ? chapterNow(chapters, progress.reading)
      : null;
  const column = now
    ? now.n - 1
    : Math.max(
        lastIndexWhere(chapters, (c) => c.percent <= percent),
        0,
      );
  return {
    column,
    fill: chapterSegments(chapters, percent)[column]?.fill ?? 0,
    percent: Math.round(percent),
  };
}

/** How many highlights each colour has, in the palette's order, without the colours with none. */
export function colorMix(
  highlights: readonly Highlight[],
): { color: HighlightColor; count: number }[] {
  return HIGHLIGHT_COLORS.map((color) => ({
    color,
    count: highlights.filter((h) => h.color === color).length,
  })).filter(({ count }) => count > 0);
}

/** Up to this many columns each is numbered where its number fits; past it only the first and last are. */
const NUMBER_EVERY_COLUMN_UP_TO = 12;
/** How much of the map, in percent, each digit of a column's number needs under it. */
const WEIGHT_PER_DIGIT = 4;

/** The columns that carry their 1-based number under them; the first and last always do. */
export function numberedColumns(weights: readonly number[]): Set<number> {
  const everyColumn = weights.length <= NUMBER_EVERY_COLUMN_UP_TO;
  return new Set(
    weights.flatMap((weight, index) => {
      const fits = weight >= String(index + 1).length * WEIGHT_PER_DIGIT;
      const edge = index === 0 || index === weights.length - 1;
      return edge || (everyColumn && fits) ? [index] : [];
    }),
  );
}

/** What the lists hold, which every count names: highlights on a book's page, notes on a club's tab. */
export type Noun = "highlight" | "note";

/** What a column or a row is called to a screen reader: its title and how many highlights (or notes) it holds. */
export const chapterLabel = (
  title: string,
  highlights: number,
  noun: Noun = "highlight",
) => `${title}, ${count(highlights, noun)}`;

/** The distinct authors of a column's highlights and notes that `authors` names, in the order they come. */
export function columnAuthors<P extends { id: number }>(
  column: MapColumn,
  authors: ReadonlyMap<number, P>,
): P[] {
  const seen = new Map<number, P>();
  for (const h of [...column.highlights, ...column.notes]) {
    const author = authors.get(h.id);
    if (author && !seen.has(author.id)) seen.set(author.id, author);
  }
  return [...seen.values()];
}
