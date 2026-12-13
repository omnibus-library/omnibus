import { useMutation } from "@tanstack/react-query";
import { type DragEvent, type KeyboardEvent, useState } from "react";
import { Link } from "react-router";
import {
  type BookUuid,
  type Club,
  type ClubSuggestion,
  removeSuggestion,
  reorderSuggestions,
  startClubBook,
  type UserId,
} from "../../api";
import { Button } from "../../components/Button/Button";
import {
  CaretLeftGlyph,
  ChevronRightGlyph,
  PlusGlyph,
} from "../../components/Glyphs/Glyphs";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { ClubThumb } from "../Clubs/ClubParts";
import { type ClubDialogKind, useRefresh } from "./ClubDialogs";
import { moveItem, pastByYear, spanLabel } from "./clubView";

/** How many past books the tab shows before All. */
const PAST_SHOWN = 8;

type RowProps = {
  suggestion: ClubSuggestion;
  index: number;
  me: UserId;
  manages: boolean;
  /** Between books, a manager starts any suggestion from its row. */
  startable: boolean;
  busy: boolean;
  onMove: (from: number, to: number) => void;
  onRemove: (uuid: BookUuid) => void;
  onStart: (uuid: BookUuid) => void;
  drag: {
    from: number | null;
    over: number | null;
    start: (index: number) => void;
    enter: (index: number) => void;
    drop: () => void;
    end: () => void;
  };
};

function SuggestionRow({
  suggestion,
  index,
  me,
  manages,
  startable,
  busy,
  onMove,
  onRemove,
  onStart,
  drag,
}: RowProps) {
  const { book, suggestedBy } = suggestion;
  const yours = suggestedBy?.id === me;
  const onHandleKey = (event: KeyboardEvent<HTMLButtonElement>) => {
    const to = { ArrowUp: index - 1, ArrowDown: index + 1 }[event.key];
    if (to === undefined) return;
    event.preventDefault();
    onMove(index, to);
  };
  const dragProps = manages
    ? {
        draggable: true,
        onDragStart: (e: DragEvent) => {
          e.dataTransfer.effectAllowed = "move";
          drag.start(index);
        },
        onDragEnter: () => drag.enter(index),
        onDragOver: (e: DragEvent) => e.preventDefault(),
        onDrop: (e: DragEvent) => {
          e.preventDefault();
          drag.drop();
        },
        onDragEnd: drag.end,
      }
    : {};
  return (
    <li
      className="club-next"
      data-testid="club-suggestion"
      data-dragging={drag.from === index ? "" : undefined}
      data-over={drag.over === index && drag.from !== index ? "" : undefined}
      {...dragProps}
    >
      {manages && (
        <button
          type="button"
          className="club-handle"
          aria-label={`Move ${book.title}, number ${index + 1}`}
          aria-describedby="club-order-help"
          disabled={busy}
          onKeyDown={onHandleKey}
        >
          <span aria-hidden="true">≡</span>
        </button>
      )}
      <span className="club-next-n">{index + 1}</span>
      <ClubThumb book={book} />
      <div className="club-search-text">
        <p className="club-search-title">
          <Link to={`/books/${book.uuid}`}>{book.title}</Link>
        </p>
        <p className="club-search-sub">{book.authors.join(", ")}</p>
      </div>
      {(manages || yours) && !startable && (
        <Button
          variant="ghost"
          size="sm"
          disabled={busy}
          aria-label={`Remove ${book.title}`}
          onClick={() => onRemove(book.uuid)}
        >
          Remove
        </Button>
      )}
      {suggestedBy && (
        <span className="club-next-by">
          <UserAvatar
            user={suggestedBy}
            className="club-av club-av-sm"
            photoClassName="club-av-photo"
          />
          {yours ? "You" : suggestedBy.name}
        </span>
      )}
      {startable && (
        <Button
          size="sm"
          variant="primary"
          disabled={busy}
          aria-label={`Start ${book.title}`}
          onClick={() => onStart(book.uuid)}
        >
          Start
        </Button>
      )}
    </li>
  );
}

