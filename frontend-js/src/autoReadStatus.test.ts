import { renderHook, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { setupServer } from "msw/node";
import {
  afterAll,
  afterEach,
  beforeAll,
  describe,
  expect,
  it,
  vi,
} from "vitest";
import type { BookUuid, ReadStatusValue } from "./api";
import {
  applyAutoReadStatus,
  autoTransition,
  useAutoReadStatus,
} from "./autoReadStatus";
import { deferred } from "./testing/handlers";
import { aWireReadStatus } from "./testing/wire";

const BOOK = "book-a" as BookUuid;

describe("autoTransition", () => {
  // Each status turning onto the end, opening at the end, and away from the end.
  it.each([
    ["unread", "finished", "reading", "reading"],
    ["want_to_read", "finished", null, null],
    ["reading", "finished", null, null],
    ["rereading", "finished", null, null],
    ["finished", null, null, null],
    ["dnf", "finished", null, null],
  ] as const)(
    "moves %s to %s at the end it turned onto, %s at the end it opened at, %s away from it",
    (current, turnedOnto, openedAt, away) => {
      expect(autoTransition(current, true, false)).toBe(turnedOnto);
      expect(autoTransition(current, true, true)).toBe(openedAt);
      expect(autoTransition(current, false, false)).toBe(away);
    },
  );
});

describe("useAutoReadStatus", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("lets the server store finished last when reading is still in flight", async () => {
    const held = deferred();
    const stored: string[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (_url: string, init?: RequestInit) => {
        if (init?.method !== "PUT") return Response.json(null);
        const { reading_status: status } = JSON.parse(String(init.body));
        if (status === "reading") await held.promise;
        stored.push(status);
        return Response.json(aWireReadStatus({ status }));
      }),
    );

    const { rerender } = renderHook(
      ({ atEnd }: { atEnd: boolean | null }) => useAutoReadStatus(BOOK, atEnd),
      { initialProps: { atEnd: false } },
    );
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(2));
    rerender({ atEnd: true });
    held.release();

    await waitFor(() => expect(stored).toEqual(["reading", "finished"]));
  });
});

describe("useAutoReadStatus at the end", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  /** A server holding `stored`; returns the statuses it was sent. */
  function serve(stored: ReadStatusValue) {
    const puts: string[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (_url: string, init?: RequestInit) => {
        if (init?.method !== "PUT") {
          return Response.json(aWireReadStatus({ reading_status: stored }));
        }
        const { reading_status } = JSON.parse(String(init.body));
        puts.push(reading_status);
        return Response.json(aWireReadStatus({ reading_status }));
      }),
    );
    return puts;
  }

  it("marks an unread book that opens at its end reading, never finished", async () => {
    const puts = serve("unread");
    const { rerender } = renderHook(
      ({ atEnd }: { atEnd: boolean | null }) => useAutoReadStatus(BOOK, atEnd),
      { initialProps: { atEnd: null as boolean | null } },
    );
    rerender({ atEnd: true });

    await waitFor(() => expect(puts).toEqual(["reading"]));
  });

  it("writes nothing for a book that opens at its end", async () => {
    const puts = serve("rereading");
    const { rerender } = renderHook(
      ({ atEnd }: { atEnd: boolean | null }) => useAutoReadStatus(BOOK, atEnd),
      { initialProps: { atEnd: null as boolean | null } },
    );
    rerender({ atEnd: true });
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));
    await new Promise((done) => setTimeout(done, 20));

    expect(puts).toEqual([]);
  });

  it("finishes a book once the reader leaves the end and turns back onto it", async () => {
    const puts = serve("rereading");
    const { rerender } = renderHook(
      ({ atEnd }: { atEnd: boolean | null }) => useAutoReadStatus(BOOK, atEnd),
      { initialProps: { atEnd: true } },
    );
    await waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));
    rerender({ atEnd: false });
    rerender({ atEnd: true });

    await waitFor(() => expect(puts).toEqual(["finished"]));
  });
});

describe("applyAutoReadStatus", () => {
  const server = setupServer();
  beforeAll(() => server.listen({ onUnhandledFrame: "error" }));
  afterEach(() => server.resetHandlers());
  afterAll(() => server.close());

  /** A server holding `stored` (or failing the read); returns the PUT bodies it was sent. */
  function serve(stored: "unread" | "finished" | "failed") {
    const puts: unknown[] = [];
    server.use(
      http.get("/api/read-status/:uuid", () =>
        stored === "failed"
          ? new HttpResponse("no", { status: 500 })
          : HttpResponse.json(
              stored === "unread" ? null : aWireReadStatus({ status: stored }),
            ),
      ),
      http.put("/api/read-status", async ({ request }) => {
        puts.push(await request.json());
        return HttpResponse.json(aWireReadStatus({ status: "reading" }));
      }),
    );
    return puts;
  }

  it("marks a book with no status reading on its first play", async () => {
    const puts = serve("unread");

    await applyAutoReadStatus(BOOK, false);

    expect(puts).toEqual([
      expect.objectContaining({
        book_uuid: BOOK,
        reading_status: "reading",
        status: "reading",
      }),
    ]);
  });

  it("writes nothing when the status could not be read, so finished is never downgraded", async () => {
    const puts = serve("failed");

    await applyAutoReadStatus(BOOK, false);

    expect(puts).toEqual([]);
  });

  it("marks a book finished at its end", async () => {
    const puts = serve("unread");

    await applyAutoReadStatus(BOOK, true);

    expect(puts).toEqual([
      expect.objectContaining({
        book_uuid: BOOK,
        reading_status: "finished",
        status: "finished",
      }),
    ]);
  });

  it("ends at finished when the end comes while the first play's reading write is still in flight", async () => {
    const held = deferred();
    let stored: ReadStatusValue | null = null;
    server.use(
      http.get("/api/read-status/:uuid", () =>
        HttpResponse.json(
          stored ? aWireReadStatus({ reading_status: stored }) : null,
        ),
      ),
      http.put("/api/read-status", async ({ request }) => {
        const { reading_status: status } = (await request.json()) as {
          reading_status: ReadStatusValue;
        };
        if (status === "reading") await held.promise;
        stored = status;
        return HttpResponse.json(aWireReadStatus({ status: "reading" }));
      }),
    );

    const start = applyAutoReadStatus(BOOK, false);
    const end = applyAutoReadStatus(BOOK, true);
    setTimeout(held.release, 50);
    await Promise.all([start, end]);

    expect(stored).toBe("finished");
  });

  it("leaves a finished book finished at its end", async () => {
    const puts = serve("finished");

    await applyAutoReadStatus(BOOK, true);

    expect(puts).toEqual([]);
  });
});
