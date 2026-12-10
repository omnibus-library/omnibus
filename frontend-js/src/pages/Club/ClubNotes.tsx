import { useQuery } from "@tanstack/react-query";
import { type ReactNode, useRef, useState } from "react";
import {
  type BookDetail,
  type BookUuid,
  type Club,
  clubNotesQuery,
  type HighlightColor,
  hasFile,
  type UserId,
} from "../../api";
import type { BookStructure } from "../../components/BookMap/bookMap";
import {
  filterNotes,
  type NoteFilters,
  type SearchScope,
  type SortKey,
  sortNotes,
} from "../../components/BookMap/highlightList";
import {
  ColourFilter,
  type MapView,
  ScopeSwitch,
  SearchField,
  SortMenu,
  ViewSwitch,
} from "../../components/BookMap/MapControls";
import { useMatchMarks } from "../../components/BookMap/marks";
import { Button, ButtonLink } from "../../components/Button/Button";
import {
  LockGlyph,
  PlusGlyph,
  SearchGlyph,
} from "../../components/Glyphs/Glyphs";
import { Loading } from "../../components/Loading/Loading";
import { plural } from "../../format";
import { PHONE_QUERY, useMediaQuery } from "../../useMediaQuery";
import { highlightsQuery } from "../BookDetail/queries";
import { isMember } from "../Clubs/clubsView";
import { type NoteActions, NoteCard, useNoteDialogs } from "./ClubNoteCard";
import { NotesBoard } from "./ClubNotesBoard";
import {
  type ClubNote,
  fromShared,
  ownClubNotes,
  placeLabel,
} from "./notesView";
import { useBookStructure } from "./useBookStructure";
import "../../components/BookMap/BookMap.css";
import "./ClubNotes.css";

/** The empty Notes tab's line. */
export const NO_NOTES = "Highlights shared with the club show here.";
/** Said when the reader's place in the book isn't tracked, so no note can unlock for them. */
export const NOT_TRACKED =
  "Your place in this book isn’t tracked, so shared notes stay closed.";

/** Said to a server admin who isn't a member: the club's notes are its members' alone. */
export const MEMBERS_ONLY = "Only members see the club’s notes.";

/** Where the book's Highlights tab is, for Share highlights. */
const highlightsTab = { tab: "highlights" } as const;

/**
 * The club's notes on its current book: other members' unlocked ones and your own shared with
 * the club, which the club's route leaves out. Between books there are none to ask for, and a
 * server admin outside the club may not read them.
 */
export function useClubNotes(club: Club, me: UserId) {
  const member = isMember(club.role);
  const book = club.current?.book ?? null;
  const shared = useQuery(
    clubNotesQuery(member ? club.id : null, book?.uuid ?? null),
  );
  const reads = member && book !== null && hasFile(book);
  const own = useQuery({
    ...highlightsQuery(book?.uuid ?? ("" as BookUuid)),
    enabled: reads,
  });
  const self = club.members.find((m) => m.id === me);
  const person = {
    id: me,
    name: self?.name ?? "You",
    hasAvatar: self?.hasAvatar ?? false,
  };
  const retry = () => {
    void shared.refetch();
    if (reads) void own.refetch();
  };
  if (!member) return { status: "members-only" as const, retry };
  if (book === null)
    return { status: "success" as const, notes: [], lockedCount: 0, retry };
  if (shared.isError || own.isError) return { status: "error" as const, retry };
  if (shared.isPending || (reads && own.isPending))
    return { status: "pending" as const, retry };
  return {
    status: "success" as const,
    notes: [
      ...fromShared(shared.data.notes),
      ...ownClubNotes(own.data ?? [], club.id, person),
    ],
    lockedCount: shared.data.lockedCount,
    retry,
  };
}

/** The line at the foot of the list: how many notes lie ahead, or why none can open. */
function Ahead({ count, notTracked }: { count: number; notTracked: boolean }) {
  if (!notTracked && count === 0) return null;
  return (
    <p className="club-notes-ahead" data-testid="club-notes-ahead">
      <LockGlyph size={14} />
      {notTracked ? NOT_TRACKED : `${count} note${plural(count)} ahead of you`}
    </p>
  );
}

/** Every note in book order with no map, for a one-document book or one whose chapters didn't load. */
function PlainList({
  notes,
  structure,
  book,
  filters,
  actions,
  failed,
  controls,
  ahead,
  onClearFilters,
}: {
  notes: readonly ClubNote[];
  structure: BookStructure;
  book: BookDetail;
  filters: NoteFilters;
  actions: NoteActions;
  /** Says the chapters couldn't load, with the way to ask again. */
  failed: (() => void) | null;
  controls: ReactNode;
  ahead: ReactNode;
  onClearFilters: () => void;
}) {
  const shown = sortNotes(filterNotes(notes, filters), "book");
  const list = useRef<HTMLDivElement>(null);
  useMatchMarks(list, filters.query, filters.scope);
  return (
    <>
      {controls}
      {failed && (
        <p className="club-notes-empty" role="status">
          The chapters couldn’t load.{" "}
          <Button size="sm" onClick={failed}>
            Try again
          </Button>
        </p>
      )}
      <div ref={list} className="card club-notes-list is-all">
        {shown.length === 0 ? (
          <div className="club-notes-nomatch">
            <p className="club-notes-empty">No notes match.</p>
            <Button size="sm" onClick={onClearFilters}>
              {filters.query.trim() !== ""
                ? "Clear search"
                : "Show every colour"}
            </Button>
          </div>
        ) : (
          <div className="club-notes-all">
            {shown.map((n) => (
              <NoteCard
                key={n.id}
                note={n}
                book={book}
                place={placeLabel(n, structure)}
                actions={actions}
              />
            ))}
          </div>
        )}
        {ahead}
      </div>
    </>
  );
}

