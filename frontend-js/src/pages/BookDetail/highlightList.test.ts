import { describe, expect, it } from "vitest";
import type { Highlight } from "../../api";
import {
  filterHighlights,
  type HighlightFilter,
  type HighlightSort,
  matchSummary,
  NO_FILTER,
  sortHighlights,
} from "./highlightList";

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
    sortAnchor: overrides.anchor ?? null,
    createdAt: 0,
    spineIndex: null,
    chapterTitle: null,
    percentThroughBook: null,
    ...overrides,
  };
}

function aNoted(id: number, noteHtml: string): Highlight {
  return aHighlight({ id, note: "a note", noteHtml });
}

const ids = (list: Highlight[]) => list.map((h) => h.id);

const everything: HighlightFilter = {
  color: null,
  scope: "both",
  query: "",
  hasNote: false,
  notShared: false,
};

const cfi = (docSteps: string) => `epubcfi(/6/6!${docSteps},/1:0,/1:5)`;

describe("filterHighlights", () => {
  it("matches a query in the note's displayed text", () => {
    const list = [
      aNoted(1, "<p>fire imagery again</p>"),
      aNoted(2, "<p>nothing here</p>"),
    ];

    const found = filterHighlights(list, { ...everything, query: "FIRE" });

    expect(ids(found)).toEqual([1]);
  });

  it("matches a query in the passage text", () => {
    const list = [
      aHighlight({ id: 1, text: "The fire spreads" }),
      aHighlight({ id: 2, text: "Rain falls" }),
    ];

    const found = filterHighlights(list, { ...everything, query: "fire" });

    expect(ids(found)).toEqual([1]);
  });

  it("leaves out a passage-only match in notes scope", () => {
    const list = [
      aHighlight({ id: 1, text: "The fire spreads" }),
      aNoted(2, "<p>fire notes</p>"),
    ];

    const found = filterHighlights(list, {
      ...everything,
      scope: "notes",
      query: "fire",
    });

    expect(ids(found)).toEqual([2]);
  });

  it("leaves out a note-only match in passages scope", () => {
    const list = [
      aHighlight({ id: 1, text: "The fire spreads" }),
      aNoted(2, "<p>fire notes</p>"),
    ];

    const found = filterHighlights(list, {
      ...everything,
      scope: "passages",
      query: "fire",
    });

    expect(ids(found)).toEqual([1]);
  });

  it("keeps every highlight for a blank query whatever the scope", () => {
    const list = [aHighlight({ id: 1 }), aNoted(2, "<p>fire</p>")];

    const found = filterHighlights(list, {
      ...everything,
      scope: "notes",
      query: "   ",
    });

    expect(ids(found)).toEqual([1, 2]);
  });

  it("matches a phrase across two paragraphs of a note", () => {
    const list = [aNoted(1, "<p>fire</p><p>place</p>")];

    const found = filterHighlights(list, {
      ...everything,
      query: "fire place",
    });

    expect(ids(found)).toEqual([1]);
  });

  it("matches a phrase across the newline the server renders between paragraphs", () => {
    const list = [aNoted(1, "<p>fire</p>\n<p>place</p>\n")];

    const found = filterHighlights(list, {
      ...everything,
      query: "fire place",
    });

    expect(ids(found)).toEqual([1]);
  });

  it("matches a phrase across a line break in the passage", () => {
    const list = [aHighlight({ id: 1, text: "The fire\n  spreads" })];

    const found = filterHighlights(list, {
      ...everything,
      query: " fire   spreads ",
    });

    expect(ids(found)).toEqual([1]);
  });

  it("does not join two paragraphs of a note into one word", () => {
    const list = [aNoted(1, "<p>fire</p><p>place</p>")];

    const found = filterHighlights(list, { ...everything, query: "fireplace" });

    expect(found).toEqual([]);
  });

  it("matches the markdown of a note the server has not rendered", () => {
    const list = [
      aHighlight({ id: 1, note: "fire imagery", noteHtml: null }),
      aHighlight({ id: 2, note: "rain", noteHtml: null }),
    ];

    const found = filterHighlights(list, {
      ...everything,
      scope: "notes",
      query: "fire",
    });

    expect(ids(found)).toEqual([1]);
  });

  it("ignores a spoiler in a note the server has not rendered", () => {
    const list = [
      aHighlight({ id: 1, note: "a ||secret|| b", noteHtml: null }),
    ];

    const found = filterHighlights(list, { ...everything, query: "secret" });

    expect(found).toEqual([]);
  });

  it("ignores a link address in a note", () => {
    const list = [aNoted(1, '<p><a href="https://fire.example">link</a></p>')];

    const found = filterHighlights(list, { ...everything, query: "fire" });

    expect(found).toEqual([]);
  });

  it("ignores text inside a spoiler", () => {
    const spoiler =
      '<span class="spoiler" role="button" tabindex="0" aria-expanded="false" aria-label="Reveal spoiler"><span class="spoiler-text" aria-hidden="true">fire</span></span>';
    const list = [aNoted(1, `<p>She ${spoiler} later.</p>`)];

    const found = filterHighlights(list, { ...everything, query: "fire" });

    expect(found).toEqual([]);
  });

  it("keeps only the chosen colour", () => {
    const list = [
      aHighlight({ id: 1, color: "amber" }),
      aHighlight({ id: 2, color: "rose" }),
    ];

    const found = filterHighlights(list, { ...everything, color: "rose" });

    expect(ids(found)).toEqual([2]);
  });

  it("keeps only highlights with a note", () => {
    const list = [aHighlight({ id: 1 }), aNoted(2, "<p>x</p>")];

    const found = filterHighlights(list, { ...everything, hasNote: true });

    expect(ids(found)).toEqual([2]);
  });
});

