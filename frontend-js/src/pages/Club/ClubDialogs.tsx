import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useRef, useState } from "react";
import {
  type Book,
  type Club,
  type ClubMember,
  type ClubPerson,
  cancelInvitation,
  clubNotesKey,
  clubQuery,
  deleteClub,
  finishClubBook,
  invitableQuery,
  inviteReader,
  isWishlistOnly,
  leaveClub,
  removeMember,
  searchBooks,
  startClubBook,
  suggestClubBook,
  transferOwnership,
  type UserId,
} from "../../api";
import { Button } from "../../components/Button/Button";
import { ConfirmDialog } from "../../components/ConfirmModal/ConfirmModal";
import { SearchGlyph } from "../../components/Glyphs/Glyphs";
import { BusyLabel, RowSkeletons } from "../../components/Loading/Loading";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { useDebounced } from "../../useDebounced";
import { EditClubDialog } from "../Clubs/ClubForm";
import { ClubDialog, ClubPickerDialog, ClubThumb } from "../Clubs/ClubParts";
import { stillReadingLine } from "./clubView";

/** Which of the club page's dialogs is open. */
export type ClubDialogKind =
  | { kind: "invite" }
  | { kind: "edit" }
  | { kind: "handover" }
  | { kind: "finish" }
  | { kind: "delete" }
  | { kind: "leave" }
  | { kind: "pick" }
  | { kind: "suggest" }
  | { kind: "remove"; member: ClubMember };

/** Refetches the club, its notes and your list of clubs after a write to it; an open invite search holds still. */
function useRefresh(id: number) {
  const client = useQueryClient();
  return () =>
    Promise.all([
      client.invalidateQueries({
        queryKey: clubQuery(id).queryKey,
        exact: true,
      }),
      client.invalidateQueries({ queryKey: clubNotesKey(id) }),
      client.invalidateQueries({ queryKey: ["clubs", "mine"] }),
    ]);
}

function SearchField({
  label,
  value,
  onChange,
}: {
  label: string;
  value: string;
  onChange: (value: string) => void;
}) {
  return (
    <div className="club-searchbox">
      <SearchGlyph />
      <input
        type="search"
        className="club-input"
        placeholder={label}
        aria-label={label}
        // biome-ignore lint/a11y/noAutofocus: the dialog opens to search
        autoFocus
        value={value}
        onChange={(e) => onChange(e.target.value)}
      />
    </div>
  );
}

/** A search of everyone on the server who isn't in the club, each with Invite. */
function InviteDialog({ club, onClose }: { club: Club; onClose: () => void }) {
  const [q, setQ] = useState("");
  const query = useDebounced(q.trim());
  const people = useQuery(invitableQuery(club.id, query));
  const [invited, setInvited] = useState<UserId[]>([]);
  const refresh = useRefresh(club.id);
  const invite = useMutation({
    mutationFn: (id: UserId) => inviteReader(club.id, id),
    onSuccess: (_, id) => {
      setInvited((ids) => [...ids, id]);
      void refresh();
    },
  });
  // Someone just invited leaves the server's list; they stay here, marked.
  const seen = useRef(new Map<UserId, ClubPerson>());
  for (const p of people.data ?? []) seen.current.set(p.id, p);
  const rows = [
    ...(people.data ?? []),
    ...invited.flatMap((id) =>
      people.data?.some((p) => p.id === id) ? [] : (seen.current.get(id) ?? []),
    ),
  ];
  return (
    <ClubPickerDialog
      testId="invite-reader"
      title="Invite a reader"
      onClose={onClose}
    >
      <SearchField label="Search readers" value={q} onChange={setQ} />
      {people.isPending ? (
        <RowSkeletons count={3} />
      ) : people.isError ? (
        <p role="alert" className="club-dialog-error">
          {people.error.message}
        </p>
      ) : rows.length === 0 ? (
        <p className="club-dialog-copy">No one else to invite.</p>
      ) : (
        <ul className="club-search">
          {rows.map((person) => (
            <li key={person.id} className="club-search-row">
              <UserAvatar
                user={person}
                className="club-av"
                photoClassName="club-av-photo"
              />
              <p className="club-search-text club-search-title">
                {person.name}
              </p>
              {invited.includes(person.id) ? (
                <span className="club-search-sub">Invited</span>
              ) : (
                <Button
                  size="sm"
                  disabled={invite.isPending}
                  aria-label={`Invite ${person.name}`}
                  onClick={() => invite.mutate(person.id)}
                >
                  <BusyLabel
                    busy={invite.isPending && invite.variables === person.id}
                    label="Invite"
                    busyLabel="Inviting…"
                  />
                </Button>
              )}
            </li>
          ))}
        </ul>
      )}
      {invite.isError && (
        <p role="alert" className="club-dialog-error">
          {invite.error.message}
        </p>
      )}
    </ClubPickerDialog>
  );
}

