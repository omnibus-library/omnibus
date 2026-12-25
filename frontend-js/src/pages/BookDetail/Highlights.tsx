import { type UseQueryResult, useQuery } from "@tanstack/react-query";
import { type ReactNode, useMemo } from "react";
import {
  type BookDetail,
  bookSharedNotesQuery,
  type ClubPerson,
  type Highlight,
  type SharedNotes,
  sharedNoteAsHighlight,
} from "../../api";
import {
  audienceOptions,
  audienceOptionsFor,
  useBookClubs,
} from "../../components/Audience/audience";
import { Button } from "../../components/Button/Button";
import { LockGlyph } from "../../components/Glyphs/Glyphs";
import { Loading } from "../../components/Loading/Loading";
import "../../components/Browse/Browse.css";
import { count } from "../../format";
import { COARSE_POINTER_QUERY, useMediaQuery } from "../../useMediaQuery";
import { EmptyNote } from "./EmptyNote";
import { HighlightCard } from "./HighlightCard";
import { type CardFor, CardList, Listing } from "./HighlightsBrowse";
import { sortHighlights } from "./highlightList";
import { highlightsQuery, useWish } from "./queries";
import { useBookStructure } from "./useBookStructure";
import { useHighlightActions } from "./useHighlightActions";
import "./Highlights.css";

/**
 * The passages the reader saved, as cards that turn into quote cards, beside the notes clubmates shared on the
 * book. `selecting` opens it in select mode, as the club page's Share highlights does.
 */
export function Highlights({
  book,
  selecting = false,
}: {
  book: BookDetail;
  selecting?: boolean;
}) {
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
    <Passages book={book} selecting={selecting} />
  );
}

const TITLE_ID = "bp-highlights-title";

function Head({
  count,
  searchLine,
  children,
}: {
  count: number;
  /** What a search says of itself, in place of the count. */
  searchLine?: string;
  children?: ReactNode;
}) {
  return (
    <div className="bp-section-head">
      <h2 id={TITLE_ID}>
        Highlights{" "}
        {count > 0 && (
          <span className="bp-count" data-testid="highlights-count">
            {searchLine ?? count}
          </span>
        )}
      </h2>
      {children}
    </div>
  );
}

/** The one line about the highlights still ahead of the reader, after the last chapter; only their count is known. */
function NotesAhead({ shared }: { shared: UseQueryResult<SharedNotes> }) {
  if (shared.isPending)
    return (
      <Loading
        kind="section"
        className="start"
        label="Looking for club highlights"
      />
    );
  if (shared.isError)
    return (
      <p className="hl-note" data-testid="shared-notes-error">
        Club highlights couldn’t load.{" "}
        <Button size="sm" onClick={() => void shared.refetch()}>
          Try again
        </Button>
      </p>
    );
  const locked = shared.data.lockedCount;
  if (locked === 0) return null;
  return (
    <p className="hl-ahead" data-testid="club-notes-ahead">
      <LockGlyph size={14} />
      {count(locked, "club highlight")} ahead
    </p>
  );
}

/** Other readers' notes you can read, in a highlight's shape, and their authors by note id. */
function useSharedNotes(book: BookDetail) {
  const shared = useQuery(bookSharedNotesQuery(book.uuid));
  const notes = useMemo(
    () => shared.data?.notes.map(sharedNoteAsHighlight) ?? [],
    [shared.data],
  );
  const authors = useMemo(
    () =>
      new Map<number, ClubPerson>(
        shared.data?.notes.map((n) => [n.id, n.author]) ?? [],
      ),
    [shared.data],
  );
  return { shared, notes, authors };
}

function Passages({
  book,
  selecting,
}: {
  book: BookDetail;
  selecting: boolean;
}) {
  const highlights = useQuery(highlightsQuery(book.uuid));
  const { shared, notes, authors } = useSharedNotes(book);
  const clubs = useBookClubs(book.uuid);
  const { structure, toc } = useBookStructure(book);
  const { actions, dialogs, bulk } = useHighlightActions(book);
  // Computed once for every card, which each would otherwise subscribe on its own.
  const coarse = useMediaQuery(COARSE_POINTER_QUERY);
  const list = highlights.data;
  // No club, nothing shared and no shared note: the tab shows nothing of clubs at all.
  const quiet =
    clubs.mine.length === 0 &&
    (list ?? []).every((h) => h.audience.audience === "private") &&
    notes.length === 0 &&
    (shared.data?.lockedCount ?? 0) === 0;
  // The cards name chapters as the map and rows do, so from the same structure.
  const chapters =
    structure.kind === "ready" ? structure.structure.chapters : toc;
  const card: CardFor = (highlight: Highlight, tick) => {
    const author = authors.get(highlight.id);
    return (
      <HighlightCard
        key={highlight.id}
        book={book}
        highlight={highlight}
        chapters={chapters}
        coarse={coarse}
        actions={actions}
        byline={
          author && {
            person: author,
            you: false,
            byAssistant: highlight.byAssistant,
          }
        }
        audience={
          quiet
            ? undefined
            : {
                value: highlight.audience,
                // Another reader's note wears its tag only: whose clubs see it is theirs to change.
                options: author
                  ? []
                  : audienceOptionsFor(
                      highlight.audience,
                      clubs.reading,
                      clubs.mine,
                    ),
                named: clubs.mine,
                tag: true,
              }
        }
        tick={tick}
      />
    );
  };
  const ahead = <NotesAhead shared={shared} />;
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
          {notes.length > 0 && (
            <CardList list={sortHighlights(notes, "book")} card={card} />
          )}
          {ahead}
        </>
      ) : (
        <Listing
          list={list}
          notes={notes}
          authors={authors}
          theirNoun="shared highlight"
          structure={structure}
          card={card}
          coarse={coarse}
          placing="Placing your highlights"
          head={(tools, searchLine) => (
            <Head count={list.length} searchLine={searchLine}>
              {tools}
            </Head>
          )}
          footer={ahead}
          select={
            quiet
              ? undefined
              : { bulk, shareOptions: audienceOptions(clubs.reading) }
          }
          selecting={selecting}
        />
      )}
      {dialogs}
    </section>
  );
}