/** Up next in the owner's order: a manager drags (or moves with the arrow keys) any book anywhere, a member removes their own. */
function UpNext({
  club,
  me,
  onDialog,
}: {
  club: Club;
  me: UserId;
  onDialog: (dialog: ClubDialogKind) => void;
}) {
  const manages = club.role === "owner" || club.role === "admin";
  const refresh = useRefresh(club.id);
  // The order on screen while a reorder is out, so a dropped row stays where it was dropped.
  const [order, setOrder] = useState<BookUuid[] | null>(null);
  const [from, setFrom] = useState<number | null>(null);
  const [over, setOver] = useState<number | null>(null);
  const reorder = useMutation({
    mutationFn: (uuids: BookUuid[]) => reorderSuggestions(club.id, uuids),
    onSettled: async () => {
      await refresh();
      setOrder(null);
    },
  });
  const remove = useMutation({
    mutationFn: (uuid: BookUuid) => removeSuggestion(club.id, uuid),
    onSuccess: () => refresh(),
  });
  const start = useMutation({
    mutationFn: (uuid: BookUuid) => startClubBook(club.id, uuid),
    onSuccess: () => refresh(),
  });
  const shown = order
    ? order.flatMap(
        (uuid) => club.upNext.find((s) => s.book.uuid === uuid) ?? [],
      )
    : club.upNext;
  const move = (a: number, b: number) => {
    const next = moveItem(
      shown.map((s) => s.book.uuid),
      a,
      b,
    );
    if (next.every((uuid, i) => uuid === shown[i]?.book.uuid)) return;
    setOrder(next);
    reorder.mutate(next);
  };
  const busy = reorder.isPending || remove.isPending || start.isPending;
  const error = reorder.error ?? remove.error ?? start.error;
  const member = club.role === "owner" || club.role === "member";
  return (
    <section className="club-upnext" aria-labelledby="club-upnext-title">
      <div className="club-card-head">
        <h2 id="club-upnext-title" className="club-card-title">
          Up next <span className="clubs-count">{club.upNext.length}</span>
        </h2>
        {member && (
          <Button size="sm" onClick={() => onDialog({ kind: "suggest" })}>
            <PlusGlyph />
            Suggest a book
          </Button>
        )}
      </div>
      {shown.length === 0 ? (
        <p className="club-dialog-copy">No suggestions yet.</p>
      ) : (
        <ol className="club-nexts">
          {shown.map((suggestion, index) => (
            <SuggestionRow
              key={suggestion.book.uuid}
              suggestion={suggestion}
              index={index}
              me={me}
              manages={manages}
              startable={manages && club.current === null}
              busy={busy}
              onMove={move}
              onRemove={(uuid) => remove.mutate(uuid)}
              onStart={(uuid) => start.mutate(uuid)}
              drag={{
                from,
                over,
                start: setFrom,
                enter: setOver,
                drop: () => {
                  if (from !== null && over !== null) move(from, over);
                },
                end: () => {
                  setFrom(null);
                  setOver(null);
                },
              }}
            />
          ))}
        </ol>
      )}
      {manages && shown.length > 1 && (
        <p id="club-order-help" className="club-search-sub">
          Drag to order
        </p>
      )}
      {error && (
        <p role="alert" className="club-dialog-error">
          {error.message}
        </p>
      )}
    </section>
  );
}

/** Past books by year: the latest few here, every one under All. */
function PastBooks({ club }: { club: Club }) {
  const [all, setAll] = useState(false);
  const books = all ? club.pastBooks : club.pastBooks.slice(0, PAST_SHOWN);
  if (club.pastBooks.length === 0) return null;
  return (
    <section className="club-past" aria-labelledby="club-past-title">
      {all && (
        <button
          type="button"
          className="club-all club-back"
          onClick={() => setAll(false)}
        >
          <CaretLeftGlyph size={14} />
          Books
        </button>
      )}
      <div className="club-card-head">
        <h2 id="club-past-title" className="club-card-title">
          Past books{" "}
          <span className="clubs-count">{club.pastBooks.length}</span>
        </h2>
        {!all && club.pastBooks.length > PAST_SHOWN && (
          <button
            type="button"
            className="club-all"
            onClick={() => setAll(true)}
          >
            All
            <ChevronRightGlyph size={14} />
          </button>
        )}
      </div>
      {pastByYear(books).map(({ year, books: inYear }) => (
        <div key={year} className="club-year">
          <h3 className="club-subhead">
            {year} <span className="clubs-count">{inYear.length}</span>
          </h3>
          <ul className="club-past-grid">
            {inYear.map((past) => (
              <li key={`${past.book.uuid}:${past.startedAt}`}>
                <Link
                  to={`/books/${past.book.uuid}`}
                  className="club-past-book"
                >
                  <ClubThumb book={past.book} size="md" />
                  <span className="club-search-title">{past.book.title}</span>
                  <span className="club-search-sub">{spanLabel(past)}</span>
                </Link>
              </li>
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}

/** Books: up next beside the club's past books. */
export function Books({
  club,
  me,
  onDialog,
}: {
  club: Club;
  me: UserId;
  onDialog: (dialog: ClubDialogKind) => void;
}) {
  return (
    <div className="club-columns club-books">
      <UpNext club={club} me={me} onDialog={onDialog} />
      <PastBooks club={club} />
    </div>
  );
}
