import { useState } from "react";
import { Link } from "react-router";
import {
  type BookDetail,
  type Club,
  type ClubMember,
  type ClubPerson,
  type Highlight,
  hasFile,
  type UserId,
} from "../../api";
import { Button } from "../../components/Button/Button";
import {
  ChevronRightGlyph,
  MoreGlyph,
  PlusGlyph,
} from "../../components/Glyphs/Glyphs";
import { BusyLabel } from "../../components/Loading/Loading";
import { MoreMenu } from "../../components/MoreMenu/MoreMenu";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { nowSecs } from "../../format";
import { ClubThumb } from "../Clubs/ClubParts";
import { CONSENT } from "../Clubs/Clubs";
import { openToLabel } from "../Clubs/clubsView";
import type { ClubDialogKind } from "./ClubDialogs";
import { useCancelInvitation } from "./ClubDialogs";
import { useClubNoteCards, useClubNotes } from "./ClubNotes";
import { canCancel, dayLabel, type Lane, lanes, monthYear } from "./clubView";
import { latestNote } from "./notesView";
import { useChapters } from "./useChapters";

/** About: the description, then when the club started, how many books it has read and who can find it. */
export function About({ club }: { club: Club }) {
  const facts: [string, string][] = [
    ["Started", monthYear(club.createdAt)],
    ...(club.booksRead > 0
      ? [["Books read", String(club.booksRead)] as [string, string]]
      : []),
    ["Open to", openToLabel(club.visibility)],
  ];
  return (
    <section className="card club-card" aria-labelledby="club-about">
      <h2 id="club-about" className="club-card-title">
        About
      </h2>
      {club.description && <p className="club-about">{club.description}</p>}
      <dl className="club-facts">
        {facts.map(([key, value]) => (
          <div key={key}>
            <dt>{key}</dt>
            <dd>{value}</dd>
          </div>
        ))}
      </dl>
    </section>
  );
}

/** The first book on up next, and the way to the whole list on Books. */
function UpNextCard({
  club,
  onShowBooks,
}: {
  club: Club;
  onShowBooks: () => void;
}) {
  const first = club.upNext[0];
  if (!first) return null;
  return (
    <section className="card club-card" aria-labelledby="club-upnext">
      <div className="club-card-head">
        <h2 id="club-upnext" className="club-card-title">
          Up next
        </h2>
        <button type="button" className="club-all" onClick={onShowBooks}>
          All {club.upNext.length}
          <ChevronRightGlyph size={14} />
        </button>
      </div>
      <div className="club-book-row">
        <ClubThumb book={first.book} />
        <div className="club-search-text">
          <p className="club-search-title">
            <Link to={`/books/${first.book.uuid}`}>{first.book.title}</Link>
          </p>
          <p className="club-search-sub">{first.book.authors.join(", ")}</p>
        </div>
        {first.suggestedBy && (
          <span title={`Suggested by ${first.suggestedBy.name}`}>
            <UserAvatar
              user={first.suggestedBy}
              className="club-av club-av-sm"
              photoClassName="club-av-photo"
            />
          </span>
        )}
      </div>
    </section>
  );
}

/** The newest note you can read, and the way to them all on Notes; nothing until there is one. */
function LatestNoteCard({
  club,
  me,
  onShowNotes,
}: {
  club: Club;
  me: UserId;
  onShowNotes: () => void;
}) {
  const notes = useClubNotes(club);
  const book = club.current?.book ?? null;
  if (!book || notes.status !== "success") return null;
  const latest = latestNote(notes.notes);
  if (!latest) return null;
  return (
    <LatestNote
      club={club}
      me={me}
      book={book}
      latest={latest}
      total={notes.notes.length}
      authors={notes.authors}
      onShowNotes={onShowNotes}
    />
  );
}

