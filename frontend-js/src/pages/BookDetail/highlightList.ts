import type { Highlight, HighlightColor } from "../../api";
import { HIGHLIGHT_COLORS } from "../Reader/annotations";
import { cfiDocSteps, notAfter } from "./readout";

export type Scope = "both" | "passages" | "notes";
export type HighlightSort = "book" | "newest" | "oldest" | "color" | "notes";

export type HighlightFilter = {
  /** `null` keeps every colour. */
  color: HighlightColor | null;
  scope: Scope;
  /** An empty query keeps every highlight and ignores `scope`. */
  query: string;
  hasNote: boolean;
};

/** What a reader sees of a note: its text nodes outside any spoiler, never an attribute such as an `href`. */
function noteText(noteHtml: string | null): string {
  if (noteHtml === null) return "";
  const { body } = new DOMParser().parseFromString(noteHtml, "text/html");
  for (const spoiler of body.querySelectorAll("span.spoiler")) spoiler.remove();
  return body.textContent ?? "";
}

function matches(h: Highlight, query: string, scope: Scope): boolean {
  const inPassage =
    scope !== "notes" && (h.text ?? "").toLowerCase().includes(query);
  return (
    inPassage ||
    (scope !== "passages" && noteText(h.noteHtml).toLowerCase().includes(query))
  );
}

/** The highlights that pass the colour, has-a-note and search filters, in the order given. */
export function filterHighlights(
  list: readonly Highlight[],
  filter: HighlightFilter,
): Highlight[] {
  const query = filter.query.trim().toLowerCase();
  return list.filter(
    (h) =>
      (filter.color === null || h.color === filter.color) &&
      (!filter.hasNote || h.note !== null) &&
      (query === "" || matches(h, query, filter.scope)),
  );
}

/** Spine document first (unplaced last); within one, where the range starts. */
function byPlace(a: Highlight, b: Highlight): number {
  if (a.spineIndex !== b.spineIndex) {
    if (a.spineIndex === null) return 1;
    if (b.spineIndex === null) return -1;
    return a.spineIndex - b.spineIndex;
  }
  const at = a.anchor === null ? null : cfiDocSteps(a.anchor);
  const bt = b.anchor === null ? null : cfiDocSteps(b.anchor);
  // An unreadable position can't be ordered, so it ties and creation order decides.
  if (at === null || bt === null) return 0;
  const aFirst = notAfter(at, bt);
  return aFirst === notAfter(bt, at) ? 0 : aFirst ? -1 : 1;
}

const oldestFirst = (a: Highlight, b: Highlight) =>
  a.createdAt - b.createdAt || a.id - b.id;

const bookOrder = (a: Highlight, b: Highlight) =>
  byPlace(a, b) || oldestFirst(a, b);

const COMPARE: Record<HighlightSort, (a: Highlight, b: Highlight) => number> = {
  book: bookOrder,
  oldest: oldestFirst,
  newest: (a, b) => oldestFirst(b, a),
  color: (a, b) =>
    HIGHLIGHT_COLORS.indexOf(a.color) - HIGHLIGHT_COLORS.indexOf(b.color) ||
    bookOrder(a, b),
  notes: (a, b) =>
    Number(b.note !== null) - Number(a.note !== null) || bookOrder(a, b),
};

/** A sorted copy of the list; `list` itself is left as it was. */
export function sortHighlights(
  list: readonly Highlight[],
  sort: HighlightSort,
): Highlight[] {
  return [...list].sort(COMPARE[sort]);
}
