import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useNavigate } from "react-router";
import {
  answerInvitation,
  browseClubsQuery,
  type ClubInvitation,
  type ClubSummary,
  clubInvitationsQuery,
  invalidateClubs,
  joinClub,
  myClubsQuery,
  type UserId,
} from "../../api";
import { Button } from "../../components/Button/Button";
import {
  LockGlyph,
  PeopleGlyph,
  PlusGlyph,
} from "../../components/Glyphs/Glyphs";
import {
  BusyLabel,
  Loading,
  RowSkeletons,
} from "../../components/Loading/Loading";
import { PageTitle } from "../../components/PageTitle/PageTitle";
import { useCurrentUser } from "../../session";
import { NewClubDialog } from "./ClubForm";
import { ClubsFailure, ClubThumb } from "./ClubParts";
import {
  countsLine,
  invitationLine,
  membersLabel,
  openClubLine,
  standingLine,
  strip,
  visibilityLabel,
} from "./clubsView";
import "./Clubs.css";

/** Joining is consent: what the club's members see of you once you're in. */
export const CONSENT = "Joining shares your progress on the club’s book.";

/** The mono line over a club's name: who can find it, how many are in it, and whether you run it. */
function ClubMeta({ club }: { club: ClubSummary }) {
  return (
    <p className="label clubs-meta">
      <span>
        {club.visibility === "open" ? <PeopleGlyph /> : <LockGlyph />}
        {visibilityLabel(club.visibility)}
      </span>
      <span>
        <PeopleGlyph />
        {membersLabel(club.memberCount)}
      </span>
      {club.role === "owner" && <span className="clubs-mine">You run it</span>}
    </p>
  );
}

/** One dot per reader with a known place, on a line filled to the furthest of them. */
function Strip({ club, me }: { club: ClubSummary; me: UserId }) {
  const { dots, furthest } = strip(club);
  if (dots.length === 0) return null;
  return (
    <div className="clubs-strip" aria-hidden="true">
      <span className="clubs-strip-fill" style={{ width: `${furthest}%` }} />
      {dots.map((dot) => (
        <span
          key={dot.userId}
          className={dot.userId === me ? "clubs-dot is-you" : "clubs-dot"}
          style={{ left: `${dot.percent}%` }}
        />
      ))}
    </div>
  );
}

function ClubCard({ club, me }: { club: ClubSummary; me: UserId }) {
  const book = club.current?.book ?? null;
  const standing = standingLine(club, me);
  return (
    <li>
      <Link
        to={`/clubs/${club.id}`}
        className="clubs-card"
        style={book?.accent ? { "--accent": book.accent } : undefined}
        data-tinted={book?.accent ? "" : undefined}
        data-testid="club-card"
      >
        <ClubThumb book={book} size="md" />
        <div className="clubs-card-body">
          <ClubMeta club={club} />
          <h3 className="clubs-card-name">{club.name}</h3>
          {book ? (
            <>
              <p className="clubs-card-book">Reading {book.title}</p>
              <p className="clubs-card-sub">{book.authors.join(", ")}</p>
            </>
          ) : (
            <>
              <p className="clubs-card-book">Between books</p>
              <p className="clubs-card-sub">
                {club.booksRead} book{club.booksRead === 1 ? "" : "s"} read
              </p>
            </>
          )}
          <Strip club={club} me={me} />
          {standing && <p className="clubs-card-sub">{standing}</p>}
        </div>
      </Link>
    </li>
  );
}

/** One invitation, with its consent line, Decline and Accept. */
function InvitationRow({ invitation }: { invitation: ClubInvitation }) {
  const client = useQueryClient();
  const answer = useMutation({
    mutationFn: (accept: boolean) =>
      answerInvitation(invitation.club.id, accept),
    onSuccess: () => invalidateClubs(client),
  });
  const { club } = invitation;
  const busy = answer.isPending;
  return (
    <li className="clubs-invite" data-testid="club-invitation">
      <ClubThumb book={club.current?.book ?? null} />
      <div className="clubs-invite-body">
        <ClubMeta club={club} />
        <h3 className="clubs-card-name">
          <Link to={`/clubs/${club.id}`}>{club.name}</Link>
        </h3>
        <p className="clubs-card-book">{invitationLine(invitation)}</p>
        <p className="clubs-card-sub">{CONSENT}</p>
        {answer.isError && (
          <p role="alert" className="clubs-error">
            {answer.error.message}
          </p>
        )}
      </div>
      <div className="clubs-invite-actions">
        <Button
          variant="ghost"
          disabled={busy}
          aria-busy={busy && answer.variables === false}
          onClick={() => answer.mutate(false)}
        >
          <BusyLabel
            busy={busy && answer.variables === false}
            label="Decline"
            busyLabel="Declining…"
          />
        </Button>
        <Button
          variant="primary"
          disabled={busy}
          aria-busy={busy && answer.variables === true}
          onClick={() => answer.mutate(true)}
        >
          <BusyLabel
            busy={busy && answer.variables === true}
            label="Accept"
            busyLabel="Joining…"
          />
        </Button>
      </div>
    </li>
  );
}