function LatestNote({
  club,
  me,
  book,
  latest,
  total,
  authors,
  onShowNotes,
}: {
  club: Club;
  me: UserId;
  book: BookDetail;
  latest: Highlight;
  total: number;
  authors: ReadonlyMap<number, ClubPerson>;
  onShowNotes: () => void;
}) {
  const chapters = useChapters(book);
  const { cardWith, dialogs } = useClubNoteCards(book, club, me, authors);
  return (
    <section
      className="card club-card bp-highlights"
      aria-labelledby="club-latest-note"
    >
      <div className="club-card-head">
        <h2 id="club-latest-note" className="club-card-title">
          Latest highlight
        </h2>
        <button type="button" className="club-all" onClick={onShowNotes}>
          All {total}
          <ChevronRightGlyph size={14} />
        </button>
      </div>
      <ul className="bp-quote-list">{cardWith(chapters ?? [])(latest)}</ul>
      {dialogs}
    </section>
  );
}

/** A member's lane: their bar through the book, cut by chapter, with where they are and when they last read. */
function LaneRow({
  lane,
  manages,
  reading,
  bars,
  onRemove,
}: {
  lane: Lane;
  manages: boolean;
  /** The club has a current book, so each member has a place in it to show. */
  reading: boolean;
  /** The library has a file of it, so a bar through its chapters means something. */
  bars: boolean;
  onRemove: (member: ClubMember) => void;
}) {
  const [menu, setMenu] = useState(false);
  const { member } = lane;
  const name = lane.you ? "You" : member.name;
  return (
    <li className="club-lane" data-testid="club-lane">
      <UserAvatar
        user={member}
        className="club-av"
        photoClassName="club-av-photo"
      />
      <div className="club-lane-body">
        <div className="club-lane-head">
          <span className="club-lane-name">
            {name}
            {member.isOwner && <span className="club-lane-role">Owner</span>}
          </span>
          {reading && <span className="club-lane-status">{lane.status}</span>}
          {manages && !member.isOwner && !lane.you && (
            <span className="shd-more">
              <button
                type="button"
                className="club-icon-btn"
                aria-label={`More for ${member.name}`}
                aria-haspopup="menu"
                aria-expanded={menu}
                onClick={() => setMenu(!menu)}
              >
                <MoreGlyph size={16} />
              </button>
              {menu && (
                <MoreMenu
                  label={`More for ${member.name}`}
                  onClose={() => setMenu(false)}
                  items={[
                    {
                      label: "Remove from club",
                      testId: "club-remove-member",
                      danger: true,
                      onSelect: () => onRemove(member),
                    },
                  ]}
                />
              )}
            </span>
          )}
        </div>
        {bars && (
          <div
            className="bp-chapter-bar club-lane-bar"
            role="img"
            aria-label={`${name}: ${lane.status}`}
          >
            {lane.segments.map((segment, i) => (
              <span
                // biome-ignore lint/suspicious/noArrayIndexKey: a chapter has no id of its own
                key={i}
                className={`bp-seg is-${segment.state}`}
                style={{ "--w": segment.weight, "--fill": `${segment.fill}%` }}
              />
            ))}
          </div>
        )}
        {lane.detail && <p className="club-lane-detail">{lane.detail}</p>}
      </div>
    </li>
  );
}

