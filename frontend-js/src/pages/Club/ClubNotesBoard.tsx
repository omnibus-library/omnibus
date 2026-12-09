import { type ReactNode, useEffect, useMemo, useRef, useState } from "react";
import type { BookDetail, UserId } from "../../api";
import { classes } from "../../classes";
import {
  AvatarStack,
  BookMap,
  JumpToChapter,
  type MapColumnView,
} from "../../components/BookMap/BookMapStrip";
import {
  type BookStructure,
  type ColumnGroup,
  chapterRows,
  columnAtPercent,
  columnOf,
  groupByColumn,
  type MapColumn,
  mapColumns,
  UNPLACED,
} from "../../components/BookMap/bookMap";
import { ChapterRow } from "../../components/BookMap/ChapterRow";
import {
  filterNotes,
  matchSummary,
  type NoteFilters,
  type SortKey,
  sortNotes,
} from "../../components/BookMap/highlightList";
import type { MapView } from "../../components/BookMap/MapControls";
import { useMatchMarks } from "../../components/BookMap/marks";
import { useChapterFolds } from "../../components/BookMap/useChapterFolds";
import { Button } from "../../components/Button/Button";
import { plural } from "../../format";
import { prefersReducedMotion } from "../../motion";
import { type NoteActions, NoteCard } from "./ClubNoteCard";
import { authorsOf, type ClubNote, placeLabel } from "./notesView";

type BoardProps = {
  notes: readonly ClubNote[];
  structure: BookStructure;
  book: BookDetail;
  me: UserId;
  /** Your club progress, for "You · N%", Reading now and the open-chapter rule. */
  percent: number | null;
  filters: NoteFilters;
  view: MapView;
  sort: SortKey;
  onSort: (sort: SortKey) => void;
  onClearFilters: () => void;
  phone: boolean;
  actions: NoteActions;
  /** The controls, drawn above the map on a wide screen and under it on a phone. */
  controls: ReactNode;
  /** The lock line at the list's foot. */
  ahead: ReactNode;
};

const rowAnchor = (key: number) => `col-${key}`;

/** Scrolls to `selector` once the jump that asked for it has rendered. */
function useScrollTo() {
  const [target, setTarget] = useState<string | null>(null);
  useEffect(() => {
    if (target === null) return;
    document.querySelector(target)?.scrollIntoView({
      behavior: prefersReducedMotion() ? "auto" : "smooth",
      block: "start",
    });
    setTarget(null);
  }, [target]);
  return setTarget;
}

/** The club's notes laid out like the Book Map: the map, then chapter rows or one sorted list, with the lock line last. */
export function NotesBoard({
  notes,
  structure,
  book,
  me,
  percent,
  filters,
  view,
  sort,
  onSort,
  onClearFilters,
  phone,
  actions,
  controls,
  ahead,
}: BoardProps) {
  const list = useRef<HTMLDivElement>(null);
  const scrollTo = useScrollTo();
  const searching = filters.query.trim() !== "";
  const columns = useMemo(() => mapColumns(structure), [structure]);
  const ordered = useMemo(() => sortNotes(notes, "book"), [notes]);
  const everyGroup = useMemo(
    () => groupByColumn(ordered, structure),
    [ordered, structure],
  );
  const shown = filterNotes(ordered, filters);
  const groups = groupByColumn(shown, structure);
  const position = columnAtPercent(columns, percent);
  const folds = useChapterFolds(everyGroup, position, searching);
  useMatchMarks(list, filters.query, filters.scope);

  const views: MapColumnView[] = columns.map((column) => {
    const here = groups.find((g) => g.key === column.index)?.notes ?? [];
    return {
      column,
      notes: here,
      people: authorsOf(here.filter((n) => n.author.id !== me)),
    };
  });
  const jump = (key: number) => {
    // A column with nothing shown has nowhere to go, so the reader's sort and folds stay.
    if (!groups.some((g) => g.key === key)) return;
    if (view === "all") {
      onSort("book");
      scrollTo(`[data-column="${key}"]`);
    } else {
      folds.reveal(key);
      scrollTo(`[data-chapter="${rowAnchor(key)}"]`);
    }
  };
  const place = (n: ClubNote) => placeLabel(n, structure);
  const card = (n: ClubNote) => (
    <NoteCard
      key={n.id}
      note={n}
      book={book}
      place={place(n)}
      actions={actions}
    />
  );
  const map = columns.length > 0 && (
    <>
      <BookMap
        columns={views}
        searching={searching}
        marker={
          position !== null && percent !== null
            ? { column: position, percent }
            : null
        }
        decorative={phone}
        unit="note"
        onJump={jump}
      />
      {phone && <JumpToChapter columns={views} onJump={jump} />}
    </>
  );
  const body =
    shown.length === 0 ? (
      <div className="club-notes-nomatch">
        <p className="club-notes-empty">No notes match.</p>
        <Button size="sm" onClick={onClearFilters}>
          {searching ? "Clear search" : "Show every colour"}
        </Button>
      </div>
    ) : view === "all" ? (
      <div className="club-notes-all" data-testid="club-notes-all">
        {sortNotes(shown, sort).map((n) => (
          <div key={n.id} data-column={columnOf(n, structure) ?? ""}>
            {card(n)}
          </div>
        ))}
      </div>
    ) : (
      <Rows
        groups={groups}
        everyGroup={everyGroup}
        columns={columns}
        unit={structure.kind === "sections" ? "section" : "chapter"}
        searching={searching}
        position={position}
        folds={folds}
        me={me}
        card={card}
      />
    );
  return (
    <>
      {phone ? (
        <>
          {map}
          {controls}
        </>
      ) : (
        <>
          {controls}
          {map}
        </>
      )}
      {view === "chapters" && shown.length > 0 && (
        <div className="club-notes-summary">
          <p data-testid="club-notes-summary">
            {searching
              ? matchSummary(
                  shown.length,
                  groups.length,
                  structure.kind === "sections" ? "section" : "chapter",
                )
              : `${groups.length} ${structure.kind === "sections" ? "section" : "chapter"}${plural(groups.length)} with notes`}
          </p>
          <span className="club-notes-folds">
            <button
              type="button"
              onClick={() => folds.expandAll(groups.map((g) => g.key))}
            >
              Expand all
            </button>
            <button
              type="button"
              onClick={() => folds.collapseAll(groups.map((g) => g.key))}
            >
              Collapse all
            </button>
          </span>
        </div>
      )}
      <div
        ref={list}
        className={classes("card club-notes-list", view === "all" && "is-all")}
      >
        {body}
        {ahead}
      </div>
    </>
  );
}

