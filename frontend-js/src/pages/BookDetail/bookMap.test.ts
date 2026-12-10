import { describe, expect, it } from "vitest";
import type { ChapterList, Highlight, Position, Progress } from "../../api";
import {
  type BookMap,
  type BookStructure,
  bookStructure,
  buildBookMap,
  chapterRows,
  colorMix,
  DOT_LIMIT,
  initialOpenChapters,
  numberedColumns,
  readerMark,
} from "./bookMap";
import type { Chapter } from "./readout";

function toc(...entries: [title: string, spine: number, percent: number][]) {
  return entries.map(
    ([title, spineIndex, percent]): Chapter => ({
      title,
      percent,
      spineIndex,
      anchorPath: null,
    }),
  );
}

function aHighlight(overrides: Partial<Highlight> = {}): Highlight {
  return {
    id: 1,
    audience: { audience: "private", clubIds: [] },
    byAssistant: false,
    bookUuid: "book",
    color: "amber",
    text: null,
    note: null,
    noteHtml: null,
    anchor: null,
    createdAt: 0,
    spineIndex: null,
    chapterTitle: null,
    percentThroughBook: null,
    ...overrides,
  };
}

/** A highlight in spine document `spine`, `at` steps into it. */
function onSpine(id: number, spine: number, at = 2): Highlight {
  return aHighlight({
    id,
    spineIndex: spine,
    anchor: `epubcfi(/6/${(spine + 1) * 2}!/4/${at},/1:0,/1:5)`,
    createdAt: id,
  });
}

function onPage(id: number, page: number): Highlight {
  return aHighlight({ id, spineIndex: page, anchor: `pdf:${page}` });
}

const epub = (...entries: Parameters<typeof toc>): BookStructure => ({
  format: "epub",
  chapters: toc(...entries),
});

const outline = (...entries: Parameters<typeof toc>): BookStructure => ({
  format: "pdf",
  chapters: toc(...entries),
});

const noOutline = (spineCount: number): ChapterList => ({
  hasText: true,
  spineCount,
  chapters: [],
});

const ids = (list: Highlight[]) => list.map((h) => h.id);

/** An outline as the server may list it: the Index first, though it is the last page range. */
const unorderedOutline: ChapterList = {
  hasText: true,
  spineCount: 300,
  chapters: [
    { title: "Index", spineIndex: 290 },
    { title: "Chapter I", spineIndex: 10 },
    { title: "Chapter II", spineIndex: 100 },
  ],
};

function mapOfUnorderedOutline(highlights: Highlight[]): BookMap {
  const structure = bookStructure({
    toc: null,
    list: unorderedOutline,
    hasEbook: false,
  });
  if (!structure) throw new Error("the outline should give a structure");
  return buildBookMap(highlights, structure);
}

/** A 40-chapter map holding `counts[i]` highlights in chapter `i`, plus `unplaced` outside the columns. */
function aMap(counts: Record<number, number>, unplaced = 0): BookMap {
  const some = (n: number, base: number) =>
    Array.from({ length: n }, (_, k) => aHighlight({ id: base + k }));
  return {
    columns: Array.from({ length: 40 }, (_, index) => ({
      index,
      title: `Chapter ${index + 1}`,
      weight: 2.5,
      highlights: some(counts[index] ?? 0, index * 1000),
      notes: [],
    })),
    marks: "dots",
    unplaced: some(unplaced, 99_000),
    pdfPages: [],
  };
}

/** A table of contents listing Contents, the last spine document, between the front matter and Book One. */
const contentsListedEarly = toc(
  ["Dedication", 5, 0],
  ["Contents", 68, 99.5],
  ["Book One", 6, 1],
  ["Book Two", 29, 36.5],
);

