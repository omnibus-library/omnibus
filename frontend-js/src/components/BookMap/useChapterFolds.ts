import { useState } from "react";
import { type ColumnGroup, initialOpenChapters } from "./bookMap";

type Folds = {
  lead: Set<number>;
  open: Set<number>;
  foldOpen: boolean;
  /** The chapters that had notes when the rule last looked, so a newcomer can be told apart. */
  seen: Set<number>;
};

const keysOf = (groups: readonly ColumnGroup<unknown>[]) =>
  new Set(groups.map((g) => g.key));

// Chapters that gain their first notes while every chapter leads join the lead open; the reader's toggles stay.
// Judged before they arrive, so the note that tips the total past the rule isn't folded away alone.
function welcome(folds: Folds, fresh: readonly number[]): Folds {
  const seen = new Set([...folds.seen, ...fresh]);
  const everyLeads = [...folds.seen].every((k) => folds.lead.has(k));
  if (!everyLeads) return { ...folds, seen };
  return {
    ...folds,
    seen,
    lead: new Set([...folds.lead, ...fresh]),
    open: new Set([...folds.open, ...fresh]),
  };
}

/**
 * Which chapter rows are open. The open-chapter rule picks them when the notes first arrive and
 * again when a search is cleared, never on a keystroke; while every chapter is open, a chapter
 * whose first notes come later opens too. While searching every matching chapter is open unless
 * the reader closes it, and those choices hold until the search clears.
 */
export function useChapterFolds(
  groups: readonly ColumnGroup<unknown>[] | null,
  position: number | null,
  searching: boolean,
) {
  const rule = (): Folds => {
    const lead = initialOpenChapters(groups ?? [], position);
    return {
      lead,
      open: new Set(lead),
      foldOpen: false,
      seen: keysOf(groups ?? []),
    };
  };
  const [folds, setFolds] = useState<Folds | null>(null);
  const [closedInSearch, setClosedInSearch] = useState<Set<number>>(new Set());
  const [wasSearching, setWasSearching] = useState(searching);
  // Derived on render, so the first paint already has the rule's chapters open.
  if (groups !== null && folds === null) setFolds(rule());
  else if (groups !== null && folds !== null) {
    const fresh = groups.map((g) => g.key).filter((k) => !folds.seen.has(k));
    if (fresh.length > 0) setFolds(welcome(folds, fresh));
  }
  if (searching !== wasSearching) {
    setWasSearching(searching);
    setClosedInSearch(new Set());
    if (!searching && groups !== null) setFolds(rule());
  }
  const current = folds ?? {
    lead: new Set<number>(),
    open: new Set<number>(),
    foldOpen: false,
    seen: new Set<number>(),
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