/** Invitations still waiting for an answer, each with Cancel for whoever may withdraw it. */
function Invited({
  club,
  me,
  manages,
}: {
  club: Club;
  me: UserId;
  manages: boolean;
}) {
  const cancel = useCancelInvitation(club);
  const now = nowSecs();
  if (club.invitations.length === 0) return null;
  return (
    <section className="club-invited" aria-labelledby="club-invited">
      <h3 id="club-invited" className="club-subhead">
        Invited
      </h3>
      <ul className="club-people">
        {club.invitations.map((invitation) => (
          <li key={invitation.id} className="club-person">
            <UserAvatar
              user={invitation}
              className="club-av"
              photoClassName="club-av-photo"
            />
            <div className="club-search-text">
              <p className="club-search-title">{invitation.name}</p>
              <p className="club-search-sub">
                Invited {dayLabel(invitation.invitedAt, now)}
              </p>
            </div>
            {canCancel(invitation, me, manages) && (
              <Button
                size="sm"
                disabled={cancel.isPending}
                aria-busy={cancel.isPending}
                aria-label={`Cancel ${invitation.name}’s invitation`}
                onClick={() => cancel.mutate(invitation.id)}
              >
                <BusyLabel
                  busy={cancel.isPending && cancel.variables === invitation.id}
                  label="Cancel"
                  busyLabel="Cancelling…"
                />
              </Button>
            )}
          </li>
        ))}
      </ul>
      {cancel.isError && (
        <p role="alert" className="club-dialog-error">
          {cancel.error.message}
        </p>
      )}
    </section>
  );
}

/** Members as lanes through the current book, then the invitations; Invite a reader for members. */
function Members({
  club,
  me,
  onDialog,
}: {
  club: Club;
  me: UserId;
  onDialog: (dialog: ClubDialogKind) => void;
}) {
  const book = club.current?.book ?? null;
  const chapters = useChapters(book);
  const manages = club.role === "owner" || club.role === "admin";
  const member = club.role === "owner" || club.role === "member";
  const bars = book !== null && hasFile(book);
  const rows = lanes(club, chapters, me, nowSecs());
  return (
    <section className="club-members" aria-labelledby="club-members">
      <div className="club-card-head">
        <h2 id="club-members" className="club-card-title club-members-title">
          Members <span className="clubs-count">{club.members.length}</span>
        </h2>
        {member && (
          <Button size="sm" onClick={() => onDialog({ kind: "invite" })}>
            <PlusGlyph />
            Invite a reader
          </Button>
        )}
      </div>
      <ul className="club-lanes">
        {rows.map((lane) => (
          <LaneRow
            key={lane.member.id}
            lane={lane}
            manages={manages}
            reading={book !== null}
            bars={bars}
            onRemove={(m) => onDialog({ kind: "remove", member: m })}
          />
        ))}
      </ul>
      <Invited club={club} me={me} manages={manages} />
    </section>
  );
}

/** Overview: About, the latest note and Up next beside the members' lanes. */
export function Overview({
  club,
  me,
  onDialog,
  onShowBooks,
  onShowNotes,
}: {
  club: Club;
  me: UserId;
  onDialog: (dialog: ClubDialogKind) => void;
  onShowBooks: () => void;
  onShowNotes: () => void;
}) {
  return (
    <div className="club-columns">
      <div className="club-aside">
        <About club={club} />
        <LatestNoteCard club={club} me={me} onShowNotes={onShowNotes} />
        <UpNextCard club={club} onShowBooks={onShowBooks} />
      </div>
      <Members club={club} me={me} onDialog={onDialog} />
    </div>
  );
}

/** What an invited reader, or anyone looking at an open club, sees: About, the consent line and who is in it. */
export function Preview({ club, me }: { club: Club; me: UserId }) {
  return (
    <div className="club-columns club-preview">
      <div className="club-aside">
        <About club={club} />
      </div>
      <section className="club-members" aria-labelledby="club-members">
        <p className="club-consent">{CONSENT}</p>
        <h2 id="club-members" className="club-card-title club-members-title">
          Members <span className="clubs-count">{club.members.length}</span>
        </h2>
        <ul className="club-people">
          {club.members.map((member) => (
            <li key={member.id} className="club-person">
              <UserAvatar
                user={member}
                className="club-av"
                photoClassName="club-av-photo"
              />
              <span className="club-lane-name">
                {member.id === me ? "You" : member.name}
                {member.isOwner && (
                  <span className="club-lane-role">Owner</span>
                )}
              </span>
            </li>
          ))}
        </ul>
      </section>
    </div>
  );
}
