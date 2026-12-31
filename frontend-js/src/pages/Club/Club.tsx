import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import {
  Link,
  useLocation,
  useNavigate,
  useParams,
  useSearchParams,
} from "react-router";
import {
  answerInvitation,
  type Club as ClubData,
  clubInvitationsQuery,
  clubQuery,
  hasFile,
  invalidateClubs,
  joinClub,
  parseClubId,
  type UserId,
} from "../../api";
import { MoreGlyph } from "../../components/Glyphs/Glyphs";
import { BusyLabel, Loading } from "../../components/Loading/Loading";
import {
  MoreMenu,
  type MoreMenuItem,
} from "../../components/MoreMenu/MoreMenu";
import { PageNotFound } from "../../components/PageState/PageState";
import { PageTitle } from "../../components/PageTitle/PageTitle";
import { ToastProvider } from "../../components/Toast/Toast";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { useScrollKeepOnChange, useScrollRestore } from "../../scrollRestore";
import { useCurrentUser } from "../../session";
import { Backdrop } from "../BookDetail/BookDetail";
import { type PageTab, PageTabs, usePageTabs } from "../BookDetail/BookTabs";
import { HeroCover } from "../BookDetail/HeroCover";
import { ClubsFailure, ClubThumb } from "../Clubs/ClubParts";
import { canManage, isMember } from "../Clubs/clubsView";
import { Books } from "./ClubBooks";
import { type ClubDialogKind, ClubDialogs } from "./ClubDialogs";
import { ClubNotes } from "./ClubNotes";
import { Overview, Preview } from "./ClubOverview";
import { type ClubTab, chapterAt, clubTabOf, lanes } from "./clubView";
import { useChapters } from "./useChapters";
import "../BookDetail/BookDetail.css";
import "../BookDetail/BookPage.css";
import "../Clubs/Clubs.css";
import "./Club.css";

const TABS: readonly PageTab<ClubTab>[] = [
  { id: "overview", label: "Overview" },
  // Still `notes` in the address, so links from when it was the Notes tab open it.
  { id: "notes", label: "Highlights" },
  { id: "books", label: "Books" },
];

/** The stage's backdrop between books: the lamp's glow with no cover behind it. */
function PlainBackdrop() {
  return (
    <div className="bp-backdrop" aria-hidden="true">
      <div className="bp-cam">
        <div className="bp-drift is-plain" />
      </div>
      <div className="bp-warm" />
      <div className="bp-shade" />
      <div className="bp-dim" />
    </div>
  );
}

/** Between books, the first covers on up next fanned out; with none, the neutral plate. */
function CoverFan({ club }: { club: ClubData }) {
  const fan = club.upNext.slice(0, 3).map((s) => s.book);
  if (fan.length === 0) {
    return (
      <div className="club-stage-plate">
        <ClubThumb book={null} size="md" />
      </div>
    );
  }
  // The first in line sits in front, in the middle.
  const order = [fan[1], fan[0], fan[2]].filter((b) => b !== undefined);
  return (
    <div className="club-fan" aria-hidden="true">
      {order.map((book) => (
        <div
          key={book.uuid}
          className={
            book === fan[0] ? "club-fan-book is-front" : "club-fan-book"
          }
        >
          <ClubThumb
            book={book}
            size="md"
            sizes="(max-width: 720px) 180px, 224px"
          />
        </div>
      ))}
    </div>
  );
}