/** What the library and the club know of a book, for a search row's second line. */
function bookNote(book: Book, club: Club): string {
  const by = club.upNext.find((s) => s.book.uuid === book.uuid)?.suggestedBy;
  if (club.upNext.some((s) => s.book.uuid === book.uuid))
    return by ? `Up next · ${by.name}` : "Up next";
  const past = club.pastBooks.find((p) => p.book.uuid === book.uuid);
  if (past?.finishedAt)
    return `Past book, ${new Date(past.finishedAt * 1000).getFullYear()}`;
  if (isWishlistOnly(book)) return "Wishlist only";
  if (book.formats.length === 0) return "Paper copy";
  return book.formats.join(" and ");
}

/** Searches the library for a book to start (`pick`) or put on up next (`suggest`). */
function BookPickerDialog({
  club,
  mode,
  onClose,
}: {
  club: Club;
  mode: "pick" | "suggest";
  onClose: () => void;
}) {
  const [q, setQ] = useState("");
  const query = useDebounced(q.trim());
  const results = useQuery({
    queryKey: ["clubs", "book-search", query],
    queryFn: ({ signal }) => searchBooks(query, signal),
    enabled: query.length > 0,
  });
  const refresh = useRefresh(club.id);
  const act = useMutation({
    mutationFn: (book: Book) =>
      mode === "pick"
        ? startClubBook(club.id, book.uuid)
        : suggestClubBook(club.id, book.uuid),
    onSuccess: async () => {
      await refresh();
      if (mode === "pick") onClose();
    },
  });
  const [added, setAdded] = useState<string[]>([]);
  // Before a search, picking offers up next; suggesting has nothing to offer yet.
  const books: Book[] =
    query.length > 0
      ? (results.data?.books ?? [])
      : mode === "pick"
        ? club.upNext.map((s) => s.book)
        : [];
  const action = mode === "pick" ? "Start" : "Suggest";
  return (
    <ClubPickerDialog
      testId={mode === "pick" ? "pick-book" : "suggest-book"}
      title={mode === "pick" ? "Pick a book" : "Suggest a book"}
      onClose={onClose}
    >
      <SearchField label="Search the library" value={q} onChange={setQ} />
      {query.length > 0 && results.isPending ? (
        <RowSkeletons count={3} avatar={false} />
      ) : results.isError ? (
        <p role="alert" className="club-dialog-error">
          {results.error.message}
        </p>
      ) : query.length > 0 && books.length === 0 ? (
        <p className="club-dialog-copy">No books match.</p>
      ) : (
        <ul className="club-search">
          {books.map((book) => {
            const listed =
              added.includes(book.uuid) ||
              (mode === "suggest" &&
                club.upNext.some((s) => s.book.uuid === book.uuid));
            const current = club.current?.book.uuid === book.uuid;
            return (
              <li key={book.uuid} className="club-search-row">
                <ClubThumb book={book} />
                <div className="club-search-text">
                  <p className="club-search-title">{book.title}</p>
                  <p className="club-search-sub">
                    {[book.authors.join(", "), bookNote(book, club)]
                      .filter(Boolean)
                      .join(" · ")}
                  </p>
                </div>
                {current ? (
                  <span className="club-search-sub">Reading now</span>
                ) : listed ? (
                  <span className="club-search-sub">Up next</span>
                ) : (
                  <Button
                    size="sm"
                    variant={mode === "pick" ? "primary" : "default"}
                    disabled={act.isPending}
                    aria-label={`${action} ${book.title}`}
                    onClick={() =>
                      act.mutate(book, {
                        onSuccess: () => setAdded((a) => [...a, book.uuid]),
                      })
                    }
                  >
                    <BusyLabel
                      busy={act.isPending && act.variables?.uuid === book.uuid}
                      label={action}
                      busyLabel={mode === "pick" ? "Starting…" : "Adding…"}
                    />
                  </Button>
                )}
              </li>
            );
          })}
        </ul>
      )}
      {act.isError && (
        <p role="alert" className="club-dialog-error">
          {act.error.message}
        </p>
      )}
    </ClubPickerDialog>
  );
}