/** Notes: the club's notes on its book laid out like the Book Map, with the count still ahead of you. */
export function ClubNotes({ club, me }: { club: Club; me: UserId }) {
  const book = club.current?.book ?? null;
  const notes = useClubNotes(club, me);
  const structure = useBookStructure(book);
  const phone = useMediaQuery(PHONE_QUERY);
  const [query, setQuery] = useState("");
  const [searchOpen, setSearchOpen] = useState(false);
  const [scope, setScope] = useState<SearchScope>("both");
  const [color, setColor] = useState<HighlightColor | null>(null);
  const [view, setView] = useState<MapView>("chapters");
  const [sort, setSort] = useState<SortKey>("book");
  const mine = club.progress.find((p) => p.userId === me);
  const notTracked = mine?.state === "not_tracked";
  const percent = notTracked ? null : (mine?.percent ?? null);
  const all = notes.status === "success" ? notes.notes : [];
  const { actions, dialogs } = useNoteDialogs(book, all);
  const searching = query.trim() !== "";
  const filters = { color, query, scope };
  const matches = searching ? filterNotes(all, filters).length : 0;
  const mapped =
    structure.status === "success" && structure.structure.kind !== "single";
  const clearFilters = () => {
    setQuery("");
    setColor(null);
  };
  const searchField = (phone ? searchOpen || query !== "" : true) && (
    <SearchField
      query={query}
      onChange={setQuery}
      autoFocus={phone && searchOpen}
    />
  );
  const controls = (
    <div
      className={phone ? "club-notes-controls is-phone" : "club-notes-controls"}
    >
      {!phone && searchField}
      {searching && <ScopeSwitch scope={scope} onChange={setScope} />}
      <ColourFilter color={color} onChange={setColor} />
      {mapped && (
        <span className="club-notes-view">
          <ViewSwitch view={view} onChange={setView} />
          {view === "all" && <SortMenu sort={sort} onChange={setSort} />}
        </span>
      )}
    </div>
  );
  const ahead = (
    <Ahead
      count={notes.status === "success" ? notes.lockedCount : 0}
      notTracked={notTracked}
    />
  );
  return (
    <section className="club-notes" aria-labelledby="club-notes-title">
      <div className="club-notes-head">
        <h2 id="club-notes-title" className="club-card-title">
          Notes{" "}
          {all.length > 0 && (
            <span className="clubs-count" data-testid="club-notes-count">
              {searching
                ? `${matches} match${matches === 1 ? "" : "es"} for “${query.trim()}” in ${all.length}`
                : all.length}
            </span>
          )}
        </h2>
        {phone && all.length > 0 && (
          <button
            type="button"
            className="club-notes-search-btn"
            aria-label="Search passages and notes"
            aria-expanded={searchOpen || query !== ""}
            onClick={() => {
              if (searchOpen) setQuery("");
              setSearchOpen(!searchOpen);
            }}
          >
            <SearchGlyph size={16} />
          </button>
        )}
        {book && hasFile(book) && isMember(club.role) && (
          <ButtonLink
            to={`/books/${book.uuid}`}
            state={highlightsTab}
            data-testid="club-share-highlights"
          >
            <PlusGlyph />
            Share highlights
          </ButtonLink>
        )}
      </div>
      {phone && all.length > 0 && searchField}
      {notes.status === "members-only" ? (
        <p className="club-notes-empty">{MEMBERS_ONLY}</p>
      ) : notes.status === "pending" ? (
        <Loading label="Gathering the notes" />
      ) : notes.status === "error" ? (
        <div role="alert" className="club-notes-empty">
          The notes couldn’t be loaded.{" "}
          <Button size="sm" onClick={notes.retry}>
            Try again
          </Button>
        </div>
      ) : book === null || all.length === 0 ? (
        <div className="club-notes-none">
          <p className="club-notes-empty">
            {notTracked && notes.lockedCount > 0 ? NOT_TRACKED : NO_NOTES}
          </p>
          {!notTracked && (
            <Ahead count={notes.lockedCount} notTracked={false} />
          )}
        </div>
      ) : structure.status === "pending" ? (
        <Loading label="Laying out the chapters" />
      ) : structure.status === "error" || !mapped ? (
        <PlainList
          notes={all}
          structure={
            structure.status === "success"
              ? structure.structure
              : { kind: "single" }
          }
          book={book}
          filters={filters}
          actions={actions}
          failed={structure.status === "error" ? structure.retry : null}
          controls={controls}
          ahead={ahead}
          onClearFilters={clearFilters}
        />
      ) : (
        <NotesBoard
          key={book.uuid}
          notes={all}
          structure={structure.structure}
          book={book}
          me={me}
          percent={percent}
          filters={filters}
          view={view}
          sort={sort}
          onSort={setSort}
          onClearFilters={clearFilters}
          phone={phone}
          actions={actions}
          controls={controls}
          ahead={ahead}
        />
      )}
      {dialogs}
    </section>
  );
}
