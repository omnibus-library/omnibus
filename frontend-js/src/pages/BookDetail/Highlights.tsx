import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import { flushSync } from "react-dom";
import {
  type BookDetail,
  deleteHighlight,
  type Highlight,
  type Progress,
} from "../../api";
import { Button, ButtonLink } from "../../components/Button/Button";
import {
  ConfirmDialog,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import {
  ChevronDownGlyph,
  DownloadGlyph,
  RotateGlyph,
  TrashGlyph,
} from "../../components/Glyphs/Glyphs";
import { Loading } from "../../components/Loading/Loading";
import "../../components/Browse/Browse.css";
import { MoreMenu } from "../../components/MoreMenu/MoreMenu";
import { QuoteCard } from "../../components/QuoteCard/QuoteCard";
import { formatLongDate } from "../../format";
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
import { highlightLocator, readerDeepLink } from "./highlightAnchors";
import { type HighlightSort, sortHighlights } from "./highlightList";
import {
  alignmentQuery,
  chaptersQuery,
  highlightsQuery,
  progressQuery,
  useWish,
} from "./queries";
import { RenderedMarkdown } from "./RenderedMarkdown";
import type { Chapter } from "./readout";
import "./Highlights.css";

function CopyAction({ text }: { text: string | null }) {
  const [label, setLabel] = useState("Copy");
  // One timer: a second press restarts the wait, and leaving the card ends it.
  const reset = useRef<ReturnType<typeof setTimeout>>(undefined);
  useEffect(() => () => clearTimeout(reset.current), []);
  const copy = async () => {
    if (text === null) return;
    setLabel(
      await navigator.clipboard.writeText(text).then(
        () => "Copied",
        () => "Couldn’t copy",
      ),
    );
    clearTimeout(reset.current);
    reset.current = setTimeout(() => setLabel("Copy"), 1500);
  };
  return (
    <Button
      variant="ghost"
      size="sm"
      data-testid="highlight-copy"
      disabled={text === null}
      onClick={copy}
    >
      {label}
    </Button>
  );
}

type CardProps = {
  book: BookDetail;
  highlight: Highlight;
  chapters: readonly Chapter[];
  onSaveImage: (h: Highlight) => void;
  onDelete: (h: Highlight) => void;
};

/** A passage on a card that turns over to its shareable face, where "Save image…" opens the quote card editor. */
function HighlightCard({
  book,
  highlight,
  chapters,
  onSaveImage,
  onDelete,
}: CardProps) {
  const { anchor, color, note, noteHtml, text } = highlight;
  const locator = anchor && highlightLocator(anchor, chapters);
  const date = formatLongDate(highlight.createdAt);
  const author = book.authors[0];
  const [flipped, setFlipped] = useState(false);
  const front = useRef<HTMLDivElement>(null);
  const back = useRef<HTMLDivElement>(null);
  // The hidden face is inert and cannot take focus until it is the live one, so focus
  // follows the card only after React has rendered the turn.
  const turn = (toBack: boolean) => {
    flushSync(() => setFlipped(toBack));
    (toBack ? back : front).current
      ?.querySelector<HTMLElement>("[data-flip]")
      ?.focus();
  };
  return (
    <li
      className={flipped ? "bp-quote is-flipped" : "bp-quote"}
      data-testid="highlight-card"
      data-color={color}
      data-highlight-id={highlight.id}
      // Not a tab stop: a jump from the map puts focus on the card it lands on.
      tabIndex={-1}
    >
      <div className="bp-quote-inner">
        <div
          ref={front}
          className="bp-quote-face bp-quote-front"
          data-testid="highlight-front"
          inert={flipped}
        >
          <blockquote>{text ?? "(highlighted passage)"}</blockquote>
          {note && (
            <div className="bp-quote-note" data-testid="highlight-note">
              <RenderedMarkdown html={noteHtml} md={note} />
            </div>
          )}
          <p className="bp-quote-meta" data-testid="highlight-meta">
            {locator ? `${locator} · ${date}` : date}
          </p>
          <div className="bp-quote-actions">
            {anchor && (
              <ButtonLink
                to={readerDeepLink(highlight.bookUuid, anchor)}
                variant="ghost"
                size="sm"
                data-testid="highlight-open"
              >
                Open in book
              </ButtonLink>
            )}
            <Button
              variant="ghost"
              size="sm"
              data-flip
              data-testid="highlight-quote"
              // A passage saved before the text column has none to put on a card.
              disabled={text === null}
              onClick={() => turn(true)}
            >
              Make quote card
            </Button>
            <CopyAction text={text} />
            <Button
              variant="ghost"
              size="sm"
              className="bp-quote-delete"
              aria-label="Delete highlight"
              title="Delete highlight"
              data-testid="highlight-delete"
              onClick={() => onDelete(highlight)}
            >
              <TrashGlyph />
            </Button>
          </div>
        </div>
        <div
          ref={back}
          className="bp-quote-face bp-quote-back"
          data-testid="highlight-back"
          inert={!flipped}
        >
          <p className="bp-qc-text">{text}</p>
          <p className="bp-qc-cite">
            <strong>{book.title}</strong>
            {author && ` · ${author}`}
          </p>
          <div className="bp-qc-actions">
            <Button size="sm" onClick={() => onSaveImage(highlight)}>
              <DownloadGlyph />
              Save image…
            </Button>
            <Button size="sm" data-flip onClick={() => turn(false)}>
              <RotateGlyph />
              Flip back
            </Button>
          </div>
        </div>
      </div>
    </li>
  );
}

/** The passages the reader saved, as cards that turn into quote cards, with open, copy and delete on each. */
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
  const [deleting, setDeleting] = useState<Highlight | null>(null);
  const [quoting, setQuoting] = useState<Highlight | null>(null);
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
      onSaveImage={setQuoting}
      onDelete={(h) => {
        remove.reset();
        setDeleting(h);
      }}
    />
  );
  return (
    <section
      className="bp-highlights"
      data-testid="highlights-section"
      aria-labelledby={TITLE_ID}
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
        <Listing list={list} structure={structure} card={card} />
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

/** The saved passages once there are some: the map and the list when the book's structure is known, else the list alone. */
function Listing({
  list,
  structure,
  card,
}: {
  list: readonly Highlight[];
  structure: Structure;
  card: (h: Highlight) => ReactNode;
}) {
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
        <>
          <Head count={list.length} />
          <p className="hl-note" data-testid="highlights-structure-error">
            The chapters couldn’t load.
          </p>
          <CardList list={sortHighlights(list, "book")} card={card} />
        </>
      );
    case "none":
      return (
        <>
          <Head count={list.length} />
          <CardList list={sortHighlights(list, "book")} card={card} />
        </>
      );
    case "ready":
      return (
        <Browse
          list={list}
          structure={structure.structure}
          progress={structure.progress}
          card={card}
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
  const [open, setOpen] = useState(false);
  return (
    <div className="shd-more hl-sort">
      <button
        type="button"
        className="hl-pill"
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        {SORT_LABELS[sort]}
        <ChevronDownGlyph />
      </button>
      {open && (
        <MoreMenu
          radio
          label="Sort highlights"
          onClose={() => setOpen(false)}
          items={SORTS.map((key) => ({
            label: SORT_LABELS[key],
            testId: `sort-${key}`,
            checked: key === sort,
            onSelect: () => onSort(key),
          }))}
        />
      )}
    </div>
  );
}

/** The map above the chapter rows, which the reader opens and closes and the map jumps between. */
function Browse({
  list,
  structure,
  progress,
  card,
}: {
  list: readonly Highlight[];
  structure: BookStructure;
  progress: Progress | null;
  card: (h: Highlight) => ReactNode;
}) {
  const phone = useMediaQuery(PHONE_QUERY);
  const coarse = useMediaQuery(COARSE_POINTER_QUERY);
  // The map's columns are too small a target for a finger, at any width.
  const touch = phone || coarse;
  const map = useMemo(() => buildBookMap(list, structure), [list, structure]);
  const mark = useMemo(
    () => progress && readerMark(structure, progress),
    [progress, structure],
  );
  // Taken once, so opening a chapter never reorders the rows under the reader's hand.
  const [ruleOpen] = useState(() =>
    initialOpenChapters(map, mark?.column ?? null),
  );
  const [open, setOpen] = useState(() => startOpen(ruleOpen, list.length));
  const [foldOpen, setFoldOpen] = useState(false);
  const [view, setView] = useState<View>("chapters");
  const [sort, setSort] = useState<HighlightSort>("book");
  const rows = chapterRows(map, ruleOpen);
  const body = useRef<HTMLDivElement>(null);
  const toggle = (key: RowKey) =>
    setOpen((was) => {
      const next = new Set(was);
      if (!next.delete(key)) next.add(key);
      return next;
    });
  const jump = (column: number) => {
    const inAll = view === "all";
    // The first highlight in book order is the first card once the sort is book order.
    const firstId = map.columns[column]?.highlights[0]?.id;
    flushSync(() => {
      if (inAll) {
        setSort("book");
        return;
      }
      setOpen((was) => new Set(was).add(column));
      if (!rows.lead.some((c) => c.index === column)) setFoldOpen(true);
    });
    const landing = body.current?.querySelector<HTMLElement>(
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
          <ViewSwitch view={view} onView={setView} />
          {view === "all" && <SortMenu sort={sort} onSort={setSort} />}
          {touch && <JumpToChapter map={map} onJump={jump} />}
        </div>
      </Head>
      <BookMapView map={map} mark={mark} onJump={touch ? undefined : jump} />
      <div ref={body} className="hl-body">
        {view === "all" ? (
          <ul
            className="bp-quote-list cr-cards cr-all"
            data-testid="highlights-list"
          >
            {sortHighlights(list, sort).map(card)}
          </ul>
        ) : (
          <ChapterRows
            map={map}
            rows={rows}
            readingColumn={mark?.column ?? null}
            open={open}
            onToggle={toggle}
            foldOpen={foldOpen}
            onFold={() => setFoldOpen(!foldOpen)}
            card={card}
          />
        )}
      </div>
    </>
  );
}