/** Your own place in the book, on the stage: its chapters, a flag where you are, and the percent. */
function YourPlace({ club, me }: { club: ClubData; me: UserId }) {
  const chapters = useChapters(club.current?.book ?? null);
  const mine = club.progress.find((p) => p.userId === me);
  if (mine?.state === "not_tracked")
    return <p className="bp-facts">Your place isn’t tracked</p>;
  if (mine?.state !== "reading" || mine.percent === null) return null;
  const [lane] = lanes(
    { members: club.members.filter((m) => m.id === me), progress: [mine] },
    chapters,
    me,
    0,
  );
  const chapter = chapterAt(chapters, mine.percent);
  return (
    <div className="bp-progress club-place">
      <div
        className="bp-chapter-bar"
        role="progressbar"
        aria-label="Your progress"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={mine.percent}
      >
        {lane?.segments.map((segment, i) => (
          <span
            // biome-ignore lint/suspicious/noArrayIndexKey: a chapter has no id of its own
            key={i}
            className={`bp-seg is-${segment.state}`}
            style={{ "--w": segment.weight, "--fill": `${segment.fill}%` }}
          />
        ))}
        {chapter && (
          <span
            className="bp-chapter-flag"
            style={{ left: `${mine.percent}%` }}
            aria-hidden="true"
          >
            Ch. {chapter}
          </span>
        )}
      </div>
      <p className="bp-progress-text">
        <strong>{mine.percent}%</strong>
      </p>
    </div>
  );
}

/** The line under the club's name: the book, linked to its page, and its authors; or where the club is between books. */
function BookLine({ club }: { club: ClubData }) {
  const book = club.current?.book;
  if (!book) {
    return (
      <p className="bp-byline">
        {club.pastBooks.length > 0 || club.booksRead > 0
          ? "Between books"
          : "No book yet"}
      </p>
    );
  }
  return (
    <p className="bp-byline">
      Reading{" "}
      <Link to={`/books/${book.uuid}`} className="bd-author-link">
        {book.title}
      </Link>
      {book.authors.length > 0 && ` · ${book.authors.join(", ")}`}
    </p>
  );
}

/** The faces of the first few members and how many read together. */
function Readers({ club }: { club: ClubData }) {
  const n = club.members.length;
  return (
    <div className="club-readers">
      <span className="club-faces" aria-hidden="true">
        {club.members.slice(0, 5).map((member) => (
          <UserAvatar
            key={member.id}
            user={member}
            className="club-av"
            photoClassName="club-av-photo"
          />
        ))}
      </span>
      {n} reader{n === 1 ? "" : "s"}
    </div>
  );
}

/** Accept and Decline for an invitee, Join for anyone at an open club. */
function PreviewActions({ club }: { club: ClubData }) {
  const client = useQueryClient();
  const navigate = useNavigate();
  const invitations = useQuery({
    ...clubInvitationsQuery,
    enabled: club.role === "invitee",
  });
  const inviter = invitations.data?.find(
    (i) => i.club.id === club.id,
  )?.invitedBy;
  const answer = useMutation({
    mutationFn: (accept: boolean | "join") =>
      accept === "join" ? joinClub(club.id) : answerInvitation(club.id, accept),
    onSuccess: (_, accept) => {
      // Declined, a private club is hidden from you; leave before it reads as not found.
      if (accept === false) navigate("/clubs");
      return invalidateClubs(client);
    },
  });
  const busy = (which: boolean | "join") =>
    answer.isPending && answer.variables === which;
  return (
    <>
      {inviter && (
        <p className="club-inviter">
          <UserAvatar
            user={inviter}
            className="club-av"
            photoClassName="club-av-photo"
          />
          {inviter.name} invited you
        </p>
      )}
      <div className="bp-actions">
        {club.role === "invitee" ? (
          <>
            <button
              type="button"
              className="bp-button bp-button-large bp-tinted"
              disabled={answer.isPending}
              aria-busy={busy(true)}
              onClick={() => answer.mutate(true)}
            >
              <BusyLabel
                busy={busy(true)}
                label="Accept"
                busyLabel="Joining…"
              />
            </button>
            <button
              type="button"
              className="bp-button bp-button-large"
              disabled={answer.isPending}
              aria-busy={busy(false)}
              onClick={() => answer.mutate(false)}
            >
              <BusyLabel
                busy={busy(false)}
                label="Decline"
                busyLabel="Declining…"
              />
            </button>
          </>
        ) : (
          <button
            type="button"
            className="bp-button bp-button-large bp-tinted"
            disabled={answer.isPending}
            aria-busy={busy("join")}
            onClick={() => answer.mutate("join")}
          >
            <BusyLabel busy={busy("join")} label="Join" busyLabel="Joining…" />
          </button>
        )}
      </div>
      {answer.isError && (
        <p role="alert" className="club-dialog-error">
          {answer.error.message}
        </p>
      )}
    </>
  );
}

