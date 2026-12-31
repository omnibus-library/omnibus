import { afterEach, describe, expect, it, vi } from "vitest";
import {
  ApiError,
  type BookUuid,
  type FilterClause,
  fetchReadStatus,
  filterParam,
  listPollMs,
  REQUEST_POLL_MS,
  toBookDetail,
  toBookPage,
  toPalette,
  toResumePoint,
  toSeriesInProgress,
  toSeriesPage,
  toShelf,
  toUser,
} from "./api";
import type { UserSummary } from "./api/generated/schemas";
import {
  aWireBook,
  aWireBookReading,
  aWirePalette,
  aWireResumePoint,
  aWireSeries,
  aWireSeriesInProgress,
  aWireShelf,
  aWireStack,
  WIRE_ADA,
} from "./testing/wire";

const auroraWire = aWireBook({ published: null });

describe("toBookPage", () => {
  it("maps wire rows to books and reads paging from the headers", () => {
    const headers = new Headers({
      "X-Total-Count": "46",
      "X-Next-Cursor": "eyJzIjoiQXVyb3JhIn0",
      "X-Hidden-Count": "3",
    });

    const page = toBookPage({ path: "/lib", books: [auroraWire] }, headers);

    expect(page).toEqual({
      books: [
        {
          uuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
          title: "Aurora Station, Vol. 1",
          filename: "aurora-station-01.cbz",
          authors: ["Sora Inkwell"],
          series: { name: "Aurora Station", index: "1" },
          accent: "oklch(0.555 0.153 28.4)",
          hasCover: true,
          subjects: [],
          genres: [],
          formats: ["CBZ"],
          published: null,
          language: null,
          addedAt: "2026-08-01T12:00:00Z",
          modified: "2026-08-02T12:00:00Z",
          hasPhysical: false,
          seriesId: null,
        },
      ],
      stacks: [],
      total: 46,
      next: "eyJzIjoiQXVyb3JhIn0",
      hidden: 3,
      path: "/lib",
    });
  });

  it("reports no next page when the cursor header is absent", () => {
    const page = toBookPage({ books: [] }, new Headers());

    expect(page).toEqual({
      books: [],
      stacks: [],
      total: 0,
      next: null,
      hidden: null,
      path: null,
    });
  });

  it("reads the stacks riding with the page", () => {
    const wire = aWireStack({
      lead_uuid: auroraWire.unique_identifier ?? "",
      members: [auroraWire],
      states: [{ uuid: "u", started: true, percent: 40 }],
    });

    const [stack] = toBookPage(
      { books: [], stacks: [wire] },
      new Headers(),
    ).stacks;

    expect(stack).toMatchObject({
      leadUuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
      name: "Saga",
      seriesId: 7,
      states: [{ uuid: "u", started: true, finished: false, percent: 40 }],
    });
    expect(stack?.members.map((b) => b.title)).toEqual([
      "Aurora Station, Vol. 1",
    ]);
  });

  it("falls back to the filename for a book with no title or cover", () => {
    const wire = { ...auroraWire, title: null, cover_url: null };

    const [book] = toBookPage({ books: [wire] }, new Headers()).books;

    expect(book).toMatchObject({
      title: "aurora-station-01.cbz",
      hasCover: false,
    });
  });

  it("falls back to the filename for a blank title", () => {
    const wire = { ...auroraWire, title: "  " };

    const [book] = toBookPage({ books: [wire] }, new Headers()).books;

    expect(book?.title).toBe("aurora-station-01.cbz");
  });

  it("rejects a row with no uuid", () => {
    const wire = { ...auroraWire, unique_identifier: null };

    expect(() => toBookPage({ books: [wire] }, new Headers())).toThrow();
  });
});

describe("toBookDetail", () => {
  it("defaults the genres the server omits when there are none", () => {
    const wire = { ...auroraWire, subjects: ["Space opera"] };

    expect(toBookDetail(wire)).toMatchObject({
      genres: [],
      subjects: ["Space opera"],
    });
  });

  it("treats a blank series name as no series", () => {
    const wire = { ...auroraWire, series: "  " };

    expect(toBookDetail(wire).series).toBeNull();
  });

  it("reads each format flag from the formats, M4A counting as audio", () => {
    const wire = { ...auroraWire, formats: ["EPUB", "m4a"] };

    expect(toBookDetail(wire)).toMatchObject({
      hasEbook: true,
      hasAudio: true,
      hasComic: false,
      hasPdf: false,
    });
  });
});

