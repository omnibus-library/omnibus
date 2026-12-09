import { describe, expect, it } from "vitest";
import type { MapNote } from "./bookMap";
import {
  compareBookOrder,
  filterNotes,
  matchesQuery,
  matchSummary,
  noteText,
  sortNotes,
} from "./highlightList";

const note = (over: Partial<MapNote>): MapNote => ({
  id: 1,
  color: "amber",
  text: "The lamps in the mine burn low.",
  note: null,
  noteHtml: null,
  spineIndex: 2,
  chapterTitle: "Laurel",
  anchor: null,
  positionBp: null,
  createdAt: 100,
  ...over,
});

const withNote = (html: string, over: Partial<MapNote> = {}) =>
  note({ note: "(markdown)", noteHtml: html, ...over });

const SPOILER =
  '<p>Wait for <span class="spoiler" role="button" aria-label="Reveal spoiler"><span class="spoiler-text" aria-hidden="true">the fire</span></span> scene.</p>';

describe("noteText", () => {
  it("reads the rendered note without spoilers or link addresses", () => {
    expect(noteText(withNote(SPOILER))).toBe("Wait for  scene.");
    expect(
      noteText(withNote('<p>See <a href="https://fire.example">this</a></p>')),
    ).toBe("See this");
  });

  it("falls back to the note as written before the server renders it", () => {
    expect(noteText(note({ note: "fire imagery" }))).toBe("fire imagery");
    expect(noteText(note({}))).toBe("");
  });
});

describe("matchesQuery", () => {
  const inNote = withNote("<p>fire imagery again</p>", { text: "Gold burns." });
  const inPassage = note({ text: "A torch is a smaller fire." });

  it("matches a note's text, ignoring case", () => {
    expect(matchesQuery(inNote, "FIRE", "both")).toBe(true);
  });

  it("keeps to notes or passages when the scope says so", () => {
    expect(matchesQuery(inPassage, "fire", "notes")).toBe(false);
    expect(matchesQuery(inPassage, "fire", "passages")).toBe(true);
    expect(matchesQuery(inNote, "fire", "passages")).toBe(false);
  });

  it("never matches a link address or a spoiler's text", () => {
    expect(
      matchesQuery(
        withNote('<p><a href="https://fire.example">a link</a></p>'),
        "fire",
        "both",
      ),
    ).toBe(false);
    expect(matchesQuery(withNote(SPOILER), "fire", "both")).toBe(false);
  });

  it("matches everything with a blank query", () => {
    expect(matchesQuery(note({ text: null }), "  ", "notes")).toBe(true);
  });
});

describe("filterNotes", () => {
  it("keeps the chosen colour's notes that match the search", () => {
    const notes = [
      note({ id: 1, color: "rose", text: "fire" }),
      note({ id: 2, color: "amber", text: "fire" }),
      note({ id: 3, color: "rose", text: "water" }),
    ];
    expect(
      filterNotes(notes, { color: "rose", query: "fire", scope: "both" }).map(
        (n) => n.id,
      ),
    ).toEqual([1]);
    expect(
      filterNotes(notes, { color: null, query: "", scope: "both" }),
    ).toHaveLength(3);
  });
});

describe("compareBookOrder and sortNotes", () => {
  it("orders two of your notes in one document by place, not creation time", () => {
    const later = note({
      id: 1,
      anchor: "epubcfi(/6/8!/4/30,/1:0,/1:9)",
      createdAt: 10,
    });
    const earlier = note({
      id: 2,
      anchor: "epubcfi(/6/8!/4/6,/1:0,/1:9)",
      createdAt: 99,
    });
    expect(sortNotes([later, earlier], "book").map((n) => n.id)).toEqual([
      2, 1,
    ]);
  });

  it("orders others' notes by spine document, then position, with unplaced last", () => {
    const sorted = sortNotes(
      [
        note({ id: 1, spineIndex: null }),
        note({ id: 2, spineIndex: 6, positionBp: 3200 }),
        note({ id: 3, spineIndex: 2, positionBp: 900, createdAt: 1 }),
        note({ id: 4, spineIndex: 2, positionBp: 400, createdAt: 2 }),
      ],
      "book",
    );
    expect(sorted.map((n) => n.id)).toEqual([4, 3, 2, 1]);
  });

  it("puts a clubmate's placed note before your own in one document, whenever each was made", () => {
    const own = note({ id: 1, anchor: "epubcfi(/6/8!/4/6)", createdAt: 10 });
    const theirs = note({ id: 2, positionBp: 100, createdAt: 40 });
    expect(compareBookOrder(own, theirs)).toBeGreaterThan(0);
    expect(compareBookOrder(theirs, own)).toBeLessThan(0);
  });

  it("gives one order for a mixed document however the notes arrive", () => {
    const early = note({
      id: 1,
      anchor: "epubcfi(/6/8!/4/6,/1:0,/1:9)",
      createdAt: 3,
    });
    const theirs = note({ id: 2, positionBp: 500, createdAt: 2 });
    const late = note({
      id: 3,
      anchor: "epubcfi(/6/8!/4/30,/1:0,/1:9)",
      createdAt: 1,
    });
    const permutations = [
      [early, theirs, late],
      [early, late, theirs],
      [theirs, early, late],
      [theirs, late, early],
      [late, early, theirs],
      [late, theirs, early],
    ];
    const orders = new Set(
      permutations.map((p) =>
        sortNotes(p, "book")
          .map((n) => n.id)
          .join(),
      ),
    );
    expect([...orders]).toEqual(["2,1,3"]);
  });

  it("sorts newest, oldest, by colour and with notes first", () => {
    const notes = [
      note({ id: 1, color: "violet", createdAt: 300, spineIndex: 1 }),
      note({ id: 2, color: "amber", createdAt: 100, spineIndex: 3 }),
      note({ id: 3, color: "green", createdAt: 200, spineIndex: 2, note: "x" }),
    ];
    const ids = (sort: Parameters<typeof sortNotes>[1]) =>
      sortNotes(notes, sort).map((n) => n.id);
    expect(ids("newest")).toEqual([1, 3, 2]);
    expect(ids("oldest")).toEqual([2, 3, 1]);
    expect(ids("colour")).toEqual([2, 3, 1]);
    expect(ids("notes")).toEqual([3, 1, 2]);
  });
});

describe("matchSummary", () => {
  it("sums a search up in one line", () => {
    expect(matchSummary(14, 7)).toBe("14 matches in 7 chapters");
    expect(matchSummary(1, 1)).toBe("1 match in 1 chapter");
  });
});
