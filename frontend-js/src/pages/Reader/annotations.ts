import { useQueryClient } from "@tanstack/react-query";
import { useCallback, useState } from "react";
import {
  ApiError,
  type AudienceChoice,
  type BookUuid,
  createHighlight,
  deleteHighlight,
  fetchHighlights,
  type Highlight,
  type HighlightColor,
  recolorHighlight,
  saveHighlightNote,
  setHighlightsAudience,
} from "../../api";
import { highlightsQuery } from "../BookDetail/queries";
import { withReader } from "./epubGlue";
import { isEpubCfi } from "./start";

export const HIGHLIGHT_COLORS = [
  "amber",
  "green",
  "blue",
  "rose",
  "violet",
] as const satisfies readonly HighlightColor[];

/** How the highlight UI reaches the viewer that paints annotations: the EPUB reader's is epub.js, the PDF reader's PDF.js. */
export type AnnotationBridge = {
  /** Show the passage at `anchor`. */
  navigate(anchor: string): void;
  /** Whether this viewer can show `anchor`; a mixed book's other format's anchors can't be jumped to. */
  canNavigate(anchor: string): boolean;
  paint(anchor: string, color: HighlightColor): void;
  unpaint(anchor: string): void;
  copy(text: string): void;
};

// A Kobo highlight has no CFI and a PDF highlight a `pdf:` anchor: nothing epub.js can paint.
export const epubBridge: AnnotationBridge = {
  navigate: (anchor) => withReader((glue) => glue.display(anchor)),
  canNavigate: isEpubCfi,
  paint(anchor, color) {
    if (isEpubCfi(anchor))
      withReader((glue) => glue.addAnnotation(anchor, color));
  },
  unpaint(anchor) {
    if (isEpubCfi(anchor)) withReader((glue) => glue.removeAnnotation(anchor));
  },
  copy: (text) => withReader((glue) => glue.copyText(text)),
};

/** A passage to write a note on, or to make a quote card of. */
export type AnnotationTarget = { kind: "note" | "quote"; highlight: Highlight };

/** The book's highlights, or why there are none to show yet; the drawers never read an unknown list as an empty one. */
export type HighlightList = Highlight[] | "loading" | "failed";

const NONE: Highlight[] = [];

/**
 * A book's highlights and the note or quote panel open on one. A new highlight is painted at once
 * and unpainted again if saving it fails; `after` opens the panel the action asked for on the saved row.
 */
