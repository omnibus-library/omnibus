import { useQuery } from "@tanstack/react-query";
import { type ReactNode, useMemo } from "react";
import {
  type BookDetail,
  type BookUuid,
  type Club,
  type ClubPerson,
  clubNotesQuery,
  type Highlight,
  hasFile,
  sharedNoteAsHighlight,
  type UserId,
} from "../../api";
import {
  audienceOptionsFor,
  useBookClubs,
} from "../../components/Audience/audience";
import { Button, ButtonLink } from "../../components/Button/Button";
import { LockGlyph, PlusGlyph } from "../../components/Glyphs/Glyphs";
import { Loading } from "../../components/Loading/Loading";
import { count } from "../../format";
import { COARSE_POINTER_QUERY, useMediaQuery } from "../../useMediaQuery";
import { HighlightCard } from "../BookDetail/HighlightCard";
import { type CardFor, Listing } from "../BookDetail/HighlightsBrowse";
import { highlightsQuery } from "../BookDetail/queries";
import type { Chapter } from "../BookDetail/readout";
import { useBookStructure } from "../BookDetail/useBookStructure";
import { useHighlightActions } from "../BookDetail/useHighlightActions";
import { isMember } from "../Clubs/clubsView";
import { ownClubNotes } from "./notesView";
import "../BookDetail/Highlights.css";
import "./ClubNotes.css";

/** The empty Notes tab's line. */
export const NO_NOTES = "Highlights shared with the club show here.";
/** Said when the reader's place in the book isn't tracked, so no highlight can unlock for them. */
export const NOT_TRACKED =
  "Your place in this book isn’t tracked, so shared highlights stay closed.";

/** Said to a server admin who isn't a member: the club's highlights are its members' alone. */
export const MEMBERS_ONLY = "Only members see the club’s highlights.";

/** Where Share highlights lands: the book's Highlights tab, in select mode. */
const shareHighlights = { tab: "highlights", select: true } as const;

const NO_AUTHORS: ReadonlyMap<number, ClubPerson> = new Map();

/**
 * The club's notes on its current book, in a highlight's shape: other members' unlocked ones and your own
 * shared with the club, which the club's route leaves out, with the others' authors by note id. Between books
 * there are none to ask for, and a server admin outside the club may not read them.
 */
export function useClubNotes(club: Club) {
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
  const notes = useMemo(
    () => [
      ...(shared.data?.notes.map(sharedNoteAsHighlight) ?? []),
      ...ownClubNotes(own.data ?? [], club.id),
    ],
    [shared.data, own.data, club.id],
  );
  const authors = useMemo(
    () =>
      new Map<number, ClubPerson>(
        shared.data?.notes.map((n) => [n.id, n.author]) ?? [],
      ),
    [shared.data],
  );
  const retry = () => {
    void shared.refetch();
    if (reads) void own.refetch();
  };
  if (!member) return { status: "members-only" as const, retry };
  if (book === null)
    return {
      status: "success" as const,
      notes: [],
      authors: NO_AUTHORS,
      lockedCount: 0,
      retry,
    };
  if (shared.isError || own.isError) return { status: "error" as const, retry };
  if (shared.isPending || (reads && own.isPending))
    return { status: "pending" as const, retry };
  return {
    status: "success" as const,
    notes,
    authors,
    lockedCount: shared.data.lockedCount,
    retry,
  };
}

/**
 * The cards for a club's notes, each naming its author, and the dialogs their actions open. Your own carry
 * your recolour, delete and who can see it, without the tag: every note here is the club's.
 */
export function useClubNoteCards(
  book: BookDetail,
  club: Club,
  me: UserId,
  authors: ReadonlyMap<number, ClubPerson>,
) {
  const { actions, dialogs } = useHighlightActions(book);
  const clubs = useBookClubs(book.uuid);
  const coarse = useMediaQuery(COARSE_POINTER_QUERY);
  const self = club.members.find((m) => m.id === me);
  const you: ClubPerson = {
    id: me,
    name: self?.name ?? "You",
    hasAvatar: self?.hasAvatar ?? false,
  };
  const cardWith =
    (chapters: readonly Chapter[]): CardFor =>
    (highlight: Highlight) => {
      const author = authors.get(highlight.id);
      return (
        <HighlightCard
          key={highlight.id}
          book={book}
          highlight={highlight}
          chapters={chapters}
          coarse={coarse}
          actions={actions}
          byline={{
            person: author ?? you,
            you: author === undefined,
            byAssistant: highlight.byAssistant,
          }}
          audience={
            author
              ? undefined
              : {
                  value: highlight.audience,
                  options: audienceOptionsFor(
                    highlight.audience,
                    clubs.reading,
                    clubs.mine,
                  ),
                  named: clubs.mine,
                  tag: false,
                }
          }
        />
      );
    };
  return { cardWith, coarse, dialogs };
}

