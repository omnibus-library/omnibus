/**
 * The book map over its chapter rows, or one sorted list, with the search, the colour filter and select mode:
 * the body of a book's Highlights tab and of a club's Notes tab. What differs between the two comes in as props:
 * what is counted (`list`), other readers' notes beside it (`notes`), the noun, the heading, the line after the
 * last chapter, and select mode's writes, which only the book's page has.
 */
import { type ReactNode, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import type {
  AudienceChoice,
  ClubPerson,
  Highlight,
  HighlightColor,
  Progress,
} from "../../api";
import { classes } from "../../classes";
import type { AudienceOption } from "../../components/Audience/audience";
import { Button } from "../../components/Button/Button";
import { ConfirmDialog } from "../../components/ConfirmModal/ConfirmModal";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { Loading } from "../../components/Loading/Loading";
import { MenuButton } from "../../components/MoreMenu/MenuButton";
import { count } from "../../format";
import { prefersReducedMotion } from "../../motion";
import { PHONE_QUERY, useMediaQuery } from "../../useMediaQuery";
import { BookMapView, JumpToChapter } from "./BookMapView";
import {
  type BookMap,
  type BookStructure,
  buildBookMap,
  chapterRows,
  initialOpenChapters,
  type Noun,
  OPEN_ALL_BELOW,
  readerMark,
} from "./bookMap";
import { ChapterRows, type RowKey, type RowTicks } from "./ChapterRows";
import { EmptyNote } from "./EmptyNote";
import type { Tick } from "./HighlightCard";
import { HighlightsToolbar } from "./HighlightsToolbar";
import {
  filterHighlights,
  type HighlightFilter,
  type HighlightSort,
  matchSummary,
  NO_FILTER,
  sortHighlights,
} from "./highlightList";
import { SelectBar } from "./SelectBar";
import { useSearchMarks } from "./searchMarks";
import type { Structure } from "./useBookStructure";
import type { BulkWrites } from "./useHighlightActions";
import "./Highlights.css";

/** Select mode's writes and the audiences it can share with; a tab without them has no select mode. */
export type SelectWrites = {
  bulk: BulkWrites;
  shareOptions: readonly AudienceOption[];
};

/** Draws a card; `tick` is set in select mode. */
export type CardFor = (h: Highlight, tick?: Tick) => ReactNode;

export type ListingProps = {
  /** What every count and the open rule read: your highlights, or every note on a club's tab. */
  list: readonly Highlight[];
  /** Other readers' notes beside them, in no count and not in the All view. */
  notes?: readonly Highlight[];
  /** Other readers' notes' authors, by highlight id, for the avatars. */
  authors: ReadonlyMap<number, ClubPerson>;
  structure: Structure;
  card: CardFor;
  coarse: boolean;
  noun: Noun;
  /** The section's heading, around the tools it is given. */
  head: (tools?: ReactNode) => ReactNode;
  /** Said once after the last chapter, such as how many notes are still ahead. */
  footer?: ReactNode;
  select?: SelectWrites;
  /** Starts in select mode, once there is one. */
  selecting?: boolean;
};

const NO_NOTES: readonly Highlight[] = [];

/** A flat list, in the order given. */
export function CardList({
  list,
  card,
}: {
  list: readonly Highlight[];
  card: (h: Highlight) => ReactNode;
}) {
  return (
    <ul className="bp-quote-list" data-testid="highlights-list">
      {list.map(card)}
    </ul>
  );
}

/** What a search's results say of themselves, in a live region that is there before the first result. */
function Summary({
  line,
  screenReaderOnly,
}: {
  line: string;
  screenReaderOnly: boolean;
}) {
  return (
    <p
      role="status"
      // Never display: none, which would take the live region out of the tree before its first result.
      className={classes(
        "hl-summary",
        (screenReaderOnly || line === "") && "sr-only",
      )}
      data-testid="highlights-summary"
    >
      {line}
    </p>
  );
}

/** What the no-match button clears, named for it: the search, the colour, or every filter at once. */
function clearLabel(filter: HighlightFilter): string {
  const searching = filter.query.trim() !== "";
  const others = filter.hasNote || filter.notShared;
  if (searching && filter.color === null && !others) return "Clear search";
  if (!searching && filter.color !== null && !others)
    return "Show every colour";
  return "Clear filters";
}

/** Said when a colour or a search leaves nothing, with the way back. */
function NoMatch({
  noun,
  filter,
  onClear,
}: {
  noun: Noun;
  filter: HighlightFilter;
  onClear: () => void;
}) {
  return (
    <EmptyNote
      heading="h3"
      title={`No ${noun}s match`}
      testId="highlights-no-match"
      action={
        <Button size="sm" onClick={onClear}>
          {clearLabel(filter)}
        </Button>
      }
    >
      Try another word or colour.
    </EmptyNote>
  );
}

/** What a select-mode write left behind: the ids that failed, which stay ticked. */
type Outcome = { failed: number[]; verb: string };

/** Select mode's state: whether it is on, the ticks, and what the last write left. */
function useSelection(visible: readonly Highlight[], first: boolean) {
  const [selecting, setSelecting] = useState(first);
  const [ticks, setTicks] = useState<ReadonlySet<number>>(new Set());
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  // A filter that hides a ticked highlight unticks it, so nothing hidden is ever acted on.
  const shown = new Set(visible.map((h) => h.id));
  const kept = [...ticks].filter((id) => shown.has(id));
  if (kept.length !== ticks.size) setTicks(new Set(kept));
  const run = async (verb: string, write: () => Promise<number[]>) => {
    setBusy(true);
    const failed = await write();
    setBusy(false);
    setTicks(new Set(failed));
    setOutcome({ failed, verb });
  };
  return {
    selecting,
    ticks,
    busy,
    failure:
      outcome && outcome.failed.length > 0
        ? `${outcome.failed.length} couldn’t be ${outcome.verb}`
        : null,
    start: () => setSelecting(true),
    stop: () => {
      setSelecting(false);
      setTicks(new Set());
      setOutcome(null);
    },
    tick: (ids: readonly number[], on: boolean) =>
      setTicks((was) => {
        const next = new Set(was);
        for (const id of ids) {
          if (on) next.add(id);
          else next.delete(id);
        }
        return next;
      }),
    run,
  };
}

type Selection = ReturnType<typeof useSelection>;

/** The saved passages once there are some: the map and the list when the book's structure is known, else the list alone. */
export function Listing({
  list,
  notes = NO_NOTES,
  authors,
  structure,
  card,
  coarse,
  noun,
  head,
  footer,
  select,
  selecting: startSelecting = false,
}: ListingProps) {
  const [filter, setFilter] = useState<HighlightFilter>(NO_FILTER);
  const phone = useMediaQuery(PHONE_QUERY);
  // State, not a ref, so the marks follow the body when another list swaps in under it.
  const [body, setBody] = useState<HTMLDivElement | null>(null);
  const field = useRef<HTMLInputElement>(null);
  useSearchMarks(body, filter.query, filter.scope);
  const found = useMemo(() => filterHighlights(list, filter), [list, filter]);
  const selection = useSelection(found, startSelecting);
  // A tab without select mode (a club's, or one in the quiet state) is never in it, whatever it was asked.
  const selecting = select !== undefined && selection.selecting;
  // Select mode keeps to your own: other readers' notes step aside.
  const shownNotes = selecting ? NO_NOTES : notes;
  const foundNotes = useMemo(
    () => filterHighlights(shownNotes, filter),
    [shownNotes, filter],
  );
  const [deletingTicked, setDeletingTicked] = useState(false);
  // The message and its button leave with the filters, so focus goes to the field, else the section.
  const clearFilters = () => {
    setFilter(NO_FILTER);
    (field.current ?? body?.closest("section"))?.focus();
  };
  const toolbar = (
    <HighlightsToolbar
      filter={filter}
      onFilter={setFilter}
      phone={phone}
      fieldRef={field}
      noun={noun}
    />
  );
  const selectToggle = select && !selecting && (
    <button
      type="button"
      className="hl-pill"
      data-testid="highlights-select"
      onClick={selection.start}
    >
      Select
    </button>
  );
  const cardFor = (h: Highlight) =>
    card(
      h,
      selecting
        ? {
            checked: selection.ticks.has(h.id),
            onToggle: () => selection.tick([h.id], !selection.ticks.has(h.id)),
          }
        : undefined,
    );
  const shared = {
    list: found,
    notes: foundNotes,
    filter,
    onClear: clearFilters,
    card: cardFor,
    noun,
    footer,
    bodyRef: setBody,
  };
  const bar = select && selecting && (
    <>
      <SelectBar
        ticked={selection.ticks.size}
        filter={filter}
        onFilter={setFilter}
        shareOptions={select.shareOptions}
        busy={selection.busy}
        failure={selection.failure}
        onShare={(choice: AudienceChoice) =>
          void selection.run("shared", () =>
            select.bulk.share([...selection.ticks], choice),
          )
        }
        onRecolor={(color: HighlightColor) =>
          void selection.run("recoloured", () =>
            select.bulk.recolor([...selection.ticks], color),
          )
        }
        onDelete={() => setDeletingTicked(true)}
        // The select filters belong to select mode, and leave with it.
        onDone={() => {
          selection.stop();
          setFilter((was) => ({ ...was, hasNote: false, notShared: false }));
        }}
      />
      {deletingTicked && (
        <ConfirmDialog
          testId="highlights-delete-modal"
          title={`Delete ${count(selection.ticks.size, "passage")}?`}
          body="They will be removed from your saved passages. This can’t be undone."
          action="Delete"
          busyLabel="Deleting…"
          busy={selection.busy}
          onCancel={() => setDeletingTicked(false)}
          onConfirm={() =>
            void selection
              .run("deleted", () => select.bulk.remove([...selection.ticks]))
              .then(() => setDeletingTicked(false))
          }
        />
      )}
    </>
  );
  switch (structure.kind) {
    case "waiting":
      return (
        <>
          {head()}
          <Loading
            kind="section"
            className="start"
            label={
              noun === "highlight"
                ? "Placing your highlights"
                : "Placing the notes"
            }
          />
        </>
      );
    case "failed":
    case "none":
      return (
        <>
          {head(
            <div className="hl-toolbar">
              {toolbar}
              {selectToggle && <div className="hl-views">{selectToggle}</div>}
            </div>,
          )}
          {structure.kind === "failed" && (
            <p className="hl-note" data-testid="highlights-structure-error">
              The chapters couldn’t load.
            </p>
          )}
          <PlainList {...shared} />
          {bar}
        </>
      );
    case "ready":
      return (
        <>
          <Browse
            {...shared}
            everything={list}
            everyNote={shownNotes}
            structure={structure.structure}
            progress={structure.progress}
            head={head}
            toolbar={toolbar}
            selectToggle={selectToggle}
            body={body}
            phone={phone}
            coarse={coarse}
            authors={authors}
            selection={select ? selection : null}
          />
          {bar}
        </>
      );
    default: {
      const _exhaustive: never = structure;
      return _exhaustive;
    }
  }
}

type ShownProps = {
  /** Your highlights the filters keep. */
  list: readonly Highlight[];
  /** Other readers' notes the filters keep. */
  notes: readonly Highlight[];
  filter: HighlightFilter;
  onClear: () => void;
  card: (h: Highlight) => ReactNode;
  noun: Noun;
  footer: ReactNode;
  bodyRef: (el: HTMLDivElement | null) => void;
};

/** The passages as a flat list in book order, for a book with no chapters to place them in. */
function PlainList({
  list,
  notes,
  filter,
  onClear,
  card,
  noun,
  footer,
  bodyRef,
}: ShownProps) {
  const searching = filter.query.trim() !== "";
  const shown = list.length + notes.length;
  return (
    <>
      <Summary
        line={searching ? matchSummary(shown, null) : ""}
        screenReaderOnly={shown === 0}
      />
      <div ref={bodyRef} className="hl-body">
        {shown === 0 ? (
          <NoMatch noun={noun} filter={filter} onClear={onClear} />
        ) : (
          <CardList
            list={sortHighlights([...list, ...notes], "book")}
            card={card}
          />
        )}
        {footer}
      </div>
    </>
  );
}

/** Scrolls `target` to the top of the window, smoothly unless it is more than a screen away or motion is reduced. */
function bringIntoView(target: HTMLElement) {
  const { top } = target.getBoundingClientRect();
  const screen = window.innerHeight;
  // Cards off the page are placeholders until seen, so a long smooth scroll over them ends short of its target.
  const far = top > 2 * screen || top < -screen;
  target.scrollIntoView({
    block: "start",
    behavior: prefersReducedMotion() || far ? "auto" : "smooth",
  });
}

/** The rows that start open: the open rule's chapters, and the groups too while every chapter is. */
function startOpen(ruleOpen: ReadonlySet<number>, total: number) {
  const keys: RowKey[] = [...ruleOpen];
  if (total < OPEN_ALL_BELOW) keys.push("pdfPages", "unplaced");
  return new Set(keys);
}

type View = "chapters" | "all";

const VIEWS = [
  ["chapters", "By chapter"],
  ["all", "All"],
] as const satisfies readonly (readonly [View, string])[];

const SORT_LABELS: Record<HighlightSort, string> = {
  book: "Book order",
  newest: "Newest first",
  oldest: "Oldest first",
  color: "Colour",
  notes: "With notes first",
};

const SORTS = [
  "book",
  "newest",
  "oldest",
  "color",
  "notes",
] as const satisfies readonly HighlightSort[];

function ViewSwitch({
  view,
  onView,
  noun,
}: {
  view: View;
  onView: (view: View) => void;
  noun: Noun;
}) {
  return (
    // biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the au-sort rules never reset
    <div className="au-sort" role="group" aria-label={`${capital(noun)}s view`}>
      {VIEWS.map(([key, label]) => (
        <button
          key={key}
          type="button"
          className="au-sort-btn"
          aria-pressed={key === view}
          onClick={() => onView(key)}
        >
          {label}
        </button>
      ))}
    </div>
  );
}

const capital = (word: string) => word.charAt(0).toUpperCase() + word.slice(1);

/** The sort button, named for the sort in force, and its menu of the five. */
function SortMenu({
  sort,
  onSort,
  noun,
}: {
  sort: HighlightSort;
  onSort: (sort: HighlightSort) => void;
  noun: Noun;
}) {
  return (
    <MenuButton
      className="hl-pill"
      wrapClass="hl-sort"
      menuLabel={`Sort ${noun}s`}
      radio
      items={SORTS.map((key) => ({
        label: SORT_LABELS[key],
        testId: `sort-${key}`,
        checked: key === sort,
        onSelect: () => onSort(key),
      }))}
    >
      {SORT_LABELS[sort]}
      <ChevronDownGlyph />
    </MenuButton>
  );
}

/** `keys` with `key` taken out if it is in, else put in. */
function toggled<T>(keys: ReadonlySet<T>, key: T) {
  const next = new Set(keys);
  if (!next.delete(key)) next.add(key);
  return next;
}

/** `keys` with every one of `more` put in. */
const joined = <T,>(keys: ReadonlySet<T>, more: readonly T[]) =>
  new Set([...keys, ...more]);

const NO_CHAPTERS: ReadonlySet<number> = new Set();

/** The columns with anything listed in them, which the open rule has seen. */
const filledColumns = (map: BookMap) =>
  map.columns
    .filter((c) => c.highlights.length + c.notes.length > 0)
    .map((c) => c.index);

/**
 * Which rows are open, and which chapter leads. The open rule picks them when the tab opens and again when a
 * search is cleared, never on a keystroke. While every chapter leads, a chapter whose first highlights or notes
 * come later leads and opens too, judged before it arrives, so the one that tips the count past the threshold
 * isn't folded away alone. While searching every found row is open but those the reader closed since typing began.
 */
function useOpenRows(
  fullMap: BookMap,
  position: number | null,
  searching: boolean,
  total: number,
) {
  const [ruleOpen, setRuleOpen] = useState(() =>
    initialOpenChapters(fullMap, position),
  );
  const [seen, setSeen] = useState(() => new Set(filledColumns(fullMap)));
  const [open, setOpen] = useState(() => startOpen(ruleOpen, total));
  const [foldOpen, setFoldOpen] = useState(false);
  const [closedInSearch, setClosedInSearch] = useState<ReadonlySet<RowKey>>(
    new Set(),
  );
  const [wasSearching, setWasSearching] = useState(searching);
  if (wasSearching !== searching) {
    setWasSearching(searching);
    if (!searching) {
      const rule = initialOpenChapters(fullMap, position);
      setRuleOpen(rule);
      setSeen(new Set(filledColumns(fullMap)));
      setOpen(startOpen(rule, total));
      setFoldOpen(false);
      setClosedInSearch(new Set());
    }
  }
  const fresh = filledColumns(fullMap).filter((c) => !seen.has(c));
  if (fresh.length > 0) {
    setSeen(joined(seen, fresh));
    if ([...seen].every((c) => ruleOpen.has(c))) {
      setRuleOpen(joined(ruleOpen, fresh));
      setOpen((was) => joined(was, fresh));
    }
  }
  return {
    ruleOpen,
    open,
    setOpen,
    foldOpen,
    setFoldOpen,
    closedInSearch,
    setClosedInSearch,
  };
}

type BrowseProps = ShownProps & {
  /** Every one of yours, which the open rule reads, so a filter never changes which chapters start open. */
  everything: readonly Highlight[];
  /** Every note of other readers' shown. */
  everyNote: readonly Highlight[];
  structure: BookStructure;
  progress: Progress | null;
  head: (tools?: ReactNode) => ReactNode;
  toolbar: ReactNode;
  selectToggle: ReactNode;
  /** The element the cards are in, which a jump looks inside. */
  body: HTMLDivElement | null;
  phone: boolean;
  coarse: boolean;
  authors: ReadonlyMap<number, ClubPerson>;
  /** Select mode, on a tab that has it. */
  selection: Selection | null;
};

/** The map above the chapter rows, which the reader opens and closes and the map jumps between. */
function Browse({
  list: found,
  notes: foundNotes,
  filter,
  onClear,
  card,
  noun,
  footer,
  bodyRef,
  everything,
  everyNote,
  structure,
  progress,
  head,
  toolbar,
  selectToggle,
  body,
  phone,
  coarse,
  authors,
  selection,
}: BrowseProps) {
  // The map's columns are too small a target for a finger, at any width.
  const touch = phone || coarse;
  const searching = filter.query.trim() !== "";
  const filtering =
    searching || filter.color !== null || filter.hasNote || filter.notShared;
  const selecting = selection?.selecting ?? false;
  const fullMap = useMemo(
    () => buildBookMap(everything, structure, everyNote),
    [everything, structure, everyNote],
  );
  // What the rows, the All list, the jump menu and the counts show.
  const foundMap = useMemo(
    () => (filtering ? buildBookMap(found, structure, foundNotes) : fullMap),
    [filtering, found, foundNotes, structure, fullMap],
  );
  // What the map draws: every highlight of the chosen colour, matched or not.
  const colourMap = useMemo(() => {
    if (!searching) return foundMap;
    const kept = { ...filter, query: "" };
    return buildBookMap(
      filterHighlights(everything, kept),
      structure,
      filterHighlights(everyNote, kept),
    );
  }, [searching, foundMap, filter, everything, everyNote, structure]);
  const matches = useMemo(
    () =>
      searching
        ? new Map(
            foundMap.columns
              .filter((c) => c.highlights.length + c.notes.length > 0)
              .map((c) => [c.index, c.highlights.length + c.notes.length]),
          )
        : null,
    [searching, foundMap],
  );
  const mark = useMemo(
    () => progress && readerMark(structure, progress),
    [progress, structure],
  );
  const rows = useOpenRows(
    fullMap,
    mark?.column ?? null,
    searching,
    everything.length,
  );
  const [view, setView] = useState<View>("chapters");
  const [sort, setSort] = useState<HighlightSort>("book");
  const lead = chapterRows(foundMap, searching ? NO_CHAPTERS : rows.ruleOpen);
  const openRows = searching
    ? new Set<RowKey>(
        [
          ...lead.lead.map((c) => c.index),
          ...(foundMap.pdfPages.length > 0 ? ["pdfPages" as const] : []),
          ...(foundMap.unplaced.length > 0 ? ["unplaced" as const] : []),
        ].filter((key) => !rows.closedInSearch.has(key)),
      )
    : rows.open;
  const toggle = (key: RowKey) =>
    searching
      ? rows.setClosedInSearch((was) => toggled(was, key))
      : rows.setOpen((was) => toggled(was, key));
  // In select mode a column ticks its chapter's shown highlights, or unticks them once all are.
  const tickColumn = (column: number) => {
    if (!selection) return;
    const ids = foundMap.columns[column]?.highlights.map((h) => h.id) ?? [];
    selection.tick(ids, !ids.every((id) => selection.ticks.has(id)));
  };
  const jump = (column: number) => {
    const inAll = view === "all";
    // The first highlight in book order is the first card once the sort is book order.
    const firstId = foundMap.columns[column]?.highlights[0]?.id;
    // Other readers' notes aren't in the All view, so a chapter of only theirs has nowhere to land there.
    if (inAll && firstId === undefined) return;
    flushSync(() => {
      if (inAll) {
        setSort("book");
        return;
      }
      if (searching) {
        rows.setClosedInSearch((was) => {
          const next = new Set(was);
          next.delete(column);
          return next;
        });
        return;
      }
      rows.setOpen((was) => new Set(was).add(column));
      if (!lead.lead.some((c) => c.index === column)) rows.setFoldOpen(true);
    });
    const landing = body?.querySelector<HTMLElement>(
      inAll ? `[data-highlight-id="${firstId}"]` : `[data-chapter="${column}"]`,
    );
    if (!landing) return;
    bringIntoView(landing);
    // Focus goes where the page went, so the next Tab reads on from there.
    (inAll ? landing : landing.querySelector<HTMLElement>("h3 button"))?.focus({
      preventScroll: true,
    });
  };
  const ticks: RowTicks | undefined =
    selection && selecting
      ? {
          ticked: selection.ticks,
          onTick: selection.tick,
          totals: new Map<RowKey, number>([
            ...fullMap.columns.map(
              (c) => [c.index, c.highlights.length] as const,
            ),
            ["pdfPages", fullMap.pdfPages.length],
            ["unplaced", fullMap.unplaced.length],
          ]),
        }
      : undefined;
  const shown = found.length + foundNotes.length;
  return (
    <>
      {head(
        <div className="hl-toolbar">
          {toolbar}
          <div className="hl-views">
            <ViewSwitch view={view} onView={setView} noun={noun} />
            {view === "all" && (
              <SortMenu sort={sort} onSort={setSort} noun={noun} />
            )}
            {touch && <JumpToChapter map={foundMap} onJump={jump} />}
            {selectToggle}
          </div>
        </div>,
      )}
      <BookMapView
        map={colourMap}
        mark={mark}
        onJump={touch ? undefined : selecting ? tickColumn : jump}
        matches={matches}
        authors={authors}
        noun={noun}
        selecting={selecting}
      />
      <Summary
        line={matches ? matchSummary(shown, matches.size) : ""}
        screenReaderOnly={shown === 0}
      />
      <div ref={bodyRef} className="hl-body">
        {filtering && shown === 0 ? (
          <NoMatch noun={noun} filter={filter} onClear={onClear} />
        ) : view === "all" ? (
          <ul
            className="bp-quote-list cr-cards cr-all"
            data-testid="highlights-list"
          >
            {sortHighlights(found, sort).map(card)}
          </ul>
        ) : (
          <ChapterRows
            map={foundMap}
            rows={lead}
            readingColumn={mark?.column ?? null}
            open={openRows}
            onToggle={toggle}
            foldOpen={rows.foldOpen}
            onFold={() => rows.setFoldOpen(!rows.foldOpen)}
            filtered={filtering}
            card={card}
            authors={authors}
            noun={noun}
            ticks={ticks}
          />
        )}
        {footer}
      </div>
    </>
  );
}
