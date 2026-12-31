import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  type BookUuid,
  fetchScreenHighlights,
  type OthersHighlights,
  type SharedNote,
} from "../../api";
import { count } from "../../format";
import { cfiDocSteps, cfiSpineOrdinal, notAfter } from "../BookDetail/readout";
import { type SharedLine, withReader } from "./epubGlue";

// Others' highlights in the EPUB reader: which to ask the server for, which to mark, and what a
// tapped line lists. `shared-highlights.js` draws them and groups a line's notes by passage.

/** A point CFI as numbers that sort in book order: spine document, path, then the character. */
function place(cfi: string): number[] | null {
  const document = cfiSpineOrdinal(cfi);
  const path = cfiDocSteps(cfi);
  if (document === null || path === null) return null;
  const character = /:(\d+)(?:\[[^\]]*\])?\)$/.exec(cfi.trim())?.[1];
  return [document, ...path, Number(character ?? 0)];
}

/** Whether `end` lies further into the book than `fetched`, the furthest page end asked about; an unreadable place never does. */
export function endsFurther(end: string, fetched: string | null): boolean {
  const to = place(end);
  if (to === null) return false;
  const from = fetched === null ? null : place(fetched);
  return from === null || !notAfter(to, from);
}

/** The highlights `whose` marks. One shared with everyone is no club's, whoever shared it. */
export function chosenHighlights(
  notes: readonly SharedNote[],
  whose: OthersHighlights,
): SharedNote[] {
  switch (whose) {
    case "none":
      return [];
    case "clubs":
      return notes.filter((n) => n.audience === "club");
    case "everyone":
      return [...notes];
  }
}

/** What the glue draws: those with a place in the book and the words to check it by. */
const marks = (notes: readonly SharedNote[]) =>
  notes.flatMap((n) =>
    n.range === null || n.text === null
      ? []
      : [
          {
            id: n.id,
            cfi: n.range,
            createdAt: n.createdAt,
            text: n.text,
            hasNote: n.note !== null,
          },
        ],
  );

/** What a tapped line lists: its notes under their passages, then the readers who wrote none. */
export type LineList = {
  passages: { text: string; notes: SharedNote[] }[];
  /** One per reader, newest first, leaving out anyone whose note is listed. */
  others: SharedNote["author"][];
};

/** Fills a tapped line's ids from the highlights held; `null` when none of them still is. */
export function lineList(
  line: SharedLine,
  notes: readonly SharedNote[],
): LineList | null {
  const byId = new Map(notes.map((n) => [n.id, n]));
  const held = (ids: readonly number[]) =>
    ids.flatMap((id) => byId.get(id) ?? []);
  const passages = line.passages
    .map(({ text, ids }) => ({ text, notes: held(ids) }))
    .filter((p) => p.notes.length > 0);
  const named = new Set(
    passages.flatMap((p) => p.notes.map((n) => n.author.id)),
  );
  const others: SharedNote["author"][] = [];
  for (const { author } of held(line.ids)) {
    if (named.has(author.id)) continue;
    named.add(author.id);
    others.push(author);
  }
  return passages.length + others.length === 0 ? null : { passages, others };
}

/** How many readers the line of names spells out before it counts the rest. */
export const NAMED = 3;

/** "Omar, Priya, Jonah and 2 others highlighted this too"; `too` follows listed notes. */
export function othersSentence(names: readonly string[], too: boolean): string {
  const rest = names.length - NAMED;
  const spoken = [
    ...names.slice(0, NAMED),
    ...(rest > 0 ? [count(rest, "other")] : []),
  ];
  // British English leaves out the comma before "and".
  const list = new Intl.ListFormat("en-GB", { type: "conjunction" });
  return `${list.format(spoken)} highlighted this${too ? " too" : ""}`;
}

/**
 * Keeps others' highlights marked on the page: asks for them as `endCfi`, the end of the page on screen,
 * passes the furthest one asked about, and draws those `whose` includes. Best effort: nothing waits for it,
 * and a failure leaves the marks as they are until a later page asks again.
 */
export function useSharedHighlights({
  uuid,
  fileId,
  endCfi,
  whose,
}: {
  uuid: BookUuid;
  fileId: number | null;
  endCfi: string | null;
  whose: OthersHighlights;
}) {
  const [notes, setNotes] = useState<readonly SharedNote[]>([]);
  const furthest = useRef<string | null>(null);
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      withReader((glue) => glue.clearSharedHighlights());
    };
  }, []);

  useEffect(() => {
    if (whose === "none" || endCfi === null) return;
    if (!endsFurther(endCfi, furthest.current)) return;
    fetchScreenHighlights(uuid, endCfi, fileId).then(
      (found) => {
        // A slower answer for an earlier page holds less than the one already shown.
        if (!mounted.current || !endsFurther(endCfi, furthest.current)) return;
        furthest.current = endCfi;
        setNotes(found);
      },
      () => {},
    );
  }, [uuid, fileId, endCfi, whose]);

  const shown = useMemo(() => chosenHighlights(notes, whose), [notes, whose]);
  useEffect(() => {
    withReader((glue) => glue.setSharedHighlights(marks(shown)));
  }, [shown]);

  /** Tints the line of highlight `id` while its list is open; null ends it. */
  const tint = useCallback(
    (id: number | null) => withReader((glue) => glue.openSharedHighlight(id)),
    [],
  );
  return { shown, tint };
}
