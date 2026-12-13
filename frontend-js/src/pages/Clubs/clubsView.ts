import type {
  ClubInvitation,
  ClubRole,
  ClubSummary,
  ClubVisibility,
  UserId,
} from "../../api";
import { plural } from "../../format";

/** The eyebrow over the title: `3 clubs · 1 invitation`, leaving out a count of none. */
export function countsLine(clubs: number, invitations: number): string {
  const parts = [
    `${clubs} club${plural(clubs)}`,
    invitations > 0 ? `${invitations} invitation${plural(invitations)}` : null,
  ];
  return parts.filter(Boolean).join(" · ");
}

export const visibilityLabel = (visibility: ClubVisibility) =>
  visibility === "open" ? "Open" : "Private";

/** Who can find a club, as the club page's About and the club form put it. */
export const openToLabel = (visibility: ClubVisibility) =>
  visibility === "open" ? "Everyone here" : "Invited readers";

export const membersLabel = (n: number) => `${n} member${plural(n)}`;

/** Whether you read the club as one of its members: its progress, notes and up next. */
export const isMember = (role: ClubRole) =>
  role === "owner" || role === "member";

/** Whether you hold the owner's powers, as the owner or as a server admin. */
export const canManage = (role: ClubRole) =>
  role === "owner" || role === "admin";

/** The book line under a club's name: `reading Piranesi`, or `between books`. */
export const readingLine = (club: Pick<ClubSummary, "current">) =>
  club.current ? `reading ${club.current.book.title}` : "between books";

/** An invitation's second line: who asked and what the club is reading. */
export function invitationLine(invitation: ClubInvitation): string {
  const who = invitation.invitedBy
    ? `${invitation.invitedBy.name} invited you`
    : "You’re invited";
  return `${who} · ${readingLine(invitation.club)}`;
}

/** An open club's line: `6 members · reading Wool`. */
export const openClubLine = (club: ClubSummary) =>
  `${membersLabel(club.memberCount)} · ${readingLine(club)}`;

/** One reader's dot on a club card's strip, at how far they are. */
export type StripDot = { userId: UserId; percent: number };

/** The strip on a club card: a dot per reader with a known place (finished at 100), and the line filled to the furthest. */
export function strip(club: Pick<ClubSummary, "progress">): {
  dots: StripDot[];
  furthest: number;
} {
  const dots = club.progress.flatMap((p) =>
    p.state === "finished"
      ? [{ userId: p.userId, percent: 100 }]
      : p.state === "reading" && p.percent !== null
        ? [{ userId: p.userId, percent: p.percent }]
        : [],
  );
  return {
    dots,
    furthest: Math.max(0, ...dots.map((d) => d.percent)),
  };
}

/** Where you stand on a club card: `You’re at 62% · 1 of 5 finished`; null between books or outside the club. */
export function standingLine(
  club: Pick<ClubSummary, "progress" | "current">,
  me: UserId,
): string | null {
  if (!club.current || club.progress.length === 0) return null;
  const mine = club.progress.find((p) => p.userId === me);
  const finished = club.progress.filter((p) => p.state === "finished").length;
  const you =
    mine?.state === "finished"
      ? "You’ve finished"
      : mine?.state === "reading" && mine.percent !== null
        ? `You’re at ${mine.percent}%`
        : "Your place isn’t tracked";
  return finished > 0
    ? `${you} · ${finished} of ${club.progress.length} finished`
    : you;
}

export const NAME_MAX = 80;
export const DESCRIPTION_MAX = 1000;

export type ClubDraft = {
  name: string;
  description: string;
  visibility: ClubVisibility;
};

/** Why a draft can't be saved, or null when it can; the server's limits, checked before sending. */
export function draftProblem(draft: ClubDraft): string | null {
  const name = draft.name.trim();
  if (!name) return "A club needs a name.";
  if ([...name].length > NAME_MAX)
    return `A club name is at most ${NAME_MAX} characters.`;
  if ([...draft.description.trim()].length > DESCRIPTION_MAX)
    return `A description is at most ${DESCRIPTION_MAX} characters.`;
  return null;
}
