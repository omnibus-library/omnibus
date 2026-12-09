import { useState } from "react";
import { type ColumnGroup, initialOpenChapters } from "./bookMap";

type Folds = { lead: Set<number>; open: Set<number>; foldOpen: boolean };

/**
 * Which chapter rows are open. The open-chapter rule picks them when the notes first arrive and
 * again when a search is cleared, never on a keystroke; while searching every matching chapter
 * is open unless the reader closes it, and those choices hold until the search clears.
 */
export function useChapterFolds(
  groups: readonly ColumnGroup<unknown>[] | null,
  position: number | null,
  searching: boolean,
) {
  const rule = (): Folds => {
    const lead = initialOpenChapters(groups ?? [], position);
    return { lead, open: new Set(lead), foldOpen: false };
  };
  const [folds, setFolds] = useState<Folds | null>(null);
  const [closedInSearch, setClosedInSearch] = useState<Set<number>>(new Set());
  const [wasSearching, setWasSearching] = useState(searching);
  // Derived on render, so the first paint already has the rule's chapters open.
  if (groups !== null && folds === null) setFolds(rule());
  if (searching !== wasSearching) {
    setWasSearching(searching);
    setClosedInSearch(new Set());
    if (!searching && groups !== null) setFolds(rule());
  }
  const current = folds ?? {
    lead: new Set<number>(),
    open: new Set<number>(),
    foldOpen: false,
  };
  const flip = (set: Set<number>, key: number) => {
    const next = new Set(set);
    if (!next.delete(key)) next.add(key);
    return next;
  };
  return {
    lead: current.lead,
    foldOpen: current.foldOpen,
    isOpen: (key: number) =>
      searching ? !closedInSearch.has(key) : current.open.has(key),
    toggle: (key: number) =>
      searching
        ? setClosedInSearch(flip(closedInSearch, key))
        : setFolds({ ...current, open: flip(current.open, key) }),
    setFoldOpen: (foldOpen: boolean) => setFolds({ ...current, foldOpen }),
    /** Opens `key` and the fold it may sit in, as a jump from the map does. */
    reveal: (key: number) => {
      if (searching) {
        const next = new Set(closedInSearch);
        next.delete(key);
        setClosedInSearch(next);
      } else
        setFolds({
          ...current,
          open: new Set([...current.open, key]),
          foldOpen: current.foldOpen || !current.lead.has(key),
        });
    },
    expandAll: (keys: readonly number[]) =>
      searching
        ? setClosedInSearch(new Set())
        : setFolds({ ...current, open: new Set(keys), foldOpen: true }),
    collapseAll: (keys: readonly number[]) =>
      searching
        ? setClosedInSearch(new Set(keys))
        : setFolds({ ...current, open: new Set() }),
  };
}
