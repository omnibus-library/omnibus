import { describe, expect, it } from "vitest";
import type { ClubPerson, Highlight, UserId } from "../../api";
import type { Chapter } from "../BookDetail/readout";
import {
  authorsOf,
  type ClubNote,
  chapterOf,
  inBookOrder,
  latestNote,
  matchesNote,
  noteParts,
  ownClubNotes,
  placeLabel,
} from "./notesView";

const person = (id: number, name: string): ClubPerson => ({
  id: id as UserId,
  name,
  hasAvatar: false,
});
const MAYA = person(2, "Maya");
const ME = person(1, "Ada");

const note = (over: Partial<ClubNote>): ClubNote => ({
  id: 1,
  mine: false,
  author: MAYA,
  byAssistant: false,
  color: "amber",
  text: "The Beauty of the House is immeasurable.",
  note: null,
  noteHtml: null,
  spineIndex: 2,
  chapterTitle: "Piranesi",
  positionBp: 500,
  createdAt: 100,
  anchor: null,
  audience: null,
  ...over,
});

const CHAPTERS: Chapter[] = [
  { title: "Piranesi", percent: 0, spineIndex: 2, anchorPath: null },
  { title: "The Other", percent: 30, spineIndex: 6, anchorPath: null },
];

const highlight = (over: Partial<Highlight>): Highlight => ({
  id: 9,
  percentThroughBook: null,
  bookUuid: "b",
  color: "green",
  text: "I am the Beloved Child of the House.",
  note: null,
  noteHtml: null,
  anchor: "epubcfi(/6/8!/4/2,/1:0,/1:9)",
  createdAt: 300,
  audience: { audience: "club", clubIds: [1] },
  byAssistant: false,
  spineIndex: 6,
  chapterTitle: "The Other",
  ...over,
});

describe("ownClubNotes", () => {
  it("keeps only your highlights shared with this club, among others or alone, as your notes", () => {
    const notes = ownClubNotes(
      [
        highlight({ id: 1 }),
        highlight({ id: 2, audience: { audience: "club", clubIds: [7] } }),
        highlight({ id: 3, audience: { audience: "everyone", clubIds: [] } }),
        highlight({ id: 4, audience: { audience: "private", clubIds: [] } }),
        highlight({ id: 5, audience: { audience: "club", clubIds: [1, 7] } }),
      ],
      1,
      ME,
    );
    expect(notes.map((n) => [n.id, n.mine, n.author.name])).toEqual([
      [1, true, "Ada"],
      [5, true, "Ada"],
    ]);
    expect(notes[0]?.anchor).toBe("epubcfi(/6/8!/4/2,/1:0,/1:9)");
  });
});

describe("inBookOrder", () => {
  it("orders by spine document, then place, then age, with unplaced notes last", () => {
    const ordered = inBookOrder([
      note({ id: 1, spineIndex: null }),
      note({ id: 2, spineIndex: 6, positionBp: 3200 }),
      note({ id: 3, spineIndex: 2, positionBp: 900 }),
      note({ id: 4, spineIndex: 2, positionBp: 400 }),
      note({ id: 5, spineIndex: 2, positionBp: null, createdAt: 1 }),
    ]);
    expect(ordered.map((n) => n.id)).toEqual([4, 3, 5, 2, 1]);
  });
});

describe("chapterOf and placeLabel", () => {
  it("names the chapter whose spine document the note sits at or after", () => {
    expect(chapterOf(note({ spineIndex: 7 }), CHAPTERS)).toEqual({
      key: "ch-1",
      ordinal: 2,
      title: "The Other",
    });
    expect(placeLabel(note({ spineIndex: 2 }), CHAPTERS)).toBe("Ch. 1");
  });

  it("picks the chapter the note names when several share its spine document", () => {
    const shared: Chapter[] = [
      { title: "Chapter 1", percent: 0, spineIndex: 2, anchorPath: null },
      { title: "Chapter 2", percent: 10, spineIndex: 2, anchorPath: "#c2" },
      { title: "Chapter 3", percent: 30, spineIndex: 4, anchorPath: null },
    ];
    expect(
      chapterOf(note({ spineIndex: 2, chapterTitle: "Chapter 1" }), shared),
    ).toEqual({ key: "ch-0", ordinal: 1, title: "Chapter 1" });
    expect(
      placeLabel(note({ spineIndex: 2, chapterTitle: "Chapter 2" }), shared),
    ).toBe("Ch. 2");
    // A title the table doesn't hold keeps the last chapter at or before the note.
    expect(
      placeLabel(note({ spineIndex: 3, chapterTitle: "Interlude" }), shared),
    ).toBe("Ch. 2");
  });

  it("falls back to the note's own chapter title without a table", () => {
    expect(placeLabel(note({ spineIndex: 2 }), null)).toBe("Piranesi");
    expect(chapterOf(note({ spineIndex: null }), CHAPTERS).ordinal).toBeNull();
  });
});

describe("noteParts", () => {
  it("groups notes in book order under their chapter", () => {
    const parts = noteParts(
      [
        note({ id: 1, spineIndex: 6, positionBp: 3100 }),
        note({ id: 2, spineIndex: 2, positionBp: 100 }),
        note({ id: 3, spineIndex: 3, positionBp: 1200 }),
      ],
      CHAPTERS,
    );
    expect(
      parts.map((p) => [p.ordinal, p.title, p.notes.map((n) => n.id)]),
    ).toEqual([
      [1, "Piranesi", [2, 3]],
      [2, "The Other", [1]],
    ]);
  });
});

describe("matchesNote", () => {
  it("finds a query in the passage, the note or the author, ignoring case", () => {
    expect(matchesNote(note({}), "beauty")).toBe(true);
    expect(matchesNote(note({ note: "Page five." }), "FIVE")).toBe(true);
    expect(matchesNote(note({}), "maya")).toBe(true);
    expect(matchesNote(note({}), "albatross")).toBe(false);
    expect(matchesNote(note({}), "  ")).toBe(true);
  });
});

describe("latestNote and authorsOf", () => {
  it("picks the newest note, and lists each author once", () => {
    const notes = [
      note({ id: 1, createdAt: 50 }),
      note({ id: 2, createdAt: 80, author: ME }),
      note({ id: 3, createdAt: 60 }),
    ];
    expect(latestNote(notes)?.id).toBe(2);
    expect(latestNote([])).toBeNull();
    expect(authorsOf(notes).map((a) => a.name)).toEqual(["Maya", "Ada"]);
  });
});