describe("bookStructure", () => {
  it("orders an alignment entry listed out of reading order by its spine document", () => {
    const structure = bookStructure({
      toc: contentsListedEarly,
      list: noOutline(69),
      hasEbook: true,
    });

    expect(structure?.chapters.map((c) => c.title)).toEqual([
      "Dedication",
      "Book One",
      "Book Two",
      "Contents",
    ]);
  });

  it("orders entries sharing a spine document by their anchors, an unanchored one opening it", () => {
    const chapters: Chapter[] = [
      { title: "Late", percent: 30, spineIndex: 6, anchorPath: "/4/10" },
      { title: "Opening", percent: 10, spineIndex: 6, anchorPath: null },
      { title: "Early", percent: 20, spineIndex: 6, anchorPath: "/4/2" },
    ];

    const structure = bookStructure({
      toc: chapters,
      list: noOutline(9),
      hasEbook: true,
    });

    expect(structure?.chapters.map((c) => c.title)).toEqual([
      "Opening",
      "Early",
      "Late",
    ]);
  });

  it("uses the EPUB table of contents in a book with a PDF too", () => {
    const chapters = toc(["One", 0, 0], ["Two", 4, 50]);

    const structure = bookStructure({
      toc: chapters,
      list: noOutline(300),
      hasEbook: true,
    });

    expect(structure).toEqual({ format: "epub", chapters });
  });

  it("uses the chapters route's table of contents for an EPUB the alignment has none for", () => {
    const list: ChapterList = {
      hasText: true,
      spineCount: 10,
      chapters: [
        { title: "One", spineIndex: 0 },
        { title: "Two", spineIndex: 5 },
      ],
    };

    const structure = bookStructure({ toc: null, list, hasEbook: true });

    expect(structure?.format).toBe("epub");
    expect(structure?.chapters.map((c) => c.title)).toEqual(["One", "Two"]);
  });

  it("falls back to sections for an EPUB table of contents with one entry", () => {
    const structure = bookStructure({
      toc: toc(["Book", 0, 0]),
      list: noOutline(8),
      hasEbook: true,
    });

    expect(structure?.format).toBe("epub");
    expect(structure?.chapters).toHaveLength(8);
    expect(structure?.chapters[0]?.title).toBe("Section 1");
  });

  it("falls back to page ranges for a PDF outline with one entry", () => {
    const list: ChapterList = {
      hasText: true,
      spineCount: 300,
      chapters: [{ title: "Book", spineIndex: 0 }],
    };

    const structure = bookStructure({ toc: null, list, hasEbook: false });

    expect(structure?.format).toBe("pdf");
    expect(structure?.chapters).toHaveLength(12);
    expect(structure?.chapters[0]?.title).toBe("Pages 1–25");
  });

  it("orders a PDF outline by page", () => {
    const structure = bookStructure({
      toc: null,
      list: unorderedOutline,
      hasEbook: false,
    });

    expect(structure?.chapters.map((c) => c.title)).toEqual([
      "Chapter I",
      "Chapter II",
      "Index",
    ]);
  });

  it("falls back to one equal section per spine document", () => {
    const structure = bookStructure({
      toc: [],
      list: noOutline(12),
      hasEbook: true,
    });

    expect(structure?.format).toBe("epub");
    expect(structure?.chapters.map((c) => c.title)).toEqual([
      "Section 1",
      "Section 2",
      "Section 3",
      "Section 4",
      "Section 5",
      "Section 6",
      "Section 7",
      "Section 8",
      "Section 9",
      "Section 10",
      "Section 11",
      "Section 12",
    ]);
    expect(structure?.chapters.map((c) => c.spineIndex)).toEqual([
      0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11,
    ]);
    expect(structure?.chapters[6]?.percent).toBe(50);
    expect(structure?.chapters[11]?.percent).toBeCloseTo(91.67, 2);
  });

  it("uses a PDF's outline", () => {
    const list: ChapterList = {
      hasText: true,
      spineCount: 200,
      chapters: [
        { title: "Cover", spineIndex: 0 },
        { title: "Chapter I", spineIndex: 50 },
        { title: "Chapter II", spineIndex: 150 },
      ],
    };

    const structure = bookStructure({ toc: null, list, hasEbook: false });

    expect(structure).toEqual({
      format: "pdf",
      chapters: toc(
        ["Cover", 0, 0],
        ["Chapter I", 50, 25],
        ["Chapter II", 150, 75],
      ),
    });
  });

  it("falls back to 25-page ranges for a PDF without an outline", () => {
    const structure = bookStructure({
      toc: null,
      list: noOutline(210),
      hasEbook: false,
    });

    expect(structure?.format).toBe("pdf");
    expect(structure?.chapters).toHaveLength(9);
    expect(structure?.chapters[0]).toMatchObject({
      title: "Pages 1–25",
      spineIndex: 0,
    });
    expect(structure?.chapters[1]?.title).toBe("Pages 26–50");
    expect(structure?.chapters[8]).toMatchObject({
      title: "Pages 201–210",
      spineIndex: 200,
    });
  });

  it("returns null for a book without text", () => {
    const list: ChapterList = { hasText: false, spineCount: 0, chapters: [] };

    expect(bookStructure({ toc: null, list, hasEbook: false })).toBeNull();
  });

  it.each([
    ["a one-section EPUB", noOutline(1), true],
    ["a 20-page PDF without an outline", noOutline(20), false],
  ])("returns null for %s", (_condition, list, hasEbook) => {
    expect(bookStructure({ toc: [], list, hasEbook })).toBeNull();
  });
});