/** The ⋯ menu: the owner's powers for the owner and admins, Leave for a member. */
function ClubMenu({
  club,
  onDialog,
}: {
  club: ClubData;
  onDialog: (dialog: ClubDialogKind) => void;
}) {
  const [open, setOpen] = useState(false);
  const manages = canManage(club.role);
  const items: MoreMenuItem[] = [
    ...(isMember(club.role)
      ? [
          {
            label: "Invite a reader",
            testId: "club-menu-invite",
            onSelect: () => onDialog({ kind: "invite" }),
          },
        ]
      : []),
    ...(manages && club.current
      ? [
          {
            label: `Finish ${club.current.book.title}…`,
            testId: "club-menu-finish",
            onSelect: () => onDialog({ kind: "finish" }),
          },
        ]
      : []),
    ...(manages
      ? [
          {
            label: "Edit club",
            testId: "club-menu-edit",
            onSelect: () => onDialog({ kind: "edit" }),
          },
          {
            label: "Hand over ownership",
            testId: "club-menu-handover",
            onSelect: () => onDialog({ kind: "handover" }),
          },
          {
            label: "Delete club",
            testId: "club-menu-delete",
            danger: true,
            onSelect: () => onDialog({ kind: "delete" }),
          },
        ]
      : []),
    ...(club.role === "member"
      ? [
          {
            label: "Leave club",
            testId: "club-menu-leave",
            danger: true,
            onSelect: () => onDialog({ kind: "leave" }),
          },
        ]
      : []),
  ];
  if (items.length === 0) return null;
  return (
    <div className="shd-more club-more">
      <button
        type="button"
        className="bp-button bp-button-large bp-button-icon"
        aria-label="Club actions"
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        <MoreGlyph />
      </button>
      {open && (
        <MoreMenu
          label="Club actions"
          items={items}
          onClose={() => setOpen(false)}
        />
      )}
    </div>
  );
}

/** The stage's one action between books: the owner picks a book, a member suggests one. */
function BetweenBooksAction({
  club,
  onDialog,
}: {
  club: ClubData;
  onDialog: (dialog: ClubDialogKind) => void;
}) {
  if (club.current) return null;
  if (canManage(club.role)) {
    return (
      <div className="bp-actions">
        <button
          type="button"
          className="bp-button bp-button-large bp-tinted"
          onClick={() => onDialog({ kind: "pick" })}
        >
          {club.booksRead > 0 ? "Pick the next book" : "Pick a book"}
        </button>
      </div>
    );
  }
  if (!isMember(club.role)) return null;
  return (
    <div className="bp-actions">
      <button
        type="button"
        className="bp-button bp-button-large"
        onClick={() => onDialog({ kind: "suggest" })}
      >
        Suggest a book
      </button>
    </div>
  );
}

function Stage({
  club,
  me,
  onDialog,
}: {
  club: ClubData;
  me: UserId;
  onDialog: (dialog: ClubDialogKind) => void;
}) {
  const book = club.current?.book ?? null;
  const preview = club.role === "invitee" || club.role === "none";
  return (
    <header className="bp-stage club-stage">
      {book ? <Backdrop book={book} /> : <PlainBackdrop />}
      <div className="bp-stage-body">
        <div className="bp-hero">
          {book ? (
            // The byline links the same page; this one is for the pointer.
            <Link
              to={`/books/${book.uuid}`}
              className="club-cover-link"
              tabIndex={-1}
              aria-hidden="true"
            >
              <HeroCover book={book} playing={false} />
            </Link>
          ) : (
            <CoverFan club={club} />
          )}
          <div className="bp-info">
            <h1 className="bp-title">{club.name}</h1>
            <BookLine club={club} />
            {!preview && <Readers club={club} />}
            {preview ? (
              <PreviewActions club={club} />
            ) : book && !hasFile(book) ? (
              <p className="bp-facts">Not in the library</p>
            ) : (
              <YourPlace club={club} me={me} />
            )}
            {!preview && <BetweenBooksAction club={club} onDialog={onDialog} />}
          </div>
          {!preview && <ClubMenu club={club} onDialog={onDialog} />}
        </div>
      </div>
    </header>
  );
}