type Next = "start" | "pick" | "later";

/** Finish: says who is still reading, then what comes next: the first of up next, another pick, or nothing yet. */
function FinishDialog({
  club,
  onClose,
  onPick,
}: {
  club: Club;
  onClose: () => void;
  onPick: () => void;
}) {
  const next = club.upNext[0]?.book ?? null;
  const [choice, setChoice] = useState<Next>(next ? "start" : "later");
  const name = useId();
  const refresh = useRefresh(club.id);
  // The page drops the finished book; the title keeps it while the dialog is open.
  const [title] = useState(club.current?.book.title ?? "the book");
  // Once the finish has gone through, a retry only starts the next book.
  const finished = useRef(false);
  const finish = useMutation({
    mutationFn: async () => {
      if (!finished.current) {
        await finishClubBook(club.id);
        finished.current = true;
      }
      if (choice === "start" && next) await startClubBook(club.id, next.uuid);
    },
    onSuccess: async () => {
      await refresh();
      if (choice === "pick") onPick();
      else onClose();
    },
    onError: () => {
      if (finished.current) void refresh();
    },
  });
  const options: [Next, string, string | null][] = [
    ...(next
      ? [
          ["start", `Start ${next.title}`, "Next in line"] as [
            Next,
            string,
            string,
          ],
        ]
      : []),
    ["pick", "Pick another book", null],
    ["later", "Decide later", null],
  ];
  const still = stillReadingLine(club.progress);
  return (
    <ClubDialog
      testId="finish-book"
      title={`Finish ${title}?`}
      busy={finish.isPending}
      onClose={onClose}
      error={finish.error?.message}
      submit={{
        label: "Finish",
        busyLabel: "Finishing…",
        onClick: () => finish.mutate(),
      }}
    >
      {still && <p className="club-dialog-copy">{still}</p>}
      <fieldset className="club-radios">
        <legend className="club-field-label">What’s next</legend>
        {options.map(([value, label, note]) => (
          <label key={value} className="club-radio">
            <input
              type="radio"
              name={name}
              checked={choice === value}
              onChange={() => setChoice(value)}
            />
            <span>
              {label}
              {note && <span className="club-radio-note">{note}</span>}
            </span>
          </label>
        ))}
      </fieldset>
    </ClubDialog>
  );
}

/** Hand over ownership: one of the other members takes the club; you stay a member. */
function HandOverDialog({
  club,
  onClose,
}: {
  club: Club;
  onClose: () => void;
}) {
  const others = club.members.filter((m) => !m.isOwner);
  const [to, setTo] = useState<UserId | null>(others[0]?.id ?? null);
  const name = useId();
  const refresh = useRefresh(club.id);
  const hand = useMutation({
    mutationFn: (id: UserId) => transferOwnership(club.id, id),
    onSuccess: async () => {
      await refresh();
      onClose();
    },
  });
  return (
    <ClubDialog
      testId="hand-over"
      title="Hand over ownership"
      busy={hand.isPending}
      onClose={onClose}
      error={hand.error?.message}
      submit={{
        label: "Hand over",
        busyLabel: "Handing over…",
        disabled: to === null,
        onClick: () => to !== null && hand.mutate(to),
      }}
    >
      {others.length === 0 ? (
        <p className="club-dialog-copy">No other members yet.</p>
      ) : (
        <fieldset className="club-radios">
          <legend className="sr-only">New owner</legend>
          {others.map((member) => (
            <label key={member.id} className="club-radio">
              <input
                type="radio"
                name={name}
                checked={to === member.id}
                onChange={() => setTo(member.id)}
              />
              <UserAvatar
                user={member}
                className="club-av"
                photoClassName="club-av-photo"
              />
              <span>{member.name}</span>
            </label>
          ))}
        </fieldset>
      )}
      <p className="club-dialog-copy">You stay a member.</p>
    </ClubDialog>
  );
}

