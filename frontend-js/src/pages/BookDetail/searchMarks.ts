/**
 * Marks a search's matches on the Highlights tab's cards with the CSS Custom Highlight API: Ranges over the
 * text the cards already render, so no markup is rewritten. Where the API is missing, filtering still works and
 * nothing is marked. Called by `Highlights.tsx`; styled by `::highlight(hl-search)` in `Highlights.css`.
 */
import { type RefObject, useEffect } from "react";
import type { Scope } from "./highlightList";

const MARKS = "hl-search";
const PASSAGE = ".bp-quote-front blockquote";
const NOTE = ".bp-quote-note";

const escapeRegExp = (text: string) =>
  text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

/** The text nodes under `el` that a reader sees, which is none of a spoiler's. */
function* visibleText(el: Element): Generator<Text> {
  const walk = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
  for (let node = walk.nextNode(); node; node = walk.nextNode()) {
    if (node instanceof Text && !node.parentElement?.closest("span.spoiler"))
      yield node;
  }
}

/**
 * A Range over each match of `query` in the passages and notes under `root` that `scope` names. A match
 * never spans two text nodes: runs of whitespace in the query match any run in the text, a line break included.
 */
export function matchRanges(
  root: ParentNode,
  query: string,
  scope: Scope,
): Range[] {
  const words = query.trim();
  if (words === "") return [];
  // shortcut: a match split across inline elements (<em>fi</em>re) is listed but not marked, upgrade by matching over each block's joined text nodes
  const pattern = new RegExp(escapeRegExp(words).replace(/\s+/g, "\\s+"), "gi");
  const where = [
    ...(scope === "notes" ? [] : [PASSAGE]),
    ...(scope === "passages" ? [] : [NOTE]),
  ].join(", ");
  const ranges: Range[] = [];
  for (const el of root.querySelectorAll(where)) {
    for (const node of visibleText(el)) {
      for (const found of node.data.matchAll(pattern)) {
        const range = document.createRange();
        range.setStart(node, found.index);
        range.setEnd(node, found.index + found[0].length);
        ranges.push(range);
      }
    }
  }
  return ranges;
}

/** Keeps `query`'s matches under `root` marked, re-marking as the cards under it change, and clears them on cleanup. */
export function useSearchMarks(
  root: RefObject<HTMLElement | null>,
  query: string,
  scope: Scope,
) {
  useEffect(() => {
    const el = root.current;
    const registry = globalThis.CSS?.highlights;
    if (!el || !registry || query.trim() === "") return;
    const mark = () =>
      registry.set(MARKS, new Highlight(...matchRanges(el, query, scope)));
    mark();
    const changes = new MutationObserver(mark);
    changes.observe(el, {
      childList: true,
      subtree: true,
      characterData: true,
    });
    return () => {
      changes.disconnect();
      registry.delete(MARKS);
    };
  }, [root, query, scope]);
}