describe("buildBookMap", () => {
  it("places a highlight before the first entry in the first column", () => {
    const structure = epub(["A", 4, 0], ["B", 8, 50]);

    const map = buildBookMap([onSpine(1, 0)], structure);

    expect(ids(map.columns[0]?.highlights ?? [])).toEqual([1]);
    expect(map.unplaced).toEqual([]);
  });

  it("splits one spine document evenly between its two entries", () => {
    const structure = epub(
      ["A", 1, 0],
      ["B", 2, 40],
      ["C", 2, 40],
      ["D", 3, 80],
    );

    const map = buildBookMap([], structure);

    expect(map.columns.map((c) => c.weight)).toEqual([40, 20, 20, 20]);
  });

  it("titles an untitled entry by its section", () => {
    const structure = epub(["A", 0, 0], ["   ", 6, 50]);

    const map = buildBookMap([], structure);

    expect(map.columns.map((c) => c.title)).toEqual(["A", "Section 7"]);
  });

  it("keeps each column's highlights in book order", () => {
    const structure = epub(["A", 2, 0], ["B", 6, 50]);
    const later = onSpine(1, 2, 10);
    const earlier = onSpine(2, 2, 2);

    const map = buildBookMap([later, earlier], structure);

    expect(ids(map.columns[0]?.highlights ?? [])).toEqual([2, 1]);
  });

  it("lists a PDF highlight in an EPUB book under PDF pages", () => {
    const structure = epub(["A", 0, 0], ["B", 4, 50]);

    const map = buildBookMap([onPage(1, 3)], structure);

    expect(ids(map.pdfPages)).toEqual([1]);
    expect(map.columns.flatMap((c) => c.highlights)).toEqual([]);
  });

  it.each([
    ["a highlight with no anchor", aHighlight({ id: 1 })],
    [
      "a highlight with an unreadable anchor",
      aHighlight({ id: 1, anchor: "chapter 4, paragraph 2" }),
    ],
  ])("lists %s under unplaced", (_condition, highlight) => {
    const map = buildBookMap([highlight], epub(["A", 0, 0], ["B", 4, 50]));

    expect(ids(map.unplaced)).toEqual([1]);
    expect(map.columns.flatMap((c) => c.highlights)).toEqual([]);
  });

  it("places a PDF highlight in the outline entry covering its page", () => {
    const structure = outline(
      ["Cover", 0, 0],
      ["Chapter I", 5, 25],
      ["Chapter II", 9, 50],
    );

    const map = buildBookMap([onPage(1, 7), onPage(2, 9)], structure);

    expect(ids(map.columns[1]?.highlights ?? [])).toEqual([1]);
    expect(ids(map.columns[2]?.highlights ?? [])).toEqual([2]);
  });

  it("places a highlight in the last entry of an outline the server listed out of page order", () => {
    const map = mapOfUnorderedOutline([onPage(1, 295)]);

    expect(map.columns.find((c) => c.highlights.length > 0)?.title).toBe(
      "Index",
    );
  });

  it("gives every column of an outline listed out of page order a share of the map", () => {
    const map = mapOfUnorderedOutline([]);

    expect(map.columns.every((c) => c.weight > 0)).toBe(true);
  });

  it("places a PDF highlight before the first outline entry in the first column", () => {
    const structure = outline(["Chapter I", 5, 25], ["Chapter II", 9, 50]);

    const map = buildBookMap([onPage(1, 2)], structure);

    expect(ids(map.columns[0]?.highlights ?? [])).toEqual([1]);
  });

  it("lists an EPUB anchor under unplaced in a PDF's map", () => {
    const structure = outline(["Chapter I", 0, 0], ["Chapter II", 9, 50]);

    const map = buildBookMap([onSpine(1, 3)], structure);

    expect(ids(map.unplaced)).toEqual([1]);
  });

  describe("marks", () => {
    const structure = epub(["A", 0, 0], ["B", 4, 50]);
    const crowd = (n: number) =>
      Array.from({ length: n }, (_, i) => onSpine(i + 1, 0));

    it("draws dots at the limit", () => {
      const map = buildBookMap(crowd(DOT_LIMIT), structure);

      expect(map.marks).toBe("dots");
    });

    it("draws bars one past the limit", () => {
      const map = buildBookMap(crowd(DOT_LIMIT + 1), structure);

      expect(map.marks).toBe("bars");
    });

    it("does not count unplaced highlights toward the limit", () => {
      const unplaced = Array.from({ length: DOT_LIMIT + 5 }, (_, i) =>
        aHighlight({ id: i + 1 }),
      );

      const map = buildBookMap(unplaced, structure);

      expect(map.marks).toBe("dots");
    });
  });
});

