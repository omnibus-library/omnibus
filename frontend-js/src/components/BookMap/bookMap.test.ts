import { describe, expect, it } from "vitest";
import type { Chapter } from "../../pages/BookDetail/readout";
import {
  bookStructure,
  type ColumnGroup,
  chapterRows,
  columnAtPercent,
  columnOf,
  DOT_LIMIT,
  groupByColumn,
  initialOpenChapters,
  type MapNote,
  MIN_WEIGHT,
  mapColumns,
  mapMode,
  UNPLACED,
} from "./bookMap";

const chapter = (
  title: string,
  percent: number,
  spineIndex: number,
  anchorPath: string | null = null,
): Chapter => ({ title, percent, spineIndex, anchorPath });

/** Five chapters, the third and fourth opening in one document. */
const CHAPTERS: Chapter[] = [
  chapter("Prologue", 5, 1),
  chapter("Arrival", 20, 2),
  chapter("The Halls", 40, 3),
  chapter("The Tides", 40, 3, "/4/20"),
  chapter("Departure", 80, 4),
];
const BOOK = bookStructure(CHAPTERS, 6);

const note = (over: Partial<MapNote>): MapNote => ({
  id: 1,
  color: "amber",
  text: "A passage.",
  note: null,
  noteHtml: null,
  spineIndex: null,
  chapterTitle: null,
  anchor: null,
  positionBp: null,
  createdAt: 100,
  ...over,
});

describe("bookStructure", () => {
  it("uses the table of contents, else sections, else nothing for one document", () => {
    expect(bookStructure(CHAPTERS, 6).kind).toBe("chapters");
    expect(bookStructure([], 12)).toEqual({ kind: "sections", count: 12 });
    expect(bookStructure(null, 1)).toEqual({ kind: "single" });
    expect(bookStructure([], null)).toEqual({ kind: "single" });
  });
});

describe("mapColumns", () => {
  it("sizes columns by share of the book, the first starting at 0", () => {
    const columns = mapColumns(BOOK);
    expect(columns.map((c) => c.name)).toEqual([
      "Chapter 1",
      "Chapter 2",
      "Chapter 3",
      "Chapter 4",
      "Chapter 5",
    ]);
    expect(columns[0]).toMatchObject({ start: 0, end: 20, weight: 20 });
    expect(columns[4]).toMatchObject({ start: 80, end: 100, weight: 20 });
  });

  it("splits a document two entries open in evenly between them", () => {
    const [, , halls, tides] = mapColumns(BOOK);
    expect(halls).toMatchObject({ start: 40, end: 60, weight: 20 });
    expect(tides).toMatchObject({ start: 60, end: 80, weight: 20 });
    expect(tides?.title).toBe("The Tides");
  });

  it("gives every column a minimum width", () => {
    const tight = bookStructure([chapter("A", 0, 0), chapter("B", 99.9, 1)], 2);
    expect(mapColumns(tight)[1]?.weight).toBe(MIN_WEIGHT);
  });

  it("draws equal Section N columns for an EPUB without a table of contents", () => {
    const columns = mapColumns(bookStructure([], 12));
    expect(columns).toHaveLength(12);
    expect(columns[0]?.name).toBe("Section 1");
    expect(columns[11]?.name).toBe("Section 12");
    expect(new Set(columns.map((c) => c.weight)).size).toBe(1);
  });

  it("draws no map for a single-document book", () => {
    expect(mapColumns(bookStructure(null, 1))).toEqual([]);
  });
});

