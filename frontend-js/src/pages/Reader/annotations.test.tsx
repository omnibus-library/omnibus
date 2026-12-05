import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, renderHook } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { BookUuid } from "../../api";
import { deferred } from "../../testing/handlers";
import { aWireHighlight } from "../../testing/wire";
import { type AnnotationBridge, useHighlights } from "./annotations";

const BOOK = "book-a" as BookUuid;

/** The hook over a fresh query client, with a bridge whose calls are recorded. */
function mount() {
  const bridge: AnnotationBridge = {
    navigate: vi.fn(),
    canNavigate: () => true,
    paint: vi.fn(),
    unpaint: vi.fn(),
    copy: vi.fn(),
  };
  const client = new QueryClient();
  const { result } = renderHook(() => useHighlights(BOOK, bridge), {
    wrapper: ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    ),
  });
  return { bridge, result };
}

/**
 * Mounts the hook over a server that takes every note PATCH, and holds one loaded row whose note
 * is rendered. `answerListWith` sets what the next list reads answer.
 */
async function holdingOneRow() {
  let listing = () =>
    Response.json([
      aWireHighlight({ id: 1, note: "old", note_html: "<p>old</p>" }),
    ]);
  vi.stubGlobal(
    "fetch",
    vi.fn(async (_url: string, init?: RequestInit) =>
      init?.method === "PATCH"
        ? new Response(null, { status: 204 })
        : listing(),
    ),
  );
  const { result } = mount();
  await act(() => result.current.load(() => false));
  const [row] = result.current.held;
  if (!row) throw new Error("the list did not load");
  return {
    result,
    row,
    answerListWith: (next: () => Response) => {
      listing = next;
    },
  };
}

describe("useHighlights", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  describe("load", () => {
    it("paints nothing and keeps the list unknown when the reader was left before the answer", async () => {
      const held = deferred();
      vi.stubGlobal(
        "fetch",
        vi.fn(async () => {
          await held.promise;
          return Response.json([aWireHighlight()]);
        }),
      );
      const { bridge, result } = mount();
      let left = false;

      const loading = result.current.load(() => left);
      left = true;
      held.release();
      await act(() => loading);

      expect(bridge.paint).not.toHaveBeenCalled();
      expect(result.current.highlights).toBe("loading");
    });
  });

  describe("saveNote", () => {
    it("shows the server's rendering of the saved note", async () => {
      const { result, row, answerListWith } = await holdingOneRow();
      answerListWith(() =>
        Response.json([
          aWireHighlight({
            id: 1,
            note: "**x**",
            note_html: "<p><strong>x</strong></p>",
          }),
        ]),
      );

      await act(() => result.current.saveNote(row, "**x**"));

      expect(result.current.held).toMatchObject([
        { id: 1, note: "**x**", noteHtml: "<p><strong>x</strong></p>" },
      ]);
    });

    it("leaves the saved note unrendered when the refetched row carries another note", async () => {
      const { result, row, answerListWith } = await holdingOneRow();
      answerListWith(() =>
        Response.json([
          aWireHighlight({
            id: 1,
            note: "older",
            note_html: "<p>older</p>",
          }),
        ]),
      );

      await act(() => result.current.saveNote(row, "**x**"));

      expect(result.current.held).toMatchObject([
        { id: 1, note: "**x**", noteHtml: null },
      ]);
    });

    it("leaves the saved note unrendered when the refetch fails", async () => {
      const { result, row, answerListWith } = await holdingOneRow();
      answerListWith(() => new Response("failed", { status: 500 }));
      act(() => result.current.setTarget({ kind: "note", highlight: row }));

      await act(() => result.current.saveNote(row, "**x**"));

      expect(result.current.held).toMatchObject([
        { id: 1, note: "**x**", noteHtml: null },
      ]);
      expect(result.current.target).toBeNull();
    });
  });
});