describe("buildBookMap with other readers' notes", () => {
  /** Another reader's note, as `sharedNoteAsHighlight` gives one: no range, its document, title and percent. */
  const theirs = (
    id: number,
    spineIndex: number | null,
    chapterTitle: string | null,
    percent: number,
  ) =>
    aHighlight({
      id,
      spineIndex,
      chapterTitle,
      percentThroughBook: percent,
    });

  it("places a note by the entry its chapter title names among those opening in its document", () => {
    const structure = epub(["One", 0, 0], ["Two", 2, 40], ["Three", 2, 40]);

    const map = buildBookMap([], structure, [
      theirs(1, 2, "Three", 45),
      theirs(2, 2, "Two", 41),
    ]);

    expect(map.columns.map((c) => ids(c.notes))).toEqual([[], [2], [1]]);
  });

  it("places a note in a document no entry opens in the entry before it", () => {
    const structure = epub(["One", 0, 0], ["Two", 4, 50]);

    const map = buildBookMap([], structure, [theirs(1, 2, null, 30)]);

    expect(ids(map.columns[0]?.notes ?? [])).toEqual([1]);
  });

  it("places a note with no document by its percent", () => {
    const structure = epub(["One", 0, 0], ["Two", 4, 50]);

    const map = buildBookMap([], structure, [theirs(1, null, null, 62)]);

    expect(ids(map.columns[1]?.notes ?? [])).toEqual([1]);
  });

  it("keeps notes out of the highlights, the marks and the threshold", () => {
    const structure = epub(["One", 0, 0], ["Two", 2, 50]);
    const many = Array.from({ length: 40 }, (_, i) =>
      theirs(100 + i, 2, "Two", 60),
    );

    const map = buildBookMap([onSpine(1, 0)], structure, many);

    expect(map.columns[1]?.highlights).toEqual([]);
    expect(map.columns[1]?.notes).toHaveLength(40);
    expect(map.marks).toBe("dots");
    // One highlight is under the threshold, so every chapter with anything in it opens, the notes' too.
    expect(initialOpenChapters(map, null)).toEqual(new Set([0, 1]));
  });

  it("picks the open chapter past the threshold from the highlights alone", () => {
    const structure = epub(["One", 0, 0], ["Two", 2, 40], ["Three", 4, 80]);
    const thirty = Array.from({ length: 30 }, (_, i) => onSpine(i + 1, 0));

    const map = buildBookMap(thirty, structure, [theirs(99, 2, "Two", 50)]);

    expect(initialOpenChapters(map, 2)).toEqual(new Set([0]));
    expect(chapterRows(map, new Set([0]))).toMatchObject({
      lead: [{ index: 0 }],
      folded: [{ index: 1 }],
    });
  });
});

