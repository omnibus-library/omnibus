import { describe, expect, it } from "vitest";
import type { ClubPerson, Highlight, UserId } from "../../api";
import { bookStructure } from "../../components/BookMap/bookMap";
import type { Chapter } from "../BookDetail/readout";
import {
  authorsOf,
  type ClubNote,
  latestNote,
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
  audience: { audience: "club", clubId: 1 },
  byAssistant: false,
  spineIndex: 6,
  chapterTitle: "The Other",
  ...over,
});

describe("ownClubNotes", () => {
  it("keeps only your highlights shared with this club, as your notes", () => {
    const notes = ownClubNotes(
      [
        highlight({ id: 1 }),
        highlight({ id: 2, audience: { audience: "club", clubId: 7 } }),
        highlight({ id: 3, audience: { audience: "everyone", clubId: null } }),
        highlight({ id: 4, audience: { audience: "private", clubId: null } }),
      ],
      1,
      ME,
    );
    expect(notes.map((n) => [n.id, n.mine, n.author.name])).toEqual([
      [1, true, "Ada"],
    ]);
    expect(notes[0]?.anchor).toBe("epubcfi(/6/8!/4/2,/1:0,/1:9)");
  });
});

describe("placeLabel", () => {
  const book = bookStructure(CHAPTERS, null);

  it("names a clubmate's note by the map column its document and title land in", () => {
    expect(placeLabel(note({ spineIndex: 7 }), book)).toBe("Ch. 2");
    expect(placeLabel(note({ spineIndex: 2 }), book)).toBe("Ch. 1");
  });

  it("names your own note by its CFI", () => {
    expect(
      placeLabel(note({ anchor: "epubcfi(/6/14!/4/2,/1:0,/1:9)" }), book),
    ).toBe("Ch. 2");
  });

  it("picks the chapter the note names when several share its spine document", () => {
    const shared = bookStructure(
      [
        { title: "Chapter 1", percent: 0, spineIndex: 2, anchorPath: null },
        { title: "Chapter 2", percent: 10, spineIndex: 2, anchorPath: "#c2" },
        { title: "Chapter 3", percent: 30, spineIndex: 4, anchorPath: null },
      ],
      null,
    );
    expect(
      placeLabel(note({ spineIndex: 2, chapterTitle: "Chapter 1" }), shared),
    ).toBe("Ch. 1");
    expect(
      placeLabel(note({ spineIndex: 2, chapterTitle: "Chapter 2" }), shared),
    ).toBe("Ch. 2");
    // A title the table doesn't hold keeps the last chapter at or before the note.
    expect(
      placeLabel(note({ spineIndex: 3, chapterTitle: "Interlude" }), shared),
    ).toBe("Ch. 2");
  });

  it("falls back to the note's own chapter title without a table", () => {
    expect(placeLabel(note({ spineIndex: 2 }), { kind: "single" })).toBe(
      "Piranesi",
    );
    expect(placeLabel(note({ spineIndex: null }), book)).toBe("Piranesi");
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
