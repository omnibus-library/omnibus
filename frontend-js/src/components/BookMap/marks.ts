// Marks a search's matches in place with the CSS Custom Highlight API, so the cards' text
// and their server-rendered notes are never rewritten. Where the API is missing, the
// search still filters; only the marks are lost.
import { type RefObject, useLayoutEffect } from "react";
import type { SearchScope } from "./highlightList";

/** The registry name `::highlight(book-map-match)` styles. */
export const MATCH_HIGHLIGHT = "book-map-match";

/** Where `query` starts and ends in `text`, ignoring case, each match once. */
export function matchOffsets(text: string, query: string): [number, number][] {
  const q = query.trim().toLowerCase();
  if (!q) return [];
  const hay = text.toLowerCase();
  const found: [number, number][] = [];
  for (let at = hay.indexOf(q); at >= 0; at = hay.indexOf(q, at + q.length))
    found.push([at, at + q.length]);
  return found;
}

// The text nodes a reader can see under `root`: a hidden spoiler's are left out.
function visibleText(root: Element): Text[] {
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  const nodes: Text[] = [];
  for (let n = walker.nextNode(); n; n = walker.nextNode())
    if (n instanceof Text && !n.parentElement?.closest(".spoiler"))
      nodes.push(n);
  return nodes;
}

/** The ranges of `query` in the passages and notes under `root`, as `scope` picks; `data-mark` names which each is. */
export function matchRanges(
  root: Element,
  query: string,
  scope: SearchScope,
): Range[] {
  const kinds = scope === "both" ? ["passage", "note"] : [scope.slice(0, -1)];
  const selector = kinds.map((k) => `[data-mark="${k}"]`).join(",");
  return [...root.querySelectorAll(selector)].flatMap((el) =>
    visibleText(el).flatMap((node) =>
      matchOffsets(node.data, query).map(([start, end]) => {
        const range = document.createRange();
        range.setStart(node, start);
        range.setEnd(node, end);
        return range;
      }),
    ),
  );
}

/** Marks `query` under `root` after every render, and clears the marks when it is blank or the list unmounts. */
export function useMatchMarks(
  root: RefObject<HTMLElement | null>,
  query: string,
  scope: SearchScope,
) {
  useLayoutEffect(() => {
    const registry = globalThis.CSS?.highlights;
    if (!registry || typeof globalThis.Highlight !== "function") return;
    const ranges = root.current ? matchRanges(root.current, query, scope) : [];
    if (ranges.length === 0) registry.delete(MATCH_HIGHLIGHT);
    else registry.set(MATCH_HIGHLIGHT, new globalThis.Highlight(...ranges));
  });
  useLayoutEffect(
    () => () => {
      globalThis.CSS?.highlights?.delete(MATCH_HIGHLIGHT);
    },
    [],
  );
}