function OpenClubCard({ club }: { club: ClubSummary }) {
  const client = useQueryClient();
  const join = useMutation({
    mutationFn: () => joinClub(club.id),
    onSuccess: () => invalidateClubs(client),
  });
  return (
    <li className="clubs-open" data-testid="open-club">
      <ClubThumb book={club.current?.book ?? null} />
      <div className="clubs-open-body">
        <h3 className="clubs-open-name">
          <Link to={`/clubs/${club.id}`}>{club.name}</Link>
        </h3>
        <p className="clubs-card-sub">{openClubLine(club)}</p>
        {join.isError && (
          <p role="alert" className="clubs-error">
            {join.error.message}
          </p>
        )}
      </div>
      <Button
        size="sm"
        disabled={join.isPending}
        aria-busy={join.isPending}
        aria-label={`Join ${club.name}`}
        onClick={() => join.mutate()}
      >
        <BusyLabel busy={join.isPending} label="Join" busyLabel="Joining…" />
      </Button>
    </li>
  );
}

function SectionHead({ title, count }: { title: string; count?: number }) {
  return (
    <h2 className="clubs-section-title">
      {title}
      {count !== undefined && <span className="clubs-count">{count}</span>}
    </h2>
  );
}

/** Open clubs you could join; its own read, so a slow one never holds the page. */
function OpenClubs() {
  const browse = useQuery(browseClubsQuery);
  return (
    <section className="clubs-section" aria-label="Open clubs">
      <SectionHead title="Open clubs" count={browse.data?.length} />
      {browse.isPending ? (
        <RowSkeletons count={2} />
      ) : browse.isError ? (
        <p role="alert" className="clubs-error">
          {browse.error.message}
        </p>
      ) : browse.data.length === 0 ? (
        <p className="clubs-empty-line">None yet.</p>
      ) : (
        <>
          <p className="clubs-section-note">{CONSENT}</p>
          <ul className="clubs-open-list">
            {browse.data.map((club) => (
              <OpenClubCard key={club.id} club={club} />
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

/** The Clubs page: invitations first, then your clubs, then open clubs to join. */
export function Clubs() {
  const me = useCurrentUser().id;
  const mine = useQuery(myClubsQuery);
  const invitations = useQuery(clubInvitationsQuery);
  const navigate = useNavigate();
  const client = useQueryClient();
  const [creating, setCreating] = useState(false);

  // Clubs off, or no connection, answers on every read; the first one settles the page.
  const failed = mine.error ?? invitations.error;
  if (failed) {
    return (
      <ClubsFailure
        error={failed}
        onRetry={() => void invalidateClubs(client)}
      />
    );
  }
  if (!mine.data || !invitations.data) {
    return <Loading kind="page" label="Gathering your clubs" />;
  }
  const clubs = mine.data;
  return (
    <div className="clubs-page" data-testid="clubs-page">
      <PageTitle page="Clubs" />
      <header className="clubs-head">
        <div>
          <p className="label">
            {countsLine(clubs.length, invitations.data.length)}
          </p>
          <h1 className="disc-hero-title">Clubs</h1>
        </div>
        <Button variant="primary" onClick={() => setCreating(true)}>
          <PlusGlyph />
          New club
        </Button>
      </header>
      {invitations.data.length > 0 && (
        <section className="clubs-section" aria-label="Invitations">
          <SectionHead title="Invitations" count={invitations.data.length} />
          <ul className="clubs-invites">
            {invitations.data.map((invitation) => (
              <InvitationRow key={invitation.club.id} invitation={invitation} />
            ))}
          </ul>
        </section>
      )}
      <section className="clubs-section" aria-label="Your clubs">
        {clubs.length === 0 ? (
          <div className="clubs-empty" data-testid="clubs-empty">
            <h2 className="clubs-section-title">No clubs yet</h2>
            <p>Start one and invite readers.</p>
            <Button variant="primary" onClick={() => setCreating(true)}>
              New club
            </Button>
          </div>
        ) : (
          <>
            <SectionHead title="Your clubs" count={clubs.length} />
            <ul className="clubs-grid">
              {clubs.map((club) => (
                <ClubCard key={club.id} club={club} me={me} />
              ))}
            </ul>
          </>
        )}
      </section>
      <OpenClubs />
      {creating && (
        <NewClubDialog
          onClose={() => setCreating(false)}
          onCreated={(club) => {
            void invalidateClubs(client);
            navigate(`/clubs/${club.id}`);
          }}
        />
      )}
    </div>
  );
}