export function useHighlights(uuid: BookUuid, bridge: AnnotationBridge) {
  const client = useQueryClient();
  const [highlights, setHighlights] = useState<HighlightList>("loading");
  const [target, setTarget] = useState<AnnotationTarget | null>(null);

  /** A failed list never wipes rows already held. */
  const markFailed = useCallback(
    () => setHighlights((now) => (Array.isArray(now) ? now : "failed")),
    [],
  );

  /** Fetches the list and paints it; a failed fetch is `markFailed`. An answer for a reader since left (`isCancelled`) is dropped, so it can't paint another book. */
  const load = useCallback(
    async (isCancelled: () => boolean) => {
      let saved: Highlight[];
      try {
        saved = await client.fetchQuery({
          ...highlightsQuery(uuid),
          staleTime: 0,
        });
      } catch {
        if (!isCancelled()) markFailed();
        return;
      }
      if (isCancelled()) return;
      for (const h of saved)
        if (h.anchor !== null) bridge.paint(h.anchor, h.color);
      // Rows made while the list loaded are newer than the snapshot, so they stay.
      setHighlights((now) => {
        if (!Array.isArray(now)) return saved;
        const fetched = new Set(saved.map((h) => h.id));
        return [...saved, ...now.filter((h) => !fetched.has(h.id))];
      });
    },
    [client, uuid, bridge, markFailed],
  );

  /** Applies `f` to the held rows; an unknown list has none to change. */
  const mapHeld = (f: (rows: Highlight[]) => Highlight[]) =>
    setHighlights((list) => (Array.isArray(list) ? f(list) : list));

  async function create(
    passage: {
      anchor: string;
      color: HighlightColor;
      text: string;
      audience?: AudienceChoice;
    },
    after: AnnotationTarget["kind"] | null,
  ) {
    bridge.paint(passage.anchor, passage.color);
    let saved: Highlight;
    try {
      saved = await createHighlight(uuid, passage);
    } catch {
      bridge.unpaint(passage.anchor);
      return;
    }
    // The row just made is known even when the list isn't.
    setHighlights((list) => (Array.isArray(list) ? [...list, saved] : [saved]));
    if (after) setTarget({ kind: after, highlight: saved });
  }

  /** Saves the note (blank removes it) and closes the composer; a failed save leaves it open. */
  async function saveNote(highlight: Highlight, draft: string) {
    const note = draft.trim() || null;
    try {
      await saveHighlightNote(highlight.id, note);
    } catch {
      return;
    }
    // The old note's html must not show under the new note while the server renders it.
    mapHeld((list) =>
      list.map((h) =>
        h.id === highlight.id ? { ...h, note, noteHtml: null } : h,
      ),
    );
    setTarget(null);
    await adoptRendering(highlight.id);
  }

  /** Takes the server's rendering of a saved note onto its held row, unless the note was changed again meanwhile; a failed read leaves the note shown as written. */
  async function adoptRendering(id: number) {
    let saved: Highlight[];
    try {
      // Not `fetchQuery`: it joins a list read already in flight, which a save made since may have outdated.
      saved = await fetchHighlights(uuid);
    } catch {
      return;
    }
    const fetched = saved.find((h) => h.id === id);
    if (fetched === undefined) return;
    mapHeld((list) =>
      list.map((h) =>
        h.id === id && h.note === fetched.note
          ? { ...h, noteHtml: fetched.noteHtml }
          : h,
      ),
    );
  }

  /** Recolors a passage once the server has it, so a refused change leaves the row and the painted color as they were. */
  async function recolor(highlight: Highlight, color: HighlightColor) {
    if (color === highlight.color) return;
    try {
      await recolorHighlight(highlight.id, color);
    } catch {
      return;
    }
    if (highlight.anchor !== null) {
      bridge.unpaint(highlight.anchor);
      bridge.paint(highlight.anchor, color);
    }
    mapHeld((list) =>
      list.map((h) => (h.id === highlight.id ? { ...h, color } : h)),
    );
  }

  /** Deletes a passage and unpaints it; a refused delete keeps both. */
  async function remove(highlight: Highlight) {
    try {
      await deleteHighlight(highlight.id);
    } catch {
      return;
    }
    if (highlight.anchor !== null) bridge.unpaint(highlight.anchor);
    mapHeld((list) => list.filter((h) => h.id !== highlight.id));
  }

  /** Gives the passages `ids` one audience, all or none; resolves to the server's refusal, or null once they're shared. */
  async function share(
    ids: readonly number[],
    audience: AudienceChoice,
  ): Promise<string | null> {
    try {
      await setHighlightsAudience([...ids], audience);
    } catch (e) {
      return e instanceof ApiError ? e.message : "Couldn’t reach the server.";
    }
    const picked = new Set(ids);
    mapHeld((list) =>
      list.map((h) => (picked.has(h.id) ? { ...h, audience } : h)),
    );
    return null;
  }

  /** What the drawers' rows need; the reader supplies how a tool closes and where focus returns. */
  const rowActions = (onClose: () => void, refocus: () => void) => ({
    bridge,
    onRecolor: recolor,
    onDelete: async (highlight: Highlight) => {
      await remove(highlight);
      // The delete button was the focus; the reader's root is where Escape is heard.
      refocus();
    },
    onQuote(highlight: Highlight) {
      setTarget({ kind: "quote", highlight });
      onClose();
    },
    onEditNote(highlight: Highlight) {
      setTarget({ kind: "note", highlight });
      onClose();
    },
    onClose,
  });

  return {
    highlights,
    /** The held rows, `[]` while there are none: what the badge, the painter and the tap hook read. */
    held: Array.isArray(highlights) ? highlights : NONE,
    target,
    setTarget,
    load,
    markFailed,
    create,
    saveNote,
    share,
    rowActions,
  };
}
