import { QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, render, waitFor } from "@testing-library/react";
import { HttpResponse, http } from "msw";
import { setupServer } from "msw/node";
import {
  afterAll,
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from "vitest";
import type { BookUuid } from "../api";
import { bookQuery } from "../pages/BookDetail/queries";
import { harnessClient } from "../testing/AppHarness";
import {
  type ListenWrite,
  listenHandlers,
  TEN_MINUTES_IN,
  twoFiles,
  wrote,
} from "../testing/audioHandlers";
import { deferred } from "../testing/handlers";
import { aWireBook, aWireHlsManifest } from "../testing/wire";
import {
  type Playback,
  PlaybackProvider,
  usePlayback,
  useReleasePlayback,
} from "./PlaybackProvider";

const { loadHls } = vi.hoisted(() => ({ loadHls: vi.fn() }));
vi.mock("./loadHls", () => ({ loadHls }));

const UUID = "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0" as BookUuid;
const BOOK = aWireBook({ formats: ["M4B"] });

const server = setupServer();
beforeAll(() => server.listen({ onUnhandledFrame: "error" }));
afterAll(() => server.close());

const writes: ListenWrite[] = [];
beforeEach(() => {
  writes.length = 0;
  loadHls.mockRejectedValue(new Error("hls.js is blocked"));
  server.use(...listenHandlers(BOOK, { writes, row: TEN_MINUTES_IN }));
});

afterEach(() => {
  server.resetHandlers();
  vi.restoreAllMocks();
});

let player: Playback;
let release: () => Promise<void>;
function Probe() {
  player = usePlayback();
  release = useReleasePlayback();
  return null;
}

function mount() {
  const client = harnessClient();
  render(
    <QueryClientProvider client={client}>
      <PlaybackProvider>
        <Probe />
      </PlaybackProvider>
    </QueryClientProvider>,
  );
  return client;
}

const audio = () => {
  const el = document.querySelector("audio");
  if (!el) throw new Error("no <audio> rendered");
  return el;
};

describe("PlaybackProvider", () => {
  describe("boot", () => {
    it("fails when the saved position cannot be read, rather than starting from 0", async () => {
      server.use(
        http.get(
          "/api/progress/:uuid",
          () => new HttpResponse("no", { status: 500 }),
        ),
      );
      mount();

      act(() => player.open(UUID, null));

      await waitFor(() => expect(player.failed).toBe(true));
      expect(player.ready).toBe(false);
    });

    it("boots again when the book that failed is opened again", async () => {
      server.use(
        http.get(
          "/api/progress/:uuid",
          () => new HttpResponse("no", { status: 500 }),
          { once: true },
        ),
      );
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.failed).toBe(true));

      act(() => player.open(UUID, null));

      await waitFor(() => expect(player.ready).toBe(true));
      expect(player.failed).toBe(false);
    });

    it("hands an hls stream to a native player when hls.js cannot load", async () => {
      vi.spyOn(HTMLMediaElement.prototype, "canPlayType").mockReturnValue(
        "maybe",
      );
      server.use(
        ...listenHandlers(BOOK, {
          writes,
          manifest: aWireHlsManifest(),
          state: "ready",
        }),
      );
      mount();

      act(() => player.open(UUID, null));

      await waitFor(() => expect(player.ready).toBe(true));
      expect(player.failed).toBe(false);
      expect(audio().getAttribute("src")).toContain("playlist.m3u8");
    });

    it("fails and stops, saving no position, when the hls stream dies mid-play", async () => {
      const errors: ((event: string, data: { fatal?: boolean }) => void)[] = [];
      loadHls.mockResolvedValue(
        class {
          static isSupported = () => true;
          static Events = { ERROR: "hlsError" };
          loadSource() {}
          attachMedia() {}
          destroy() {}
          on(_event: string, handler: (typeof errors)[number]) {
            errors.push(handler);
          }
        },
      );
      server.use(
        ...listenHandlers(BOOK, {
          writes,
          manifest: aWireHlsManifest(),
          state: "ready",
        }),
      );
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));
      act(() => {
        audio().dispatchEvent(new Event("play"));
      });

      act(() => errors[0]?.("hlsError", { fatal: true }));

      expect(player.failed).toBe(true);
      expect(player.playing).toBe(false);
      expect(wrote(writes, "POST /api/progress")).toEqual([]);
    });

    it("keeps the speed the listener picks while the server's is still on its way", async () => {
      let release = () => {};
      const held = new Promise<void>((resolve) => {
        release = resolve;
      });
      server.use(
        http.get("/api/audiobooks/:uuid/playback-rate", async () => {
          await held;
          return HttpResponse.json({
            book_uuid: UUID,
            playback_rate: 2,
            updated_at: 1_760_000_000,
          });
        }),
      );
      mount();
      act(() => player.open(UUID, null));

      act(() => player.setRate(1.5));
      release();

      await waitFor(() => expect(player.ready).toBe(true));
      expect(player.rate).toBe(1.5);
    });

    it("starts the audio immersive reading docks at the word the reading position was matched to", async () => {
      // Immersive opens the dock with no file picked; follow is on and the map matched the word.
      server.use(
        ...listenHandlers(BOOK, {
          writes,
          row: TEN_MINUTES_IN,
          resume: {
            state: "candidate",
            follow: true,
            candidate: {
              target: "audio",
              source_format: "epub",
              confidence: "user_anchored",
              word_matched: true,
              book_file_id: 917,
              audio_position_seconds: 1234.56,
              source_client_updated_at: 1_760_000_000,
              source_ahead: true,
            },
          },
        }),
      );
      mount();

      act(() => player.open(UUID, null));

      await waitFor(() => expect(player.loadedFileId).toBe(917));
      // The word's exact start, not the saved ten minutes and not rounded to a chapter.
      expect(player.elapsed).toBe(1234.56);
    });

    it("keeps playing when a link names the file already playing", async () => {
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.loadedFileId).toBe(917));
      await waitFor(() => expect(player.ready).toBe(true));

      act(() => player.open(UUID, 917));

      expect(player.ready).toBe(true);
    });
  });

  describe("volume", () => {
    it.each([
      [1.5, 1],
      [-0.2, 0],
    ])("keeps %s in range as %s, on the element too", (asked, kept) => {
      mount();

      act(() => player.setVolume(asked));

      expect(player.volume).toBe(kept);
      expect(audio().volume).toBe(kept);
    });
  });

  describe("while a transcode is preparing", () => {
    it("ignores play and skip, so nothing is saved over the resume position", async () => {
      const play = vi.spyOn(HTMLMediaElement.prototype, "play");
      server.use(
        ...listenHandlers(BOOK, {
          writes,
          row: TEN_MINUTES_IN,
          manifest: aWireHlsManifest(),
          state: "preparing",
        }),
      );
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.loadedFileId).toBe(917));

      act(() => {
        player.skip(-30);
        player.toggle();
      });

      expect(localStorage.getItem(`omn.listening::${UUID}`)).toBeNull();
      expect(play).not.toHaveBeenCalled();
    });
  });

  describe("sleep timer", () => {
    it("keeps counting across another file of the same book", async () => {
      server.use(twoFiles([]));
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.loadedFileId).toBe(917));
      act(() => player.sleepFor(900));

      act(() => player.open(UUID, 918));

      await waitFor(() => expect(player.loadedFileId).toBe(918));
      expect(player.sleep.remaining).not.toBeNull();
    });

    it("turns an end-of-chapter timer off on another file of the same book, as its anchor is the old file's", async () => {
      server.use(twoFiles([]));
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));
      act(() => player.sleepAtChapterEnd());
      expect(player.sleep.choice.kind).toBe("endOfChapter");

      act(() => player.open(UUID, 918));

      await waitFor(() => expect(player.loadedFileId).toBe(918));
      expect(player.sleep.choice.kind).toBe("off");
    });

    it("is cancelled when another book opens", async () => {
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));
      act(() => player.sleepFor(900));

      act(() => player.open("another-book" as BookUuid, null));

      expect(player.sleep.remaining).toBeNull();
    });
  });

  describe("book", () => {
    it("follows the cached book, so an edit reaches the dock", async () => {
      const client = mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.book.status).toBe("ready"));

      act(() =>
        client.setQueryData(bookQuery(UUID).queryKey, (book) =>
          book ? { ...book, title: "Renamed" } : book,
        ),
      );

      await waitFor(() =>
        expect(player.book).toMatchObject({
          status: "ready",
          book: { title: "Renamed" },
        }),
      );
    });

    it("stops playing a book that is deleted or merged away, as the dock can no longer show it", async () => {
      const client = mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));
      const pause = vi.spyOn(audio(), "pause");

      act(() => client.setQueryData(bookQuery(UUID).queryKey, null));

      await waitFor(() => expect(pause).toHaveBeenCalled());
      expect(audio().getAttribute("src")).toBeNull();
    });

    it("marks the read status, shelves and series progress stale, and not the edit form, once the first play writes its read status", async () => {
      const client = mount();
      const key = ["book", UUID, "readStatus"];
      const shelves = ["book", UUID, "shelves"];
      const edit = ["book", UUID, "edit"];
      const seriesReading = ["series", "reading"];
      const seriesPage = ["series", 4];
      client.setQueryData(key, null);
      client.setQueryData(shelves, null);
      client.setQueryData(edit, null);
      client.setQueryData(seriesReading, []);
      client.setQueryData(seriesPage, null);
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));

      act(() => {
        audio().dispatchEvent(new Event("play"));
      });

      await waitFor(() =>
        expect(client.getQueryState(key)?.isInvalidated).toBe(true),
      );
      expect(client.getQueryState(shelves)?.isInvalidated).toBe(true);
      expect(client.getQueryState(seriesReading)?.isInvalidated).toBe(true);
      expect(client.getQueryState(seriesPage)?.isInvalidated).toBe(true);
      expect(client.getQueryState(edit)?.isInvalidated).toBe(false);
      expect(wrote(writes, "PUT /api/read-status")).toEqual([
        expect.objectContaining({
          book_uuid: UUID,
          reading_status: "reading",
          status: "reading",
        }),
      ]);
    });
  });

  describe("the end of the book", () => {
    const finishes = () =>
      wrote(writes, "PUT /api/read-status").filter(
        (body) =>
          (body as { reading_status: string }).reading_status === "finished",
      );

    it("writes no finish when a book booted at its end ends at once, as an unticked reread does", async () => {
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));

      act(() => {
        audio().dispatchEvent(new Event("play"));
        audio().dispatchEvent(new Event("ended"));
      });
      await waitFor(() =>
        expect(wrote(writes, "PUT /api/read-status")).toHaveLength(1),
      );
      await new Promise((resolve) => setTimeout(resolve, 50));

      expect(finishes()).toEqual([]);
    });

    it("finishes a book once playback moved before its end", async () => {
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));
      act(() => {
        player.seek(10_700);
        player.seek(10_795);
      });

      act(() => {
        audio().dispatchEvent(new Event("ended"));
      });

      await waitFor(() =>
        expect(finishes()).toEqual([
          expect.objectContaining({ book_uuid: UUID }),
        ]),
      );
    });
  });

  describe("unmount", () => {
    it("sends none of the position saves still queued, as the next account would send them", async () => {
      const held = deferred();
      const arrived: number[] = [];
      const sent: number[] = [];
      server.use(
        http.post("/api/progress", async ({ request }) => {
          const body = (await request.json()) as {
            audio_position_seconds: number;
          };
          arrived.push(body.audio_position_seconds);
          if (body.audio_position_seconds === 100) await held.promise;
          sent.push(body.audio_position_seconds);
          return HttpResponse.json({});
        }),
      );
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));
      act(() => player.seek(100));
      act(() => player.seek(200));
      await waitFor(() => expect(arrived).toEqual([100]));

      cleanup();
      held.release();

      await waitFor(() => expect(sent).toEqual([100]));
      await new Promise((resolve) => setTimeout(resolve, 50));
      expect(sent).toEqual([100]);
    });
  });

  describe("flush", () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: ["Date"] });
      vi.setSystemTime(1_760_000_000_000);
    });

    afterEach(() => {
      // Unmount on the faked clock: on the real one a still-playing player reports a stretch the next test's handlers record.
      cleanup();
      vi.useRealTimers();
    });

    async function playing() {
      mount();
      act(() => player.open(UUID, null));
      await waitFor(() => expect(player.ready).toBe(true));
      act(() => {
        audio().dispatchEvent(new Event("play"));
      });
      await waitFor(() => expect(player.playing).toBe(true));
    }

    it("reports the open stretch and the position, here and on the server", async () => {
      await playing();
      vi.setSystemTime(1_760_000_006_000);

      await act(() => player.flush());

      expect(wrote(writes, "POST /api/progress/sessions")).toMatchObject([
        [{ book_uuid: UUID, started_at: 1_760_000_000, progress_units: 6 }],
      ]);
      expect(wrote(writes, "POST /api/progress")).toEqual([
        {
          book_uuid: UUID,
          format: "audio",
          audio_position_seconds: 600,
          book_file_id: 917,
        },
      ]);
      expect(localStorage.getItem(`omn.listening::${UUID}`)).toBe("600");
    });

    it("reports the stretch, then stops the player so a switch of account is not written to", async () => {
      await playing();
      vi.setSystemTime(1_760_000_006_000);
      await act(() => release());
      expect(wrote(writes, "POST /api/progress/sessions")).toHaveLength(1);

      vi.setSystemTime(1_760_000_126_000);
      act(() => {
        audio().dispatchEvent(new Event("pause"));
      });
      await new Promise((resolve) => setTimeout(resolve, 50));

      expect(player.playing).toBe(false);
      expect(player.ready).toBe(false);
      expect(wrote(writes, "POST /api/progress/sessions")).toHaveLength(1);
      expect(wrote(writes, "POST /api/progress")).toHaveLength(1);
    });

    it("keeps reporting the listening that goes on after it, as a failed logout leaves the player playing", async () => {
      await playing();
      vi.setSystemTime(1_760_000_006_000);
      await act(() => player.flush());

      vi.setSystemTime(1_760_000_126_000);
      act(() => {
        audio().dispatchEvent(new Event("pause"));
      });

      await waitFor(() =>
        expect(wrote(writes, "POST /api/progress/sessions")).toHaveLength(2),
      );
    });
  });
});
