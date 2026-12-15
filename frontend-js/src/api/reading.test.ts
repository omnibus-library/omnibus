import { afterEach, describe, expect, it, vi } from "vitest";
import { deferred } from "../testing/handlers";
import {
  aWireChapterList,
  aWireHighlight,
  aWirePosition,
} from "../testing/wire";
import type { BookUuid } from "./core";
import {
  confirmLink,
  saveReadingPosition,
  toAlignment,
  toChapterList,
  toHighlight,
  unlinkFormats,
} from "./reading";

const A = "book-a" as BookUuid;
const B = "book-b" as BookUuid;

/** A server that finishes each POST in the order it is done with it; the 10% one is held until `gate`. */
function stubProgressServer(gate: Promise<void>) {
  const processed: number[] = [];
  const fetchStub = vi.fn(async (_url: string, init?: RequestInit) => {
    const { progress_percent } = JSON.parse(String(init?.body));
    if (progress_percent === 10) await gate;
    processed.push(progress_percent);
    return progress_percent === 99
      ? new Response("boom", { status: 500 })
      : Response.json(aWirePosition());
  });
  vi.stubGlobal("fetch", fetchStub);
  return processed;
}

describe("saveReadingPosition", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  describe("ordering", () => {
    it("lets the server finish a book's writes in the order they were sent", async () => {
      const held = deferred();
      const processed = stubProgressServer(held.promise);

      const first = saveReadingPosition(A, { anchor: "a", percent: 10 });
      const second = saveReadingPosition(A, { anchor: "b", percent: 20 });
      held.release();
      await Promise.all([first, second]);

      expect(processed).toEqual([10, 20]);
    });

    it("does not hold another book's write behind a held one", async () => {
      const held = deferred();
      const processed = stubProgressServer(held.promise);

      const first = saveReadingPosition(A, { anchor: "a", percent: 10 });
      await saveReadingPosition(B, { anchor: "b", percent: 20 });
      held.release();
      await first;

      expect(processed).toEqual([20, 10]);
    });

    it("sends the next write after one that failed and tells each caller its own result", async () => {
      const processed = stubProgressServer(Promise.resolve());

      const failed = saveReadingPosition(A, { anchor: "a", percent: 99 });
      const next = saveReadingPosition(A, { anchor: "b", percent: 20 });

      await expect(failed).rejects.toMatchObject({ status: 500 });
      await expect(next).resolves.toBeUndefined();
      expect(processed).toEqual([99, 20]);
    });
  });
});

describe("toHighlight", () => {
  it("keeps the spine index, chapter title and percent of a placed highlight", () => {
    const wire = aWireHighlight({
      spine_index: 2,
      chapter_title: "Chapter 1",
      percent_through_book: 12.5,
    });

    expect(toHighlight(wire)).toMatchObject({
      spineIndex: 2,
      chapterTitle: "Chapter 1",
      percentThroughBook: 12.5,
    });
  });

  it("leaves all three null for an unplaced highlight", () => {
    const wire = aWireHighlight({ epub_cfi_range: null });

    expect(toHighlight(wire)).toMatchObject({
      spineIndex: null,
      chapterTitle: null,
      percentThroughBook: null,
    });
  });
});

describe("toChapterList", () => {
  it("keeps the spine count of an EPUB without a table of contents", () => {
    const wire = aWireChapterList({ chapters: [], spine_count: 12 });

    expect(toChapterList(wire)).toEqual({
      hasText: true,
      spineCount: 12,
      chapters: [],
    });
  });

  it("keeps a PDF outline's page indexes", () => {
    const wire = aWireChapterList({
      spine_count: 200,
      chapters: [
        { ordinal: 0, spine_index: 0, title: "Cover" },
        { ordinal: 1, spine_index: 4, title: "Chapter I" },
      ],
    });

    expect(toChapterList(wire)).toEqual({
      hasText: true,
      spineCount: 200,
      chapters: [
        { title: "Cover", spineIndex: 0 },
        { title: "Chapter I", spineIndex: 4 },
      ],
    });
  });
});

describe("toAlignment", () => {
  const FILE = {
    book_file_id: 7,
    duration_seconds: 60,
    chapter_starts: [0, 30],
    label: "Frank Herbert/Dune/Dune (Full Cast).m4b",
  };

  it("names an audio file without its folders and keeps its chapter starts", () => {
    const { audioFiles } = toAlignment({ audio_files: [FILE] });

    expect(audioFiles).toEqual([
      {
        id: 7,
        seconds: 60,
        name: "Dune (Full Cast).m4b",
        chapterStarts: [0, 30],
      },
    ]);
  });

  it("keeps how the link was confirmed and how its chapters matched", () => {
    const { link, match, audioMarks } = toAlignment({
      audio_files: [FILE],
      audio_chapter_marks: 9,
      anchor_match: {
        matched: 0,
        ebook_chapters: 24,
        confidence: "user_anchored",
      },
      link: {
        mode: "narrations",
        primary_book_file_id: 7,
        stale: false,
        confirmed_at: 5,
        user_anchors: 3,
      },
    });

    expect(link).toEqual({
      mode: "narrations",
      fileId: 7,
      stale: false,
      follow: false,
      confirmedAt: 5,
      syncPoints: 3,
    });
    expect(match).toEqual({ matched: 0, chapters: 24, bySyncPoints: true });
    expect(audioMarks).toBe(9);
  });
});

describe("the link writes", () => {
  const sent = () => {
    const stub = vi.fn(
      async (_url: string, _init?: RequestInit) =>
        new Response(null, { status: 204 }),
    );
    vi.stubGlobal("fetch", stub);
    return () => {
      const [url, init] = stub.mock.calls[0] ?? [];
      return {
        url,
        method: init?.method,
        body: init?.body ? JSON.parse(String(init.body)) : null,
      };
    };
  };
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("confirms a sequence without naming a file", async () => {
    const request = sent();
    await confirmLink(A, { mode: "sequence", fileId: null });

    expect(request()).toEqual({
      url: "/api/books/book-a/cross-format-link",
      method: "POST",
      body: { book_uuid: "book-a", mode: "sequence" },
    });
  });

  it("confirms a narration with the file to sync", async () => {
    const request = sent();
    await confirmLink(A, { mode: "narrations", fileId: 7 });

    expect(request().body).toEqual({
      book_uuid: "book-a",
      mode: "narrations",
      primary_book_file_id: 7,
    });
  });

  it("unlinks with a bodyless DELETE", async () => {
    const request = sent();
    await unlinkFormats(A);

    expect(request()).toEqual({
      url: "/api/books/book-a/cross-format-link",
      method: "DELETE",
      body: null,
    });
  });
});
