import type { Highlight, HighlightColor } from "../../api";
import { HIGHLIGHT_COLORS } from "../../components/ColorChips/ColorChips";
import { count } from "../../format";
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
  /** Keeps only what no one else can see yet: select mode's "Not shared yet". */
  notShared: boolean;
};

/** The filter that keeps every highlight. */
export const NO_FILTER: HighlightFilter = {
  color: null,
  scope: "both",
  query: "",
  hasNote: false,
  notShared: false,
};

/** A spoiler as the markdown of a note the server has not rendered writes it. */
export const RAW_SPOILER = /\|\|.*?\|\|/gs;

const BLOCKS = "br, p, li, blockquote, pre, h1, h2, h3, h4, h5, h6";

/** Whitespace runs as one space, the way the page draws them, so a query can span a line break. */
const collapse = (text: string) => text.replace(/\s+/g, " ");

/** A note's text as rendered: outside any spoiler, never an attribute such as an `href`. */
function renderedText(html: string): string {
  const { body } = new DOMParser().parseFromString(html, "text/html");
  for (const spoiler of body.querySelectorAll("span.spoiler")) spoiler.remove();
  // Without a break between blocks, `<p>fire</p><p>place</p>` would read "fireplace".
  for (const block of body.querySelectorAll(BLOCKS)) block.after(" ");
  return body.textContent ?? "";
}

const noteTexts = new WeakMap<Highlight, string>();

/** What a reader sees of a highlight's note. The card shows the raw `note` until the server's rendering lands. */
function noteText(h: Highlight): string {
  let text = noteTexts.get(h);
  if (text === undefined) {
    text = collapse(
      h.noteHtml === null
        ? (h.note ?? "").replace(RAW_SPOILER, "")
        : renderedText(h.noteHtml),
    );
    noteTexts.set(h, text);
  }
  return text;
}

function matches(h: Highlight, query: string, scope: Scope): boolean {
  const inPassage =
    scope !== "notes" &&
    collapse(h.text ?? "")
      .toLowerCase()
      .includes(query);
  return (
    inPassage ||
    (scope !== "passages" && noteText(h).toLowerCase().includes(query))
  );
}

/** The highlights that pass the colour, has-a-note, not-shared and search filters, in the order given. */
export function filterHighlights(
  list: readonly Highlight[],
  filter: HighlightFilter,
): Highlight[] {
  const query = collapse(filter.query.trim()).toLowerCase();
  return list.filter(
    (h) =>
      (filter.color === null || h.color === filter.color) &&
      (!filter.hasNote || h.note !== null) &&
      (!filter.notShared || h.audience.audience === "private") &&
      (query === "" || matches(h, query, filter.scope)),
  );
}

/** The one line over a search's results: "14 matches in 7 chapters", or just the matches when no chapter holds one. */
export function matchSummary(matches: number, chapters: number | null): string {
  const found = `${matches} ${matches === 1 ? "match" : "matches"}`;
  return chapters ? `${found} in ${count(chapters, "chapter")}` : found;
}

/** By `percentThroughBook`, which places another reader's note that has no range, unknown last. */
function byPercent(a: Highlight, b: Highlight): number {
  const [x, y] = [a.percentThroughBook, b.percentThroughBook];
  if (x === y) return 0;
  if (x === null) return 1;
  return y === null ? -1 : x - y;
}

/** Spine document first (unplaced last); within one, where the range starts. */
function byPlace(a: Highlight, b: Highlight): number {
  if (a.spineIndex !== b.spineIndex) {
    if (a.spineIndex === null) return 1;
    if (b.spineIndex === null) return -1;
    return a.spineIndex - b.spineIndex;
  }
  const at = a.sortAnchor === null ? null : cfiDocSteps(a.sortAnchor);
  const bt = b.sortAnchor === null ? null : cfiDocSteps(b.sortAnchor);
  // An unreadable position sorts after the readable ones, so the order stays total; among those, by percent.
  if (at === null && bt === null) return byPercent(a, b);
  if (at === null || bt === null) return at === null ? 1 : -1;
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