describe("toResumePoint", () => {
  it("maps each resume point to its book, format and file id", () => {
    const wire = aWireResumePoint(
      { format: "audio", book_file_id: 7 },
      { title: "The Martian", formats: ["M4B", "EPUB"] },
    );

    const point = toResumePoint(wire);

    expect(point).toMatchObject({
      book: {
        uuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
        title: "The Martian",
      },
      format: "audio",
      fileId: 7,
      formats: ["M4B", "EPUB"],
    });
  });

  it("carries the position, the rate and the readout the stack draws", () => {
    const wire = {
      ...aWireResumePoint({
        format: "audio",
        audio_position_seconds: 3600,
        total_duration_seconds: 7200,
        progress_percent: 50,
        resolved: { confidence: "high", chapter_ordinal: 7 },
      }),
      playback_rate: 1.5,
      linked: true,
      audio_part: 3,
    };

    expect(toResumePoint(wire)).toMatchObject({
      key: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0:audio",
      percent: 50,
      positionSeconds: 3600,
      totalSeconds: 7200,
      playbackRate: 1.5,
      linked: true,
      chapter: 7,
      part: 3,
    });
  });

  it("reads a low-confidence chapter as none", () => {
    const wire = aWireResumePoint({
      resolved: { confidence: "low", chapter_ordinal: 7 },
    });

    expect(toResumePoint(wire).chapter).toBeNull();
  });

  it("carries the chapter and part totals the open-books list reads", () => {
    const wire = {
      ...aWireResumePoint({
        format: "audio",
        resolved: {
          confidence: "high",
          chapter_ordinal: 3,
          chapters_total: 12,
        },
      }),
      audio_part: 2,
      audio_part_count: 5,
    };

    expect(toResumePoint(wire)).toMatchObject({
      chapter: 3,
      chaptersTotal: 12,
      part: 2,
      partCount: 5,
    });
  });

  it("reads a low-confidence chapter total as none, like its chapter", () => {
    const wire = aWireResumePoint({
      resolved: { confidence: "low", chapter_ordinal: 3, chapters_total: 12 },
    });

    expect(toResumePoint(wire).chaptersTotal).toBeNull();
  });

  it("reports no totals when the server sends none", () => {
    expect(toResumePoint(aWireResumePoint())).toMatchObject({
      chaptersTotal: null,
      partCount: null,
    });
  });
});

describe("toSeriesPage", () => {
  it("reads whether the reader hid the series from home", () => {
    expect(toSeriesPage(aWireSeries({ hidden_from_home: true }))).toMatchObject(
      {
        hiddenFromHome: true,
      },
    );
  });

  it("reads a series with no hide flag as shown on home", () => {
    expect(toSeriesPage(aWireSeries()).hiddenFromHome).toBe(false);
  });
});

describe("toSeriesInProgress", () => {
  it("carries the next book and the last read time beside the series page", () => {
    const wire = aWireSeriesInProgress({
      books: [auroraWire],
      reading: [aWireBookReading({ percent: 42 })],
      next_book_uuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
      last_read_at: 1_760_000_123,
    });

    const row = toSeriesInProgress(wire);

    expect(row).toMatchObject({
      id: 4,
      name: "Aurora Station",
      nextUuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
      lastReadAt: 1_760_000_123,
      hiddenFromHome: false,
    });
    expect(row.books).toHaveLength(1);
    expect(
      row.reading.get("ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0"),
    ).toMatchObject({ status: "reading", percent: 42 });
  });

  it("reads a missing last read time as none", () => {
    const wire = aWireSeriesInProgress({ last_read_at: undefined });

    expect(toSeriesInProgress(wire).lastReadAt).toBeNull();
  });
});

describe("toShelf", () => {
  it("maps a shelf summary to its owner, kind, count and cover uuids", () => {
    const wire = aWireShelf({
      kind: "smart",
      visibility: "public",
      book_count: 12,
      cover_uuids: ["ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0"],
      favorite: false,
    });

    expect(toShelf(wire)).toEqual({
      id: 3,
      kind: "smart",
      visibility: "public",
      name: "Winter reads",
      accent: null,
      owner: { id: 1, name: "ada", hasAvatar: false },
      bookCount: 12,
      covers: ["ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0"],
      favorite: false,
    });
  });

  it("defaults the cover uuids the server omits", () => {
    const { cover_uuids: _omitted, ...wire } = aWireShelf();

    expect(toShelf(wire).covers).toEqual([]);
  });

  it("reads a shelf an older server sends without a favorite as not favorited", () => {
    const { favorite: _omitted, ...wire } = aWireShelf();

    expect(toShelf(wire).favorite).toBe(false);
  });
});