describe("filterHighlights' not-shared filter", () => {
  it("keeps only highlights no one else can see yet", () => {
    const list = [
      aHighlight({ id: 1 }),
      aHighlight({ id: 2, audience: { audience: "club", clubIds: [4] } }),
      aHighlight({ id: 3, audience: { audience: "everyone", clubIds: [] } }),
    ];

    expect(
      ids(filterHighlights(list, { ...NO_FILTER, notShared: true })),
    ).toEqual([1]);
  });
});

describe("sortHighlights", () => {
  it("orders two highlights in one document by position not creation time", () => {
    const later = aHighlight({
      id: 1,
      spineIndex: 2,
      anchor: cfi("/4/10"),
      createdAt: 100,
    });
    const earlier = aHighlight({
      id: 2,
      spineIndex: 2,
      anchor: cfi("/4/2"),
      createdAt: 300,
    });

    expect(ids(sortHighlights([later, earlier], "book"))).toEqual([2, 1]);
  });

  it("sorts an unreadable position after the readable ones in its document", () => {
    const a = aHighlight({
      id: 1,
      spineIndex: 2,
      anchor: cfi("/4/10"),
      createdAt: 1,
    });
    const pdf = aHighlight({
      id: 2,
      spineIndex: 2,
      anchor: "pdf:2",
      createdAt: 2,
    });
    const c = aHighlight({
      id: 3,
      spineIndex: 2,
      anchor: cfi("/4/2"),
      createdAt: 3,
    });

    expect(ids(sortHighlights([a, pdf, c], "book"))).toEqual([3, 1, 2]);
  });

  it("orders other readers' notes among your own in one document by where each passage starts", () => {
    const list = [
      aHighlight({ id: 1, spineIndex: 2, anchor: cfi("/4/2"), createdAt: 1 }),
      aHighlight({
        id: 2,
        spineIndex: 2,
        sortAnchor: cfi("/4/10"),
        percentThroughBook: 31,
        createdAt: 2,
      }),
      aHighlight({ id: 3, spineIndex: 2, anchor: cfi("/4/12"), createdAt: 3 }),
      aHighlight({
        id: 4,
        spineIndex: 2,
        sortAnchor: cfi("/4/4"),
        percentThroughBook: 24,
        createdAt: 4,
      }),
    ];

    expect(ids(sortHighlights(list, "book"))).toEqual([1, 4, 2, 3]);
  });

  it("orders other readers' notes with no range in one document by their percent, after the ones with a range", () => {
    const list = [
      aHighlight({
        id: 1,
        spineIndex: 2,
        percentThroughBook: 31,
        createdAt: 1,
      }),
      aHighlight({ id: 2, spineIndex: 2, anchor: cfi("/4/8"), createdAt: 2 }),
      aHighlight({
        id: 3,
        spineIndex: 2,
        percentThroughBook: 24,
        createdAt: 3,
      }),
      aHighlight({
        id: 4,
        spineIndex: 1,
        percentThroughBook: 12,
        createdAt: 4,
      }),
    ];

    expect(ids(sortHighlights(list, "book"))).toEqual([4, 2, 3, 1]);
  });

  it("gives one book order however the notes arrive", () => {
    const list = [
      aHighlight({ id: 1, spineIndex: 2, percentThroughBook: 31 }),
      aHighlight({ id: 2, spineIndex: 2, anchor: cfi("/4/8") }),
      aHighlight({ id: 3, spineIndex: 2, percentThroughBook: 24 }),
      aHighlight({ id: 4, spineIndex: 2, anchor: cfi("/4/2") }),
      aHighlight({ id: 5, spineIndex: 2 }),
    ];
    const orders = [
      list,
      [...list].reverse(),
      [list[2], list[4], list[0], list[3], list[1]],
    ].map((arrival) =>
      ids(
        sortHighlights(
          arrival.filter((h) => h !== undefined),
          "book",
        ),
      ),
    );

    expect(orders).toEqual([
      [4, 2, 3, 1, 5],
      [4, 2, 3, 1, 5],
      [4, 2, 3, 1, 5],
    ]);
  });

  it("puts highlights without a spine index last in book order", () => {
    const list = [
      aHighlight({ id: 1, createdAt: 50 }),
      aHighlight({ id: 2, createdAt: 40 }),
      aHighlight({ id: 3, spineIndex: 5, anchor: cfi("/4/2") }),
      aHighlight({ id: 4, spineIndex: 1, anchor: cfi("/4/2") }),
    ];

    expect(ids(sortHighlights(list, "book"))).toEqual([4, 3, 2, 1]);
  });

  it.each<[HighlightSort, number[]]>([
    ["newest", [3, 2, 1]],
    ["oldest", [1, 2, 3]],
  ])("orders by creation time for %s", (sort, expected) => {
    const list = [
      aHighlight({ id: 2, createdAt: 300 }),
      aHighlight({ id: 1, createdAt: 100 }),
      aHighlight({ id: 3, createdAt: 300 }),
    ];

    expect(ids(sortHighlights(list, sort))).toEqual(expected);
  });

  it("orders by colour then book order", () => {
    const list = [
      aHighlight({ id: 1, color: "violet", spineIndex: 1 }),
      aHighlight({ id: 2, color: "amber", spineIndex: 4 }),
      aHighlight({ id: 3, color: "amber", spineIndex: 2 }),
      aHighlight({ id: 4, color: "green", spineIndex: 3 }),
    ];

    expect(ids(sortHighlights(list, "color"))).toEqual([3, 2, 4, 1]);
  });

  it("puts highlights with notes first", () => {
    const list = [
      aHighlight({ id: 1, spineIndex: 1 }),
      aHighlight({ id: 2, spineIndex: 3, note: "x" }),
      aHighlight({ id: 3, spineIndex: 2, note: "y" }),
      aHighlight({ id: 4, spineIndex: 0 }),
    ];

    expect(ids(sortHighlights(list, "notes"))).toEqual([3, 2, 4, 1]);
  });

  it("leaves the list it was given as it was", () => {
    const list = Object.freeze([
      aHighlight({ id: 1, spineIndex: 3 }),
      aHighlight({ id: 2, spineIndex: 1 }),
    ]);

    expect(ids(sortHighlights(list, "book"))).toEqual([2, 1]);
    expect(ids([...list])).toEqual([1, 2]);
  });
});

describe("matchSummary", () => {
  it.each([
    [1, 1, "1 match in 1 chapter"],
    [14, 7, "14 matches in 7 chapters"],
    [3, null, "3 matches"],
    [2, 0, "2 matches"],
    [1, null, "1 match"],
  ])("words %i matches and %s chapters as %s", (matches, chapters, line) => {
    expect(matchSummary(matches, chapters)).toBe(line);
  });
});