/** A one-step confirmation over a write, its refusal shown in the dialog. */
function ConfirmWrite({
  testId,
  title,
  body,
  action,
  busyLabel,
  run,
  onClose,
  onDone,
}: {
  testId: string;
  title: string;
  body: string;
  action: string;
  busyLabel: string;
  run: () => Promise<void>;
  onClose: () => void;
  onDone: () => void;
}) {
  const write = useMutation({ mutationFn: run, onSuccess: onDone });
  return (
    <ConfirmDialog
      testId={testId}
      title={title}
      body={body}
      action={action}
      busyLabel={busyLabel}
      busy={write.isPending}
      note={
        write.isError && (
          <p role="alert" className="club-dialog-error">
            {write.error.message}
          </p>
        )
      }
      onCancel={onClose}
      onConfirm={() => write.mutate()}
    />
  );
}

/** The open dialog, if any. `onGone` runs once you are out of the club, by leaving or deleting it. */
export function ClubDialogs({
  club,
  dialog,
  onOpen,
  onClose,
  onGone,
}: {
  club: Club;
  dialog: ClubDialogKind | null;
  onOpen: (dialog: ClubDialogKind) => void;
  onClose: () => void;
  onGone: () => void;
}) {
  const refresh = useRefresh(club.id);
  const closeAfter = async () => {
    await refresh();
    onClose();
  };
  switch (dialog?.kind) {
    case undefined:
      return null;
    case "invite":
      return <InviteDialog club={club} onClose={onClose} />;
    case "edit":
      return (
        <EditClubDialog club={club} onClose={onClose} onSaved={closeAfter} />
      );
    case "handover":
      return <HandOverDialog club={club} onClose={onClose} />;
    case "finish":
      return (
        <FinishDialog
          club={club}
          onClose={onClose}
          onPick={() => onOpen({ kind: "pick" })}
        />
      );
    case "pick":
    case "suggest":
      return (
        <BookPickerDialog club={club} mode={dialog.kind} onClose={onClose} />
      );
    case "delete":
      return (
        <ConfirmWrite
          testId="delete-club"
          title={`Delete ${club.name}?`}
          body="Shared highlights become private again."
          action="Delete"
          busyLabel="Deleting…"
          run={() => deleteClub(club.id)}
          onClose={onClose}
          onDone={onGone}
        />
      );
    case "leave":
      return (
        <ConfirmWrite
          testId="leave-club"
          title={`Leave ${club.name}?`}
          body="Your highlights stay with the club."
          action="Leave"
          busyLabel="Leaving…"
          run={() => leaveClub(club.id)}
          onClose={onClose}
          onDone={onGone}
        />
      );
    case "remove":
      return (
        <ConfirmWrite
          testId="remove-member"
          title={`Remove ${dialog.member.name}?`}
          body={`Highlights ${dialog.member.name} shared stay with the club.`}
          action="Remove"
          busyLabel="Removing…"
          run={() => removeMember(club.id, dialog.member.id)}
          onClose={onClose}
          onDone={closeAfter}
        />
      );
    default: {
      const _exhaustive: never = dialog;
      return _exhaustive;
    }
  }
}

/** Withdraws an invitation; the button on its row in Members. */
export function useCancelInvitation(club: Club) {
  const refresh = useRefresh(club.id);
  return useMutation({
    mutationFn: (id: UserId) => cancelInvitation(club.id, id),
    onSuccess: () => refresh(),
  });
}

export { useRefresh };
