import { type ReactNode, useId } from "react";
import type { Highlight } from "../../api";
import { ChevronRightGlyph } from "../../components/Glyphs/Glyphs";
import { count, plural } from "../../format";
import { ColorSegments } from "./BookMapView";
import { type BookMap, chapterLabel, type MapColumn } from "./bookMap";

/** What a row opens by: a chapter's 0-based column, or one of the groups after the chapters. */
export type RowKey = number | "pdfPages" | "unplaced";

/**
 * The By chapter list: the chapters with highlights, each a row that opens to its cards. When the open
 * rule leaves one chapter open it leads and the rest fold into one row, then come the chapters with nothing yet.
 */
export function ChapterRows({
  map,
  rows,
  readingColumn,
  open,
  onToggle,
  foldOpen,
  onFold,
  filtered,
  card,
}: {
  map: BookMap;
  /** `chapterRows`' answer for the open rule's choice. */
  rows: { lead: MapColumn[]; folded: MapColumn[] };
  /** The column the reader is in, if known. */
  readingColumn: number | null;
  open: ReadonlySet<RowKey>;
  onToggle: (key: RowKey) => void;
  foldOpen: boolean;
  onFold: () => void;
  /** A colour or a search narrows the list, so a chapter without highlights may only be one the filter hides. */
  filtered: boolean;
  card: (h: Highlight) => ReactNode;
}) {
  const id = useId();
  const row = (
    key: RowKey,
    title: string,
    highlights: readonly Highlight[],
  ) => (
    <Row
      key={key}
      id={`${id}-${key}`}
      chapter={typeof key === "number" ? key : undefined}
      title={title}
      highlights={highlights}
      open={open.has(key)}
      reading={key === readingColumn}
      onToggle={() => onToggle(key)}
      card={card}
    />
  );
  const foldedHighlights = rows.folded.reduce(
    (sum, c) => sum + c.highlights.length,
    0,
  );
  const empty = map.columns.filter((c) => c.highlights.length === 0).length;
  return (
    <div className="cr" data-testid="highlights-list">
      {rows.lead.map((c) => row(c.index, c.title, c.highlights))}
      {rows.folded.length > 0 && (
        <button
          type="button"
          className="cr-fold"
          aria-expanded={foldOpen}
          onClick={onFold}
        >
          <span>
            {count(rows.folded.length, "other chapter")} ·{" "}
            {count(foldedHighlights, "highlight")}
          </span>
          <span className="cr-fold-action">{foldOpen ? "Hide" : "Show"}</span>
        </button>
      )}
      {foldOpen && rows.folded.map((c) => row(c.index, c.title, c.highlights))}
      {empty > 0 && !filtered && (
        <p className="cr-more" data-testid="chapters-without-highlights">
          {empty} more chapter{plural(empty)}, no highlights yet
        </p>
      )}
      {map.pdfPages.length > 0 && row("pdfPages", "PDF pages", map.pdfPages)}
      {map.unplaced.length > 0 && row("unplaced", "Unplaced", map.unplaced)}
    </div>
  );
}

function Row({
  id,
  chapter,
  title,
  highlights,
  open,
  reading,
  onToggle,
  card,
}: {
  id: string;
  /** The column this row is, which a jump from the map finds it by. */
  chapter: number | undefined;
  title: string;
  highlights: readonly Highlight[];
  open: boolean;
  reading: boolean;
  onToggle: () => void;
  card: (h: Highlight) => ReactNode;
}) {
  const cards = `${id}-cards`;
  return (
    <div className="cr-row" data-testid="chapter-row" data-chapter={chapter}>
      <h3>
        <button
          type="button"
          className="cr-toggle"
          aria-label={chapterLabel(title, highlights.length)}
          aria-describedby={reading ? `${id}-now` : undefined}
          aria-expanded={open}
          aria-controls={open ? cards : undefined}
          onClick={onToggle}
        >
          <span className="cr-chevron" aria-hidden="true">
            <ChevronRightGlyph />
          </span>
          <span className="cr-title">{title}</span>
          {reading && (
            <span className="cr-now" id={`${id}-now`}>
              Reading now
            </span>
          )}
          <span className="cr-mix" aria-hidden="true">
            <ColorSegments highlights={highlights} />
          </span>
          <span className="cr-count">{highlights.length}</span>
        </button>
      </h3>
      {open && (
        <ul id={cards} className="bp-quote-list cr-cards">
          {highlights.map(card)}
        </ul>
      )}
    </div>
  );
}
