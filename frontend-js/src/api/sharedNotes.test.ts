import { afterEach, describe, expect, it, vi } from "vitest";
import { aSharedNote } from "../testing/clubHandlers";
import type { BookUuid } from "./core";
import {
  bookSharedNotesQuery,
  sharedNoteAsHighlight,
  toSharedNote,
} from "./sharedNotes";

const UUID = "book-a" as BookUuid;

/** Runs the book's shared-notes read against a server answering `body`. */
async function readSharedNotes(body: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json(body)),
  );
  const { queryFn } = bookSharedNotesQuery(UUID);
  if (typeof queryFn !== "function") throw new Error("no query function");
  return queryFn({} as never);
}

describe("bookSharedNotesQuery", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("keeps only the count of the locked notes", async () => {
    const read = await readSharedNotes({
      notes: [],
      locked_count: 13,
      // Whatever a server might add about the locked notes never reaches the page.
      locked: [{ text: "The House is a labyrinth", spine_index: 9 }],
    });

    expect(read).toEqual({ notes: [], lockedCount: 13 });
    expect(JSON.stringify(read)).not.toContain("labyrinth");
  });

  it("parses an unlocked note with its author", async () => {
    const read = await readSharedNotes({
      notes: [aSharedNote({ by_assistant: true })],
      locked_count: 0,
    });

    expect(read.notes).toHaveLength(1);
    expect(read.notes[0]).toMatchObject({
      id: 501,
      author: { name: "Maya", hasAvatar: false },
      byAssistant: true,
      positionBp: 400,
    });
  });
});

describe("sharedNoteAsHighlight", () => {
  it("opens at its passage and is placed by its document and percent", () => {
    const note = toSharedNote(
      aSharedNote({
        spine_index: 4,
        chapter_title: "Ch 3",
        book_position_bp: 6150,
        epub_cfi_range: "epubcfi(/6/10!/4/8,/1:0,/1:7)",
      }),
    );

    expect(sharedNoteAsHighlight(note)).toMatchObject({
      id: 501,
      anchor: "epubcfi(/6/10!/4/8,/1:0,/1:7)",
      sortAnchor: "epubcfi(/6/10!/4/8,/1:0,/1:7)",
      spineIndex: 4,
      chapterTitle: "Ch 3",
      percentThroughBook: 61.5,
      audience: { audience: "club", clubIds: [1] },
    });
  });
});
