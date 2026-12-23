import { describe, expect, it } from "vitest";
import type { Highlight } from "../../api";
import { latestNote, ownClubNotes } from "./notesView";

const highlight = (over: Partial<Highlight>): Highlight => ({
  id: 9,
  percentThroughBook: null,
  bookUuid: "b",
  color: "green",
  text: "I am the Beloved Child of the House.",
  note: null,
  noteHtml: null,
  anchor: "epubcfi(/6/8!/4/2,/1:0,/1:9)",
  sortAnchor: "epubcfi(/6/8!/4/2,/1:0,/1:9)",
  createdAt: 300,
  audience: { audience: "club", clubIds: [1] },
  byAssistant: false,
  spineIndex: 6,
  chapterTitle: "The Other",
  ...over,
});

describe("ownClubNotes", () => {
  it("keeps only your highlights shared with this club, alone or among others", () => {
    const mine = [
      highlight({ id: 1 }),
      highlight({ id: 2, audience: { audience: "club", clubIds: [7] } }),
      highlight({ id: 3, audience: { audience: "everyone", clubIds: [] } }),
      highlight({ id: 4, audience: { audience: "private", clubIds: [] } }),
      highlight({ id: 5, audience: { audience: "club", clubIds: [7, 1] } }),
    ];

    expect(ownClubNotes(mine, 1).map((h) => h.id)).toEqual([1, 5]);
  });
});

describe("latestNote", () => {
  it("picks the newest note, the higher id on a tie, whatever order they come in", () => {
    const notes = [
      highlight({ id: 1, createdAt: 50 }),
      highlight({ id: 4, createdAt: 80 }),
      highlight({ id: 3, createdAt: 80 }),
    ];

    expect(latestNote(notes)?.id).toBe(4);
    expect(latestNote([...notes].reverse())?.id).toBe(4);
    expect(latestNote([])).toBeNull();
  });
});
