import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";
import {
  type AudienceChoice,
  type BookUuid,
  type Club,
  clubNotesQuery,
  hasFile,
  ONLY_ME,
  setHighlightAudience,
  type UserId,
} from "../../api";
import { classes } from "../../classes";
import {
  audienceIncludes,
  audienceOptions,
  toggleAudience,
  useBookClubs,
} from "../../components/Audience/audience";
import { Button, ButtonLink } from "../../components/Button/Button";
import {
  ChevronDownGlyph,
  LockGlyph,
  MoreGlyph,
  NoteGlyph,
  PlusGlyph,
  SearchGlyph,
  SparkleGlyph,
} from "../../components/Glyphs/Glyphs";
import { Loading } from "../../components/Loading/Loading";
import { MoreMenu } from "../../components/MoreMenu/MoreMenu";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { nowSecs, plural } from "../../format";
import { readerDeepLink } from "../BookDetail/highlightAnchors";
import { highlightsQuery } from "../BookDetail/queries";
import { RenderedMarkdown } from "../BookDetail/RenderedMarkdown";
import type { Chapter } from "../BookDetail/readout";
import { isMember } from "../Clubs/clubsView";
import { dayLabel } from "./clubView";
import {
  authorsOf,
  type ClubNote,
  fromShared,
  matchesNote,
  type NotePart,
  noteParts,
  ownClubNotes,
  placeLabel,
} from "./notesView";
import { useChapters } from "./useChapters";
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
  const shared = useQuery(clubNotesQuery(book && member ? club.id : null));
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

/** Your own note's ⋯: Open in book, and Who can see it as a second menu of audiences. */
function OwnNoteMenu({ note, uuid }: { note: ClubNote; uuid: BookUuid }) {
  const [menu, setMenu] = useState<"actions" | "audience" | null>(null);
  // What the open audiences show, ahead of the server: clubs tick together with the menu open.
  const [picked, setPicked] = useState<AudienceChoice | null>(null);
  const navigate = useNavigate();
  const client = useQueryClient();
  const { reading, mine } = useBookClubs(uuid);
  const change = useMutation({
    mutationFn: (choice: AudienceChoice) =>
      setHighlightAudience(note.id, choice),
    onSuccess: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: highlightsQuery(uuid).queryKey }),
        client.invalidateQueries({ queryKey: ["clubs"] }),
      ]),
  });
  // Clubs the note is shared with that aren't reading the book now still have their rows.
  const current = picked ?? note.audience ?? ONLY_ME;
  const clubs = [
    ...reading,
    ...mine.filter(
      (c) =>
        current.clubIds.includes(c.id) && !reading.some((r) => r.id === c.id),
    ),
  ];
  const label = "More for your note";
  return (
    <span className="shd-more club-note-more">
      <button
        type="button"
        className="club-icon-btn"
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={menu !== null}
        onClick={() => setMenu(menu ? null : "actions")}
      >
        <MoreGlyph size={16} />
      </button>
      {menu === "actions" && (
        <MoreMenu
          label={label}
          onClose={() => setMenu(null)}
          items={[
            {
              label: "Open in book",
              testId: "club-note-open",
              disabled: note.anchor === null,
              onSelect: () =>
                note.anchor && navigate(readerDeepLink(uuid, note.anchor)),
            },
            {
              label: "Who can see it",
              testId: "club-note-audience",
              // MoreMenu closes itself first; the audiences open after.
              onSelect: () => setTimeout(() => setMenu("audience")),
            },
          ]}
        />
      )}
      {menu === "audience" && (
        <MoreMenu
          label="Who can see it"
          onClose={() => {
            setMenu(null);
            setPicked(null);
          }}
          items={audienceOptions(clubs).map(({ choice, label }) => ({
            label,
            testId: `club-note-audience-${choice.audience}${choice.audience === "club" ? `-${choice.clubIds.join("-")}` : ""}`,
            checked: audienceIncludes(current, choice),
            keepOpen: choice.audience === "club",
            onSelect: () => {
              const next = toggleAudience(current, choice);
              setPicked(next);
              change.mutate(next);
            },
          }))}
        />
      )}
      {change.isError && (
        <span role="alert" className="club-dialog-error">
          {change.error.message}
        </span>
      )}
    </span>
  );
}