/** The line at the foot of the list: how many highlights lie ahead, or why none can open. */
function Ahead({
  count: ahead,
  notTracked,
}: {
  count: number;
  notTracked: boolean;
}) {
  if (!notTracked && ahead === 0) return null;
  return (
    <p className="hl-ahead" data-testid="club-notes-ahead">
      <LockGlyph size={14} />
      {notTracked ? NOT_TRACKED : `${count(ahead, "highlight")} ahead of you`}
    </p>
  );
}

/** The Highlights heading, its count and Share highlights, around the tools the list gives it. */
function Head({
  club,
  book,
  total,
  searchLine,
  children,
}: {
  club: Club;
  book: BookDetail | null;
  total: number;
  /** What a search says of itself, in place of the count. */
  searchLine?: string;
  children?: ReactNode;
}) {
  return (
    <div className="bp-section-head club-notes-head">
      <h2 id="club-notes-title">
        Highlights{" "}
        {total > 0 && (
          <span className="bp-count" data-testid="club-notes-count">
            {searchLine ?? total}
          </span>
        )}
      </h2>
      {book && hasFile(book) && isMember(club.role) && (
        <ButtonLink
          to={`/books/${book.uuid}`}
          state={shareHighlights}
          size="sm"
          data-testid="club-share-highlights"
        >
          <PlusGlyph />
          <span>
            Share <span className="club-share-what">highlights</span>
          </span>
        </ButtonLink>
      )}
      {children}
    </div>
  );
}

/** The club's notes on one book, laid out by the Book Map: keyed by the book, so the next one starts afresh. */
function BookNotes({
  club,
  me,
  book,
  notes,
  authors,
  ahead,
}: {
  club: Club;
  me: UserId;
  book: BookDetail;
  notes: readonly Highlight[];
  authors: ReadonlyMap<number, ClubPerson>;
  ahead: ReactNode;
}) {
  const { structure, toc } = useBookStructure(book);
  const { cardWith, coarse, dialogs } = useClubNoteCards(
    book,
    club,
    me,
    authors,
  );
  const chapters =
    structure.kind === "ready" ? structure.structure.chapters : toc;
  return (
    <>
      <Listing
        list={notes}
        authors={authors}
        theirNoun="club highlight"
        structure={structure}
        card={cardWith(chapters)}
        coarse={coarse}
        placing="Placing the highlights"
        head={(tools, searchLine) => (
          <Head
            club={club}
            book={book}
            total={notes.length}
            searchLine={searchLine}
          >
            {tools}
          </Head>
        )}
        footer={ahead}
      />
      {dialogs}
    </>
  );
}

/** Highlights: the club's highlights on its book laid out like the Book Map, with the count still ahead of you. */
export function ClubNotes({ club, me }: { club: Club; me: UserId }) {
  const book = club.current?.book ?? null;
  const notes = useClubNotes(club);
  const mine = club.progress.find((p) => p.userId === me);
  const notTracked = mine?.state === "not_tracked";
  const settled = notes.status === "success" ? notes : null;
  const ahead = (
    <Ahead count={settled?.lockedCount ?? 0} notTracked={notTracked} />
  );
  return (
    <section
      className="bp-highlights club-notes"
      aria-labelledby="club-notes-title"
      tabIndex={-1}
    >
      {notes.status === "members-only" ? (
        <>
          <Head club={club} book={book} total={0} />
          <p className="club-notes-empty">{MEMBERS_ONLY}</p>
        </>
      ) : notes.status === "pending" ? (
        <>
          <Head club={club} book={book} total={0} />
          <Loading
            kind="section"
            className="start"
            label="Gathering the highlights"
          />
        </>
      ) : notes.status === "error" ? (
        <>
          <Head club={club} book={book} total={0} />
          <div role="alert" className="club-notes-empty">
            The highlights couldn’t be loaded.{" "}
            <Button size="sm" onClick={notes.retry}>
              Try again
            </Button>
          </div>
        </>
      ) : book === null || notes.notes.length === 0 ? (
        <>
          <Head club={club} book={book} total={0} />
          <p className="club-notes-empty">
            {notTracked && notes.lockedCount > 0 ? NOT_TRACKED : NO_NOTES}
          </p>
          {!notTracked && (
            <Ahead count={notes.lockedCount} notTracked={false} />
          )}
        </>
      ) : (
        <BookNotes
          key={book.uuid}
          club={club}
          me={me}
          book={book}
          notes={notes.notes}
          authors={notes.authors}
          ahead={ahead}
        />
      )}
    </section>
  );
}