function ClubPage({ club }: { club: ClubData }) {
  const me = useCurrentUser().id;
  const navigate = useNavigate();
  const client = useQueryClient();
  const [search, setSearch] = useSearchParams();
  const { tab, entering, selectTab } = usePageTabs(
    TABS,
    clubTabOf(search.get("tab")),
  );
  // Each tab keeps its own offset, so Back from a book returns to where the reader left that tab.
  const scrollKey = `${useLocation().pathname}?tab=${tab}`;
  useScrollRestore(true, scrollKey);
  useScrollKeepOnChange(scrollKey);
  const openTab = (next: ClubTab) => {
    void selectTab(next);
    // Replaced, not pushed: Back leaves the club rather than stepping through its tabs.
    setSearch(
      (current) => {
        const params = new URLSearchParams(current);
        if (next === "overview") params.delete("tab");
        else params.set("tab", next);
        return params;
      },
      { replace: true },
    );
  };
  const [dialog, setDialog] = useState<ClubDialogKind | null>(null);
  const preview = club.role === "invitee" || club.role === "none";
  const accent = club.current?.book.accent;
  return (
    <ToastProvider>
      <div
        className="bp-root club-root"
        style={accent ? { "--accent": accent } : undefined}
        data-testid="club-page"
      >
        <PageTitle page={club.name} />
        <Stage club={club} me={me} onDialog={setDialog} />
        {preview ? (
          <div className="bp-page">
            <Preview club={club} me={me} />
          </div>
        ) : (
          <PageTabs
            tabs={TABS}
            label="Club sections"
            prefix="club"
            tab={tab}
            entering={entering}
            onSelect={openTab}
            panels={{
              overview: (
                <Overview
                  club={club}
                  me={me}
                  onDialog={setDialog}
                  onShowBooks={() => openTab("books")}
                  onShowNotes={() => openTab("notes")}
                />
              ),
              notes: <ClubNotes club={club} me={me} />,
              books: <Books club={club} me={me} onDialog={setDialog} />,
            }}
          />
        )}
        <ClubDialogs
          club={club}
          dialog={dialog}
          onOpen={setDialog}
          onClose={() => setDialog(null)}
          onGone={() => {
            void invalidateClubs(client);
            navigate("/clubs");
          }}
        />
      </div>
    </ToastProvider>
  );
}

function ClubFor({ id }: { id: number }) {
  const club = useQuery(clubQuery(id));
  switch (club.status) {
    case "pending":
      return <Loading kind="page" label="Gathering the club" />;
    case "error":
      return (
        <ClubsFailure
          error={club.error}
          onRetry={() => void club.refetch()}
          backTo="/clubs"
          backLabel="Back to clubs"
        />
      );
    case "success":
      return club.data ? (
        <ClubPage key={club.data.id} club={club.data} />
      ) : (
        <PageNotFound
          subject="Club"
          backTo="/clubs"
          backLabel="Back to clubs"
        />
      );
    default: {
      const _exhaustive: never = club;
      return _exhaustive;
    }
  }
}

/** A club: its book on the stage, then Overview, Notes and Books; an invitee or a passer-by gets the preview. */
export function Club() {
  const id = parseClubId(useParams().id);
  return id === null ? (
    <PageNotFound subject="Club" backTo="/clubs" backLabel="Back to clubs" />
  ) : (
    <ClubFor id={id} />
  );
}