/** A note: who wrote it, the passage, their note, and where in the book, on its colour's stripe. */
export function NoteCard({
  note,
  chapters,
  uuid,
}: {
  note: ClubNote;
  chapters: readonly Chapter[] | null;
  uuid: BookUuid;
}) {
  const place = placeLabel(note, chapters);
  const when = dayLabel(note.createdAt, nowSecs());
  return (
    <article
      className="club-note"
      style={{ "--stripe": `var(--hl-${note.color})` }}
      data-testid="club-note"
    >
      <header className="club-note-head">
        <UserAvatar
          user={note.author}
          className="club-av club-av-sm"
          photoClassName="club-av-photo"
        />
        <span className="club-note-author">
          {note.mine ? "You" : note.author.name}
        </span>
        {note.byAssistant && (
          <span className="club-note-via">
            <SparkleGlyph size={10} />
            via assistant
          </span>
        )}
        {note.mine && <OwnNoteMenu note={note} uuid={uuid} />}
      </header>
      {note.text && (
        <blockquote className="club-note-passage">{note.text}</blockquote>
      )}
      {note.note !== null && (
        <div className="club-note-body">
          <NoteGlyph />
          <RenderedMarkdown html={note.noteHtml} md={note.note} />
        </div>
      )}
      <p className="club-note-meta">{place ? `${place} · ${when}` : when}</p>
    </article>
  );
}

/** One chapter's notes under a header that folds them away, with who wrote them and how many. */
function PartRow({
  part,
  chapters,
  uuid,
}: {
  part: NotePart;
  chapters: readonly Chapter[] | null;
  uuid: BookUuid;
}) {
  const [open, setOpen] = useState(true);
  const authors = authorsOf(part.notes);
  return (
    <div className="club-part" data-testid="club-note-part">
      <button
        type="button"
        className={classes("club-part-head", open && "is-open")}
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        <ChevronDownGlyph size={12} />
        {part.ordinal !== null && (
          <span className="club-part-num">Ch. {part.ordinal}</span>
        )}
        <span className="club-part-title">{part.title ?? "Elsewhere"}</span>
        <span className="club-faces club-part-faces" aria-hidden="true">
          {authors.slice(0, 4).map((a) => (
            <UserAvatar
              key={a.id}
              user={a}
              className="club-av club-av-xs"
              photoClassName="club-av-photo"
            />
          ))}
        </span>
        <span className="club-part-count">{part.notes.length}</span>
      </button>
      {open && (
        <div className="club-part-notes">
          {part.notes.map((n) => (
            <NoteCard key={n.id} note={n} chapters={chapters} uuid={uuid} />
          ))}
        </div>
      )}
    </div>
  );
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

/** Notes: the club's notes on its book by chapter, in book order, with the count still ahead of you. */
export function ClubNotes({ club, me }: { club: Club; me: UserId }) {
  const book = club.current?.book ?? null;
  const notes = useClubNotes(club, me);
  const chapters = useChapters(book);
  const [query, setQuery] = useState("");
  const notTracked =
    club.progress.find((p) => p.userId === me)?.state === "not_tracked";
  const all = notes.status === "success" ? notes.notes : [];
  const parts = noteParts(
    all.filter((n) => matchesNote(n, query)),
    chapters,
  );
  return (
    <section className="club-notes" aria-labelledby="club-notes-title">
      <div className="club-notes-head">
        <h2 id="club-notes-title" className="club-card-title">
          Notes{" "}
          {all.length > 0 && <span className="clubs-count">{all.length}</span>}
        </h2>
        {all.length > 0 && (
          <label className="club-notes-search">
            <SearchGlyph size={14} />
            <input
              type="search"
              placeholder="Search notes"
              aria-label="Search notes"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </label>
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
      ) : (
        <div className="card club-notes-list">
          {parts.length === 0 ? (
            <p className="club-notes-empty">No notes match.</p>
          ) : (
            parts.map((part) => (
              <PartRow
                key={part.key}
                part={part}
                chapters={chapters}
                uuid={book.uuid}
              />
            ))
          )}
          <Ahead count={notes.lockedCount} notTracked={notTracked} />
        </div>
      )}
    </section>
  );
}