describe("initialOpenChapters", () => {
  // The reader is in chapter 28, column 27; highlights sit in chapters 27 and 29.
  const reader = 27;

  it("opens every chapter with highlights at 29", () => {
    const map = aMap({ 26: 15, 28: 14 });

    expect(initialOpenChapters(map, reader)).toEqual(new Set([26, 28]));
  });

  it.each([30, 31])(
    "opens only the nearest highlighted chapter before the reader at %i",
    (total) => {
      const map = aMap({ 26: 15, 28: total - 15 });

      expect(initialOpenChapters(map, reader)).toEqual(new Set([26]));
    },
  );

  it("opens the first highlighted chapter when every highlight is after the reader", () => {
    const map = aMap({ 30: 20, 35: 15 });

    expect(initialOpenChapters(map, reader)).toEqual(new Set([30]));
  });

  it("opens the first highlighted chapter when the position is unknown", () => {
    const map = aMap({ 26: 15, 28: 15 });

    expect(initialOpenChapters(map, null)).toEqual(new Set([26]));
  });

  it("counts unplaced highlights toward the threshold", () => {
    const map = aMap({ 26: 10, 28: 10 }, 10);

    expect(initialOpenChapters(map, reader)).toEqual(new Set([26]));
  });

  it("opens nothing when no chapter has highlights", () => {
    expect(initialOpenChapters(aMap({}, 40), reader)).toEqual(new Set());
  });
});

describe("chapterRows", () => {
  const indexes = (columns: { index: number }[]) => columns.map((c) => c.index);

  it("leads with the open chapter and folds the rest in book order", () => {
    const counts = Object.fromEntries(
      Array.from({ length: 28 }, (_, i) => [i, 2]),
    );

    const rows = chapterRows(aMap(counts), new Set([27]));

    expect(indexes(rows.lead)).toEqual([27]);
    expect(indexes(rows.folded)).toEqual([
      0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20,
      21, 22, 23, 24, 25, 26,
    ]);
  });

  it("lists every chapter when the open one has nothing shown", () => {
    const map = aMap({ 2: 3, 5: 3 });

    const rows = chapterRows(map, new Set([9]));

    expect(indexes(rows.lead)).toEqual([2, 5]);
    expect(rows.folded).toEqual([]);
  });

  it("lists every chapter in book order when all are open", () => {
    const map = aMap({ 2: 3, 5: 3, 9: 3 });

    const rows = chapterRows(map, new Set([2, 5, 9]));

    expect(indexes(rows.lead)).toEqual([2, 5, 9]);
    expect(rows.folded).toEqual([]);
  });
});