describe("toUser", () => {
  it("maps the session user to its identity, role and avatar", () => {
    const wire = { ...WIRE_ADA, has_avatar: true };

    expect(toUser(wire)).toEqual({
      id: 1,
      username: "ada",
      name: "Ada Lovelace",
      displayName: "Ada Lovelace",
      kindleEmail: null,
      isAdmin: true,
      canUpload: true,
      canEdit: true,
      canDownload: true,
      canStartRequests: true,
      canChooseRequestVersions: true,
      requestsOn: false,
      hasAvatar: true,
      hiddenFormats: [],
      stackSeries: false,
      bookDetailScrollStops: false,
      shareStats: true,
      othersHighlights: "everyone",
      statsExclusions: [],
      impersonation: null,
    });
  });

  it("reads a session without the request permissions as neither", () => {
    const {
      can_start_requests: _start,
      can_choose_request_versions: _choose,
      ...wire
    } = WIRE_ADA;

    const user = toUser(wire);

    expect(user.canStartRequests).toBe(false);
    expect(user.canChooseRequestVersions).toBe(false);
  });

  it("reads the server's book-requests flag as requestsOn", () => {
    expect(toUser({ ...WIRE_ADA, book_requests: true }).requestsOn).toBe(true);
  });

  it("maps the admin behind an impersonation", () => {
    const wire = {
      ...WIRE_ADA,
      impersonation: {
        impersonator_id: 2,
        impersonator_name: "Grace Hopper",
        expires_at: 1_900_000_000,
      },
    };

    expect(toUser(wire).impersonation).toEqual({
      impersonatorId: 2,
      impersonatorName: "Grace Hopper",
      expiresAt: 1_900_000_000,
    });
  });

  it("carries the preferences and Kindle address the server sends", () => {
    const wire: UserSummary = {
      ...WIRE_ADA,
      hidden_formats: ["m4b"],
      stack_series: true,
      book_detail_scroll_stops: true,
      share_stats: false,
      others_highlights: "clubs",
      stats_exclusions: {
        clauses: [{ field: "tag", mode: "include", values: ["Sports"] }],
      },
      kindle_email: "ada@kindle.com",
    };

    expect(toUser(wire)).toMatchObject({
      hiddenFormats: ["m4b"],
      stackSeries: true,
      bookDetailScrollStops: true,
      shareStats: false,
      othersHighlights: "clubs",
      statsExclusions: [{ field: "tag", mode: "include", values: ["Sports"] }],
      kindleEmail: "ada@kindle.com",
    });
  });

  it("falls back to the username when there is no display name", () => {
    const wire = { ...WIRE_ADA, display_name: null };

    expect(toUser(wire)).toMatchObject({ name: "ada", displayName: null });
  });
});

describe("toPalette", () => {
  it("defaults the totals the server omits", () => {
    const { book_total: _omitted, ...wire } = aWirePalette();

    expect(toPalette(wire).totals.books).toBe(0);
  });
});

describe("the nullable read fetchers", () => {
  afterEach(() => vi.unstubAllGlobals());
  const answer = (res: Response) => {
    vi.stubGlobal("fetch", async () => res);
  };

  it("fetchReadStatus rejects with the server's text on a plain-text failure", async () => {
    answer(
      new Response("internal server error", {
        status: 500,
        headers: { "content-type": "text/plain" },
      }),
    );
    const err = await fetchReadStatus("u" as BookUuid).catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiError);
    expect(err).toMatchObject({
      status: 500,
      message: "internal server error",
    });
  });

  it("fetchReadStatus rejects a 200 body that is not a read status", async () => {
    answer(Response.json({ status: "skimmed" }));
    await expect(fetchReadStatus("u" as BookUuid)).rejects.toThrow();
  });
});

describe("filterParam", () => {
  it("encodes one include clause as the server does", () => {
    const clause: FilterClause = {
      field: "author",
      mode: "include",
      values: ["Sora Inkwell"],
    };

    expect(filterParam([clause])).toBe(
      '[{"field":"author","mode":"include","values":["Sora Inkwell"]}]',
    );
  });

  it("fixes the key order whatever order the clause was built in", () => {
    const clause: FilterClause = {
      values: ["epub"],
      mode: "exclude",
      field: "format",
    };

    expect(filterParam([clause])).toBe(
      '[{"field":"format","mode":"exclude","values":["epub"]}]',
    );
  });

  it("sends nothing for no clauses", () => {
    expect(filterParam([])).toBeUndefined();
  });
});

describe("listPollMs", () => {
  it.each([
    ["looking", REQUEST_POLL_MS],
    ["chosen", REQUEST_POLL_MS],
    ["on_its_way", REQUEST_POLL_MS],
    ["choose", false],
    ["stuck", false],
  ] as const)(
    "polls a list whose one request is %s every %s ms",
    (state, expected) => {
      expect(listPollMs([{ request: { state } }])).toBe(expected);
    },
  );

  it("polls while any one listed request is still moving", () => {
    const listed = [
      { request: { state: "ready" } },
      { request: { state: "looking" } },
    ] as const;

    expect(listPollMs(listed)).toBe(REQUEST_POLL_MS);
  });

  it("polls at the interval asked for", () => {
    expect(listPollMs([{ request: { state: "looking" } }], 10_000)).toBe(
      10_000,
    );
  });

  it("waits on a list not yet read", () => {
    expect(listPollMs(undefined)).toBe(false);
  });
});
