import { type ReactNode, useId } from "react";
import type { ClubPerson, Highlight } from "../../api";
import { ChevronRightGlyph } from "../../components/Glyphs/Glyphs";
import { count, plural } from "../../format";
import { AvatarStack, ColorSegments } from "./BookMapView";
import {
  type BookMap,
  chapterLabel,
  columnAuthors,
  type MapColumn,
  type Noun,
} from "./bookMap";
import { matchSummary, sortHighlights } from "./highlightList";

/** What a row calls the other readers' notes in it: a club's on its Notes tab, any shared with you on a book's. */
export type TheirNoun = "club note" | "shared note";

/** What a row opens by: a chapter's 0-based column, or one of the groups after the chapters. */
export type RowKey = number | "pdfPages" | "unplaced";

/** Select mode's ticks, which a row's box reads and sets for every highlight it shows. */
export type RowTicks = {
  ticked: ReadonlySet<number>;
  onTick: (ids: readonly number[], on: boolean) => void;
  /** Each row's highlights before any filter, so a box shows part-ticked while a filter hides some. */
  totals: ReadonlyMap<RowKey, number>;
};

/**
 * The By chapter list: the chapters with highlights or other readers' notes, each a row that opens to its
 * cards. When the open rule leaves one chapter open it leads and the rest fold into one row, then come the
 * chapters with nothing yet.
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
  searching,
  card,
  authors,
  theirNoun,
  noun,
  ticks,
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
  /** A search is in force, so each row counts its matches rather than its highlights. */
  searching: boolean;
  card: (h: Highlight) => ReactNode;
  /** Other readers' notes' authors, by highlight id. */
  authors: ReadonlyMap<number, ClubPerson>;
  theirNoun: TheirNoun;
  noun: Noun;
  /** Set in select mode. */
  ticks?: RowTicks;
}) {
  const id = useId();
  const row = (
    key: RowKey,
    title: string,
    highlights: readonly Highlight[],
    column?: MapColumn,
  ) => (
    <Row
      key={key}
      id={`${id}-${key}`}
      rowKey={key}
      chapter={typeof key === "number" ? key : undefined}
      title={title}
      highlights={highlights}
      notes={column?.notes ?? []}
      people={column ? columnAuthors(column, authors) : []}
      theirs={
        column
          ? [...column.highlights, ...column.notes].filter((h) =>
              authors.has(h.id),
            ).length
          : 0
      }
      open={open.has(key)}
      reading={key === readingColumn}
      onToggle={() => onToggle(key)}
      searching={searching}
      card={card}
      theirNoun={theirNoun}
      noun={noun}
      ticks={ticks}
    />
  );
  const column = (c: MapColumn) => row(c.index, c.title, c.highlights, c);
  const foldedHighlights = rows.folded.reduce(
    (sum, c) => sum + c.highlights.length,
    0,
  );
  const empty = map.columns.filter(
    (c) => c.highlights.length + c.notes.length === 0,
  ).length;
  return (
    <div className="cr" data-testid="highlights-list">
      {rows.lead.map(column)}
      {rows.folded.length > 0 && (
        <button
          type="button"
          className="cr-fold"
          aria-expanded={foldOpen}
          onClick={onFold}
        >
          <span>
            {count(rows.folded.length, "other chapter")} ·{" "}
            {count(foldedHighlights, noun)}
          </span>
          <span className="cr-fold-action">{foldOpen ? "Hide" : "Show"}</span>
        </button>
      )}
      {foldOpen && rows.folded.map(column)}
      {empty > 0 && !filtered && (
        <p className="cr-more" data-testid="chapters-without-highlights">
          {empty} more chapter{plural(empty)}, no {noun}s yet
        </p>
      )}
      {map.pdfPages.length > 0 && row("pdfPages", "PDF pages", map.pdfPages)}
      {map.unplaced.length > 0 && row("unplaced", "Unplaced", map.unplaced)}
    </div>
  );
}

function Row({
  id,
  rowKey,
  chapter,
  title,
  highlights,
  notes,
  people,
  theirs,
  open,
  reading,
  onToggle,
  searching,
  card,
  theirNoun,
  noun,
  ticks,
}: {
  id: string;
  rowKey: RowKey;
  /** The column this row is, which a jump from the map finds it by. */
  chapter: number | undefined;
  title: string;
  highlights: readonly Highlight[];
  /** Other readers' notes here, listed with the highlights but in no count. */
  notes: readonly Highlight[];
  people: readonly ClubPerson[];
  /** How many of the row's cards another reader wrote. */
  theirs: number;
  open: boolean;
  reading: boolean;
  onToggle: () => void;
  searching: boolean;
  card: (h: Highlight) => ReactNode;
  theirNoun: TheirNoun;
  noun: Noun;
  ticks: RowTicks | undefined;
}) {
  const cards = `${id}-cards`;
  // While searching the row counts its matches, theirs among them, and is named for what it shows.
  const shown = searching
    ? matchSummary(highlights.length + notes.length, null)
    : null;
  return (
    <div className="cr-row" data-testid="chapter-row" data-chapter={chapter}>
      <h3>
        {ticks && highlights.length > 0 && (
          <RowBox
            title={title}
            highlights={highlights}
            total={ticks.totals.get(rowKey) ?? highlights.length}
            ticks={ticks}
          />
        )}
        <button
          type="button"
          className="cr-toggle"
          aria-label={
            shown
              ? `${title}, ${shown}`
              : chapterLabel(title, highlights.length, noun)
          }
          aria-describedby={reading ? `${id}-now` : undefined}
          aria-expanded={open}
          aria-controls={open ? cards : undefined}
          onClick={onToggle}
        >
          <span className="cr-chevron" aria-hidden="true">
            <ChevronRightGlyph />
          </span>
          {/* The pill sits after the title in the DOM, and above it on a phone. */}
          <span className="cr-name">
            <span className="cr-title">{title}</span>
            {reading && (
              <span className="cr-now" id={`${id}-now`}>
                Reading now
              </span>
            )}
          </span>
          {people.length > 0 && (
            <span className="cr-club">
              <AvatarStack people={people} named={false} />
              <span className="cr-club-count">{count(theirs, theirNoun)}</span>
            </span>
          )}
          <span className="cr-mix" aria-hidden="true">
            <ColorSegments highlights={highlights} />
          </span>
          <span className="cr-count">{shown ?? highlights.length}</span>
        </button>
      </h3>
      {open && (
        <ul id={cards} className="bp-quote-list cr-cards">
          {(notes.length > 0
            ? sortHighlights([...highlights, ...notes], "book")
            : highlights
          ).map(card)}
        </ul>
      )}
    </div>
  );
}

/**
 * A chapter's select box: ticked when every one of its highlights is, part-ticked when some are, as when a
 * filter hides the rest. It ticks the shown ones, or unticks them once they all are.
 */
function RowBox({
  title,
  highlights,
  total,
  ticks: { ticked, onTick },
}: {
  title: string;
  highlights: readonly Highlight[];
  total: number;
  ticks: RowTicks;
}) {
  const ids = highlights.map((h) => h.id);
  const some = ids.filter((i) => ticked.has(i)).length;
  const shownAll = some === ids.length;
  return (
    <input
      type="checkbox"
      className="cr-tick"
      aria-label={`Select ${title}`}
      data-testid="chapter-tick"
      checked={some === total}
      ref={(box) => {
        if (box) box.indeterminate = some > 0 && some < total;
      }}
      onChange={() => onTick(ids, !shownAll)}
    />
  );
}