describe("readerMark", () => {
  const spread = epub(
    ["One", 0, 0],
    ["Two", 1, 25],
    ["Three", 2, 50],
    ["Four", 3, 75],
  );

  const at = (overrides: Partial<Position>): Position => ({
    cfi: null,
    percent: null,
    derivedCfi: null,
    audioSeconds: null,
    updatedAt: 1,
    ...overrides,
  });

  it("puts the marker in the chapter the reading position's CFI is in", () => {
    const progress: Progress = {
      reading: at({ cfi: "epubcfi(/6/6!/4/2)", percent: 62.5 }),
      listening: null,
    };

    expect(readerMark(spread, progress)).toEqual({
      column: 2,
      fill: 50,
      percent: 63,
    });
  });

  it("puts the marker at the reader's percent when an entry is listed out of reading order", () => {
    const structure = bookStructure({
      toc: contentsListedEarly,
      list: noOutline(69),
      hasEbook: true,
    });
    if (!structure) throw new Error("expected a structure");
    const progress: Progress = {
      reading: at({ cfi: "epubcfi(/6/32!/4/2)", percent: 12 }),
      listening: null,
    };

    expect(buildBookMap([], structure).columns.map((c) => c.weight)).toEqual([
      1, 35.5, 63, 0.5,
    ]);
    expect(readerMark(structure, progress)).toEqual({
      column: 1,
      fill: (11 / 35.5) * 100,
      percent: 12,
    });
  });

  it("puts the marker in the column a listening percent falls in when nothing was read", () => {
    const progress: Progress = {
      reading: null,
      listening: at({ percent: 40, audioSeconds: 900 }),
    };

    expect(readerMark(spread, progress)).toEqual({
      column: 1,
      fill: 60,
      percent: 40,
    });
  });

  it.each([
    ["no position at all", { reading: null, listening: null }],
    ["a position without a percent", { reading: at({}), listening: null }],
  ])("gives no marker for %s", (_condition, progress: Progress) => {
    expect(readerMark(spread, progress)).toBeNull();
  });

  it.each([
    ["after", 90, { column: 3, fill: 60 }],
    ["before", 10, { column: 0, fill: 40 }],
  ])(
    "places the marker by a newer listening percent %s the reading CFI's chapter",
    (_condition, percent, place) => {
      const progress: Progress = {
        reading: at({ cfi: "epubcfi(/6/6!/4/2)", percent: 55, updatedAt: 1 }),
        listening: at({ percent, audioSeconds: 10, updatedAt: 2 }),
      };

      expect(readerMark(spread, progress)).toEqual({ ...place, percent });
    },
  );

  it("places the marker by the reading CFI when reading is the newer position", () => {
    const progress: Progress = {
      reading: at({ cfi: "epubcfi(/6/6!/4/2)", percent: 62.5, updatedAt: 2 }),
      listening: at({ percent: 10, audioSeconds: 10, updatedAt: 1 }),
    };

    expect(readerMark(spread, progress)).toEqual({
      column: 2,
      fill: 50,
      percent: 63,
    });
  });

  it.each([
    ["ahead of the percent", "epubcfi(/6/8!/4/2)", 0],
    ["behind the percent", "epubcfi(/6/4!/4/2)", 100],
  ])(
    "keeps the fill within 0 to 100 for a CFI chapter %s",
    (_condition, cfi, fill) => {
      const progress: Progress = {
        reading: at({ cfi, percent: 60 }),
        listening: null,
      };

      expect(readerMark(spread, progress)?.fill).toBe(fill);
    },
  );
});

describe("numberedColumns", () => {
  it("numbers every column of a map of up to 12", () => {
    expect(numberedColumns([30, 12, 15, 11, 14, 9, 9])).toEqual(
      new Set([0, 1, 2, 3, 4, 5, 6]),
    );
  });

  it("leaves a column without a number when it is too narrow to hold one", () => {
    expect(numberedColumns([40, 2, 30, 28])).toEqual(new Set([0, 2, 3]));
  });

  it("always numbers the first and last columns, however narrow", () => {
    expect(numberedColumns([1, 2, 96, 1])).toEqual(new Set([0, 2, 3]));
  });

  it("gives a two-digit number twice the room", () => {
    const narrow = Array(12).fill(6);
    const roomy = narrow.map((w, i) => (i === 9 ? 8 : w));

    expect(numberedColumns(narrow).has(9)).toBe(false);
    expect(numberedColumns(roomy).has(9)).toBe(true);
  });

  it("numbers only the first and last columns of a map of more than 12", () => {
    expect(numberedColumns(Array(13).fill(100 / 13))).toEqual(new Set([0, 12]));
  });
});

describe("colorMix", () => {
  it("counts each colour in the palette's order and leaves out the unused ones", () => {
    const colors = [
      "blue",
      "amber",
      "blue",
      "violet",
      "amber",
      "blue",
    ] as const;

    const mix = colorMix(colors.map((color, id) => aHighlight({ id, color })));

    expect(mix).toEqual([
      { color: "amber", count: 2 },
      { color: "blue", count: 3 },
      { color: "violet", count: 1 },
    ]);
  });
});