describe("columnOf", () => {
  it("places your own note by its CFI, before the first entry in the first column", () => {
    expect(
      columnOf(note({ anchor: "epubcfi(/6/6!/4/2,/1:0,/1:9)" }), BOOK),
    ).toBe(1);
    expect(
      columnOf(note({ anchor: "epubcfi(/6/2!/4/2,/1:0,/1:9)" }), BOOK),
    ).toBe(0);
  });

  it("tells two entries in one document apart by the CFI's place", () => {
    expect(
      columnOf(note({ anchor: "epubcfi(/6/8!/4/4,/1:0,/1:9)" }), BOOK),
    ).toBe(2);
    expect(
      columnOf(note({ anchor: "epubcfi(/6/8!/4/22,/1:0,/1:9)" }), BOOK),
    ).toBe(3);
  });

  it("places another reader's note by its document and chapter title", () => {
    expect(
      columnOf(note({ spineIndex: 3, chapterTitle: "The Tides" }), BOOK),
    ).toBe(3);
    expect(
      columnOf(note({ spineIndex: 3, chapterTitle: "Unknown" }), BOOK),
    ).toBe(2);
    expect(columnOf(note({ spineIndex: 4, chapterTitle: null }), BOOK)).toBe(4);
    expect(columnOf(note({ spineIndex: 0 }), BOOK)).toBe(0);
  });

  it("leaves a note with no position unplaced", () => {
    expect(columnOf(note({}), BOOK)).toBeNull();
    expect(columnOf(note({ spineIndex: 3 }), { kind: "single" })).toBeNull();
  });

  it("places a note by its document among sections", () => {
    const sections = bookStructure([], 4);
    expect(columnOf(note({ spineIndex: 2 }), sections)).toBe(2);
    expect(
      columnOf(note({ anchor: "epubcfi(/6/4!/4,/1:0,/1:2)" }), sections),
    ).toBe(1);
  });
});

describe("groupByColumn", () => {
  it("groups notes under their columns with the unplaced last", () => {
    const groups = groupByColumn(
      [
        note({ id: 1, spineIndex: 4 }),
        note({ id: 2 }),
        note({ id: 3, spineIndex: 2 }),
        note({ id: 4, spineIndex: 4 }),
      ],
      BOOK,
    );
    expect(groups.map((g) => [g.key, g.notes.map((n) => n.id)])).toEqual([
      [1, [3]],
      [4, [1, 4]],
      [UNPLACED, [2]],
    ]);
  });
});

describe("mapMode", () => {
  it("draws dots at the limit and bars one past it", () => {
    expect(mapMode([3, DOT_LIMIT, 0])).toBe("dots");
    expect(mapMode([3, DOT_LIMIT + 1, 0])).toBe("bars");
    expect(mapMode([])).toBe("dots");
  });
});

describe("columnAtPercent", () => {
  it("finds the column holding a place, and none without one", () => {
    const columns = mapColumns(BOOK);
    expect(columnAtPercent(columns, 62)).toBe(3);
    expect(columnAtPercent(columns, 0)).toBe(0);
    expect(columnAtPercent(columns, null)).toBeNull();
  });
});

// `count` notes spread one per column over `columns`, then the rest in the last.
function spread(count: number, columns: number[]): ColumnGroup<number>[] {
  const groups = columns.map((key) => ({ key, notes: [0] }));
  const last = groups.at(-1);
  if (last) last.notes = Array(count - columns.length + 1).fill(0);
  return groups;
}

describe("initialOpenChapters", () => {
  it("opens every chapter under 30 notes", () => {
    expect([...initialOpenChapters(spread(29, [3, 9, 20]), 25)]).toEqual([
      3, 9, 20,
    ]);
  });

  it("opens the nearest chapter at or before the reader at 30 and 31 notes", () => {
    expect([...initialOpenChapters(spread(30, [3, 26, 30]), 27)]).toEqual([26]);
    expect([...initialOpenChapters(spread(31, [3, 26, 30]), 26)]).toEqual([26]);
  });

  it("opens the first chapter when the reader is before every note or has no place", () => {
    expect([...initialOpenChapters(spread(30, [3, 26]), 1)]).toEqual([3]);
    expect([...initialOpenChapters(spread(30, [3, 26]), null)]).toEqual([3]);
  });

  it("never picks the unplaced group while a chapter has notes", () => {
    expect([...initialOpenChapters(spread(40, [5, UNPLACED]), 9)]).toEqual([5]);
  });
});

describe("chapterRows", () => {
  const groups = Array.from({ length: 28 }, (_, i) => ({ key: i }));

  it("puts the open chapter first and folds the other 27 in book order", () => {
    const { rows, folded } = chapterRows(groups, new Set([27]));
    expect(rows.map((g) => g.key)).toEqual([27]);
    expect(folded).toHaveLength(27);
    expect(folded.map((g) => g.key)).toEqual([...Array(27).keys()]);
  });

  it("lists every chapter in book order when all are open", () => {
    const all = new Set(groups.map((g) => g.key));
    expect(chapterRows(groups, all)).toEqual({ rows: groups, folded: [] });
  });

  it("lists every chapter when the lead one has nothing shown", () => {
    expect(chapterRows(groups.slice(0, 3), new Set([9])).folded).toEqual([]);
  });
});
