import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import {
  type BookDetail,
  deleteHighlight,
  type Highlight,
  type HighlightColor,
  type Progress,
  recolorHighlight,
} from "../../api";
import { classes } from "../../classes";
import { Button } from "../../components/Button/Button";
import {
  ConfirmDialog,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { Loading } from "../../components/Loading/Loading";
import "../../components/Browse/Browse.css";
import { MenuButton } from "../../components/MoreMenu/MenuButton";
import { QuoteCard } from "../../components/QuoteCard/QuoteCard";
import { useToast } from "../../components/Toast/Toast";
import { prefersReducedMotion } from "../../motion";
import {
  COARSE_POINTER_QUERY,
  PHONE_QUERY,
  useMediaQuery,
} from "../../useMediaQuery";
import { BookMapView, JumpToChapter } from "./BookMapView";
import {
  type BookStructure,
  bookStructure,
  buildBookMap,
  chapterRows,
  initialOpenChapters,
  OPEN_ALL_BELOW,
  readerMark,
} from "./bookMap";
import { ChapterRows, type RowKey } from "./ChapterRows";
import { EmptyNote } from "./EmptyNote";
import { ActionsSheet, HighlightCard } from "./HighlightCard";
import { HighlightsToolbar } from "./HighlightsToolbar";
import {
  filterHighlights,
  type HighlightFilter,
  type HighlightSort,
  matchSummary,
  NO_FILTER,
  sortHighlights,
} from "./highlightList";
import {
  alignmentQuery,
  chaptersQuery,
  highlightsQuery,
  progressQuery,
  useWish,
} from "./queries";
import { useSearchMarks } from "./searchMarks";
import "./Highlights.css";

/** The passages the reader saved, as cards that turn into quote cards, with open, copy, recolour and delete on each. */
export function Highlights({ book }: { book: BookDetail }) {
  return useWish(book) ? (
    <section className="bp-highlights" aria-labelledby={TITLE_ID}>
      <Head count={0} />
      <EmptyNote
        heading="h3"
        title="No highlights yet"
        testId="highlights-empty"
      >
        Highlight while you read to keep lines here. Find a copy first — add it
        when it arrives.
      </EmptyNote>
    </section>
  ) : (
    <Passages book={book} />
  );
}

const TITLE_ID = "bp-highlights-title";

function Head({ count, children }: { count: number; children?: ReactNode }) {
  return (
    <div className="bp-section-head">
      <h2 id={TITLE_ID}>
        Highlights{" "}
        {count > 0 && (
          <span className="bp-count" data-testid="highlights-count">
            {count}
          </span>
        )}
      </h2>
      {children}
    </div>
  );
}

/** What the tab knows of the book's structure: still reading it, unable to, without one, or ready to draw. */
type Structure =
  | { kind: "waiting" }
  | { kind: "failed" }
  | { kind: "none" }
  | { kind: "ready"; structure: BookStructure; progress: Progress | null };

/** The book's columns and the reader's position, from the three reads that give them. */
function useStructure(book: BookDetail) {
  const hasText = book.hasEbook || book.hasComic || book.hasPdf;
  const alignment = useQuery({
    ...alignmentQuery(book.uuid),
    enabled: hasText,
  });
  const chapters = useQuery({
    ...chaptersQuery(book.uuid),
    enabled: hasText,
  });
  const progress = useQuery({
    ...progressQuery(book.uuid),
    enabled: hasText,
  });
  const columns = useMemo(
    () =>
      alignment.data && chapters.data
        ? bookStructure({
            toc: alignment.data.chapters,
            list: chapters.data,
            hasEbook: book.hasEbook,
          })
        : null,
    [alignment.data, chapters.data, book.hasEbook],
  );
  let structure: Structure;
  if (!hasText) structure = { kind: "none" };
  else if (alignment.isPending || chapters.isPending || progress.isPending)
    structure = { kind: "waiting" };
  // A failed refetch keeps the data it had, so only a read that never succeeded is a failure.
  else if (
    (alignment.isError && !alignment.data) ||
    (chapters.isError && !chapters.data)
  )
    structure = { kind: "failed" };
  else if (!columns) structure = { kind: "none" };
  else
    structure = {
      kind: "ready",
      structure: columns,
      progress: progress.data ?? null,
    };
  return { structure, toc: alignment.data?.chapters ?? [] };
}

function Passages({ book }: { book: BookDetail }) {
  const client = useQueryClient();
  const { queryKey } = highlightsQuery(book.uuid);
  const highlights = useQuery(highlightsQuery(book.uuid));
  const { structure, toc } = useStructure(book);
  const toast = useToast();
  // Computed once for every card, which each would otherwise subscribe on its own.
  const coarse = useMediaQuery(COARSE_POINTER_QUERY);
  const [deleting, setDeleting] = useState<Highlight | null>(null);
  const [quoting, setQuoting] = useState<Highlight | null>(null);
  const [sheet, setSheet] = useState<{
    highlight: Highlight;
    quoteCard: () => void;
    closing: boolean;
  } | null>(null);
  // What the sheet's choice does once it has left, so its return of focus has finished first.
  const afterSheet = useRef<(() => void) | undefined>(undefined);
  const leaving = useRef(false);
  // The first choice stands: a second one while the sheet fades has been answered already.
  const leaveSheet = (then?: () => void) => {
    if (leaving.current) return;
    leaving.current = true;
    afterSheet.current = then;
    setSheet((was) => was && { ...was, closing: true });
  };
  const remove = useMutation({
    mutationFn: (highlight: Highlight) => deleteHighlight(highlight.id),
    // The row leaves only once the server has confirmed it.
    onSuccess: (_done, { id }) => {
      client.setQueryData<Highlight[]>(queryKey, (old) =>
        old?.filter((h) => h.id !== id),
      );
      setDeleting(null);
    },
  });
  const recolor = useMutation({
    mutationFn: ({ id, color }: { id: number; color: HighlightColor }) =>
      recolorHighlight(id, color),
    // The card repaints only once the server has the new colour.
    onSuccess: (_done, { id, color }) =>
      client.setQueryData<Highlight[]>(queryKey, (old) =>
        old?.map((h) => (h.id === id ? { ...h, color } : h)),
      ),
    onError: (error) =>
      toast(`Couldn’t recolour the passage: ${error.message}`),
  });
  const askToDelete = (highlight: Highlight) => {
    remove.reset();
    setDeleting(highlight);
  };
  const changeColor = (highlight: Highlight, color: HighlightColor) => {
    if (color !== highlight.color) recolor.mutate({ id: highlight.id, color });
  };
  const list = highlights.data;
  // The cards name chapters as the map and rows do, so from the same structure.
  const chapters =
    structure.kind === "ready" ? structure.structure.chapters : toc;
  const card = (highlight: Highlight) => (
    <HighlightCard
      key={highlight.id}
      book={book}
      highlight={highlight}
      chapters={chapters}
      coarse={coarse}
      recoloring={recolor.isPending}
      onSaveImage={setQuoting}
      onDelete={askToDelete}
      onRecolor={changeColor}
      onActions={(highlight, quoteCard) =>
        setSheet({ highlight, quoteCard, closing: false })
      }
    />
  );
  return (
    <section
      className="bp-highlights"
      data-testid="highlights-section"
      aria-labelledby={TITLE_ID}
      // Where focus lands when the card it was on leaves with nothing beside it.
      tabIndex={-1}
    >
      {list === undefined ? (
        <>
          <Head count={0} />
          {highlights.isError ? (
            <div
              className="bd-journal-empty card"
              data-testid="highlights-error"
            >
              <p className="mono">
                Your saved passages didn’t load — try reopening the book.
              </p>
            </div>
          ) : (
            <Loading
              kind="section"
              className="start"
              label="Finding your passages"
            />
          )}
        </>
      ) : list.length === 0 ? (
        <>
          <Head count={0} />
          <EmptyNote
            heading="h3"
            title="No highlights yet"
            testId="highlights-empty"
          >
            Highlight while you read to keep passages here.
          </EmptyNote>
        </>
      ) : (
        <Listing
          list={list}
          structure={structure}
          card={card}
          coarse={coarse}
        />
      )}
      {sheet && (
        <ActionsSheet
          highlight={sheet.highlight}
          recoloring={recolor.isPending}
          closing={sheet.closing}
          onDismiss={() => leaveSheet()}
          onClosed={() => {
            leaving.current = false;
            setSheet(null);
            afterSheet.current?.();
          }}
          onLeave={leaveSheet}
          onQuoteCard={sheet.quoteCard}
          onDelete={askToDelete}
          onRecolor={changeColor}
        />
      )}
      {quoting && (
        <ConfirmModal
          testId="quote-card-modal"
          ariaLabel="Make a quote card"
          dialogClass="mg-modal bd-quote-modal"
          busy={false}
          onDismiss={() => setQuoting(null)}
          focusOnOpen
        >
          <QuoteCard
            text={quoting.text ?? ""}
            author={book.authors[0] ?? ""}
            subtitle={book.title}
            uuid={book.uuid}
            accent={book.accent}
            onClose={() => setQuoting(null)}
          />
        </ConfirmModal>
      )}
      {deleting && (
        <ConfirmDialog
          testId="highlight-delete-modal"
          title="Delete this passage?"
          body="It will be removed from your saved passages. This can’t be undone."
          action="Delete"
          busyLabel="Deleting…"
          busy={remove.isPending}
          note={
            remove.isError && (
              <p
                className="bd-merge-error"
                role="alert"
                data-testid="highlight-delete-error"
              >
                Couldn’t delete the passage: {remove.error.message}
              </p>
            )
          }
          onCancel={() => setDeleting(null)}
          onConfirm={() => remove.mutate(deleting)}
        />
      )}
    </section>
  );
}

/** A flat list, in the order given. */
function CardList({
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

/** Said when a colour or a search leaves nothing, with the way back. */
function NoMatch({ onClear }: { onClear: () => void }) {
  return (
    <EmptyNote
      heading="h3"
      title="No highlights match"
      testId="highlights-no-match"
      action={
        <Button size="sm" onClick={onClear}>
          Clear filters
        </Button>
      }
    >
      Try another word or colour.
    </EmptyNote>
  );
}

/** The passages as a flat list in book order, for a book with no chapters to place them in, narrowed by the filter. */
function PlainList({
  list,
  filter,
  onClear,
  toolbar,
  note,
  card,
  bodyRef,
}: {
  list: readonly Highlight[];
  filter: HighlightFilter;
  onClear: () => void;
  toolbar: ReactNode;
  note?: ReactNode;
  card: (h: Highlight) => ReactNode;
  bodyRef: (el: HTMLDivElement | null) => void;
}) {
  const found = useMemo(() => filterHighlights(list, filter), [list, filter]);
  const searching = filter.query.trim() !== "";
  return (
    <>
      <Head count={list.length}>
        <div className="hl-toolbar">{toolbar}</div>
      </Head>
      {note}
      <Summary
        line={searching ? matchSummary(found.length, null) : ""}
        screenReaderOnly={found.length === 0}
      />
      <div ref={bodyRef} className="hl-body">
        {found.length === 0 ? (
          <NoMatch onClear={onClear} />
        ) : (
          <CardList list={sortHighlights(found, "book")} card={card} />
        )}
      </div>
    </>
  );
}

/** The saved passages once there are some: the map and the list when the book's structure is known, else the list alone. */
function Listing({
  list,
  structure,
  card,
  coarse,
}: {
  list: readonly Highlight[];
  structure: Structure;
  card: (h: Highlight) => ReactNode;
  coarse: boolean;
}) {
  const [filter, setFilter] = useState<HighlightFilter>(NO_FILTER);
  const phone = useMediaQuery(PHONE_QUERY);
  // State, not a ref, so the marks follow the body when another list swaps in under it.
  const [body, setBody] = useState<HTMLDivElement | null>(null);
  const field = useRef<HTMLInputElement>(null);
  useSearchMarks(body, filter.query, filter.scope);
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
    />
  );
  switch (structure.kind) {
    case "waiting":
      return (
        <>
          <Head count={list.length} />
          <Loading
            kind="section"
            className="start"
            label="Placing your highlights"
          />
        </>
      );
    case "failed":
      return (
        <PlainList
          list={list}
          filter={filter}
          onClear={clearFilters}
          toolbar={toolbar}
          note={
            <p className="hl-note" data-testid="highlights-structure-error">
              The chapters couldn’t load.
            </p>
          }
          card={card}
          bodyRef={setBody}
        />
      );
    case "none":
      return (
        <PlainList
          list={list}
          filter={filter}
          onClear={clearFilters}
          toolbar={toolbar}
          card={card}
          bodyRef={setBody}
        />
      );
    case "ready":
      return (
        <Browse
          list={list}
          structure={structure.structure}
          progress={structure.progress}
          card={card}
          filter={filter}
          onClear={clearFilters}
          toolbar={toolbar}
          body={body}
          bodyRef={setBody}
          phone={phone}
          coarse={coarse}
        />
      );
    default: {
      const _exhaustive: never = structure;
      return _exhaustive;
    }
  }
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
}: {
  view: View;
  onView: (view: View) => void;
}) {
  return (
    // biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the au-sort rules never reset
    <div className="au-sort" role="group" aria-label="Highlights view">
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

/** The sort button, named for the sort in force, and its menu of the five. */
function SortMenu({
  sort,
  onSort,
}: {
  sort: HighlightSort;
  onSort: (sort: HighlightSort) => void;
}) {
  return (
    <MenuButton
      className="hl-pill"
      wrapClass="hl-sort"
      menuLabel="Sort highlights"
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

const NO_CHAPTERS: ReadonlySet<number> = new Set();

/** The map above the chapter rows, which the reader opens and closes and the map jumps between. */
function Browse({
  list,
  structure,
  progress,
  card,
  filter,
  onClear,
  toolbar,
  body,
  bodyRef,
  phone,
  coarse,
}: {
  list: readonly Highlight[];
  structure: BookStructure;
  progress: Progress | null;
  card: (h: Highlight) => ReactNode;
  filter: HighlightFilter;
  onClear: () => void;
  toolbar: ReactNode;
  /** The element the cards are in, which a jump looks inside. */
  body: HTMLDivElement | null;
  bodyRef: (el: HTMLDivElement | null) => void;
  phone: boolean;
  coarse: boolean;
}) {
  // The map's columns are too small a target for a finger, at any width.
  const touch = phone || coarse;
  const searching = filter.query.trim() !== "";
  const filtering = searching || filter.color !== null;
  const { color } = filter;
  // What the open rule reads, so a filter never changes which chapters start open.
  const fullMap = useMemo(
    () => buildBookMap(list, structure),
    [list, structure],
  );
  // What the rows, the All list, the jump menu and the counts show.
  const found = useMemo(
    () => (filtering ? filterHighlights(list, filter) : list),
    [filtering, list, filter],
  );
  const foundMap = useMemo(
    () => (filtering ? buildBookMap(found, structure) : fullMap),
    [filtering, found, structure, fullMap],
  );
  // What the map draws: every highlight of the chosen colour, matched or not.
  const colourMap = useMemo(() => {
    if (!searching) return foundMap;
    if (color === null) return fullMap;
    return buildBookMap(
      filterHighlights(list, { ...NO_FILTER, color }),
      structure,
    );
  }, [searching, foundMap, fullMap, list, structure, color]);
  const matches = useMemo(
    () =>
      searching
        ? new Map(
            foundMap.columns
              .filter((c) => c.highlights.length > 0)
              .map((c) => [c.index, c.highlights.length]),
          )
        : null,
    [searching, foundMap],
  );
  const mark = useMemo(
    () => progress && readerMark(structure, progress),
    [progress, structure],
  );
  // Taken afresh only when a search ends, so opening a chapter never reorders the rows under the reader's hand.
  const [ruleOpen, setRuleOpen] = useState(() =>
    initialOpenChapters(fullMap, mark?.column ?? null),
  );
  const [open, setOpen] = useState(() => startOpen(ruleOpen, list.length));
  const [foldOpen, setFoldOpen] = useState(false);
  // While searching every found row is open but those the reader closed since typing began.
  const [closedInSearch, setClosedInSearch] = useState<ReadonlySet<RowKey>>(
    new Set(),
  );
  const [wasSearching, setWasSearching] = useState(searching);
  if (wasSearching !== searching) {
    setWasSearching(searching);
    if (!searching) {
      const rule = initialOpenChapters(fullMap, mark?.column ?? null);
      setRuleOpen(rule);
      setOpen(startOpen(rule, list.length));
      setFoldOpen(false);
      setClosedInSearch(new Set());
    }
  }
  const [view, setView] = useState<View>("chapters");
  const [sort, setSort] = useState<HighlightSort>("book");
  const rows = chapterRows(foundMap, searching ? NO_CHAPTERS : ruleOpen);
  const openRows = searching
    ? new Set<RowKey>(
        [
          ...rows.lead.map((c) => c.index),
          ...(foundMap.pdfPages.length > 0 ? ["pdfPages" as const] : []),
          ...(foundMap.unplaced.length > 0 ? ["unplaced" as const] : []),
        ].filter((key) => !closedInSearch.has(key)),
      )
    : open;
  const toggle = (key: RowKey) =>
    searching
      ? setClosedInSearch((was) => toggled(was, key))
      : setOpen((was) => toggled(was, key));
  const jump = (column: number) => {
    const inAll = view === "all";
    // The first highlight in book order is the first card once the sort is book order.
    const firstId = foundMap.columns[column]?.highlights[0]?.id;
    flushSync(() => {
      if (inAll) {
        setSort("book");
        return;
      }
      if (searching) {
        setClosedInSearch((was) => {
          const next = new Set(was);
          next.delete(column);
          return next;
        });
        return;
      }
      setOpen((was) => new Set(was).add(column));
      if (!rows.lead.some((c) => c.index === column)) setFoldOpen(true);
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
  return (
    <>
      <Head count={list.length}>
        <div className="hl-toolbar">
          {toolbar}
          <div className="hl-views">
            <ViewSwitch view={view} onView={setView} />
            {view === "all" && <SortMenu sort={sort} onSort={setSort} />}
            {touch && <JumpToChapter map={foundMap} onJump={jump} />}
          </div>
        </div>
      </Head>
      <BookMapView
        map={colourMap}
        mark={mark}
        onJump={touch ? undefined : jump}
        matches={matches}
      />
      <Summary
        line={matches ? matchSummary(found.length, matches.size) : ""}
        screenReaderOnly={found.length === 0}
      />
      <div ref={bodyRef} className="hl-body">
        {filtering && found.length === 0 ? (
          <NoMatch onClear={onClear} />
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
            rows={rows}
            readingColumn={mark?.column ?? null}
            open={openRows}
            onToggle={toggle}
            foldOpen={foldOpen}
            onFold={() => setFoldOpen(!foldOpen)}
            filtered={filtering}
            card={card}
          />
        )}
      </div>
    </>
  );
}