type RowsProps = {
  groups: ColumnGroup<ClubNote>[];
  everyGroup: ColumnGroup<ClubNote>[];
  columns: MapColumn[];
  unit: string;
  searching: boolean;
  position: number | null;
  folds: ReturnType<typeof useChapterFolds>;
  me: UserId;
  card: (note: ClubNote) => ReactNode;
};

/** The By chapter view: the lead chapter first, the rest folded into one row, then the chapters with nothing yet. */
function Rows({
  groups,
  everyGroup,
  columns,
  unit,
  searching,
  position,
  folds,
  me,
  card,
}: RowsProps) {
  const { rows, folded } = searching
    ? { rows: groups, folded: [] }
    : chapterRows(groups, folds.lead);
  const row = (g: ColumnGroup<ClubNote>) => {
    const column = columns[g.key];
    const n = g.notes.length;
    return (
      <ChapterRow
        key={g.key}
        anchor={rowAnchor(g.key)}
        short={column?.short ?? null}
        title={column && g.key !== UNPLACED ? column.title : "Unplaced"}
        readingNow={g.key === position}
        faces={
          <AvatarStack
            people={authorsOf(g.notes.filter((x) => x.author.id !== me))}
          />
        }
        colors={g.notes.map((x) => x.color)}
        count={searching ? `${n} match${n === 1 ? "" : "es"}` : String(n)}
        open={folds.isOpen(g.key)}
        onToggle={() => folds.toggle(g.key)}
        testId="club-note-part"
      >
        <div className="club-part-notes">{g.notes.map(card)}</div>
      </ChapterRow>
    );
  };
  const foldedNotes = folded.reduce((sum, g) => sum + g.notes.length, 0);
  const placed = everyGroup.filter((g) => g.key !== UNPLACED).length;
  const rest = columns.length - placed;
  return (
    <>
      {rows.map(row)}
      {folded.length > 0 && (
        <button
          type="button"
          className="bm-fold"
          aria-expanded={folds.foldOpen}
          data-testid="club-notes-fold"
          onClick={() => folds.setFoldOpen(!folds.foldOpen)}
        >
          <span>
            {folded.length} other {unit}
            {plural(folded.length)} · {foldedNotes} note{plural(foldedNotes)}
          </span>
          <span className="bm-fold-act">
            {folds.foldOpen ? "Hide" : "Show"}
          </span>
        </button>
      )}
      {folds.foldOpen && folded.map(row)}
      {!searching && rest > 0 && (
        <p className="bm-rest" data-testid="club-notes-rest">
          {rest} more {unit}
          {plural(rest)}, no notes yet
        </p>
      )}
    </>
  );
}
