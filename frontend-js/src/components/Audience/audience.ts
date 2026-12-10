import { useQuery } from "@tanstack/react-query";
import {
  type AudienceChoice,
  type BookUuid,
  type ClubSummary,
  clubAudience,
  EVERYONE,
  myClubsQuery,
  ONLY_ME,
} from "../../api";

/** A club a highlight can be shared with. */
export type AudienceClub = { id: number; name: string };

/** One row of a Who can see it control. */
export type AudienceOption = { choice: AudienceChoice; label: string };

/** The line under a shared choice: others see it only once they've read that far. */
export const UNLOCK_HINT = "Shown once they’ve read this far.";

/** Only me, then each club, then Everyone. */
export const audienceOptions = (
  clubs: readonly AudienceClub[],
): AudienceOption[] => [
  { choice: ONLY_ME, label: "Only me" },
  ...clubs.map((c) => ({ choice: clubAudience(c.id), label: c.name })),
  { choice: EVERYONE, label: "Everyone" },
];

/** The choices one highlight offers: the clubs reading the book, and the club it is shared with now if that one isn't. */
export function audienceOptionsFor(
  current: AudienceChoice,
  reading: readonly AudienceClub[],
  mine: readonly AudienceClub[],
): AudienceOption[] {
  const shared = current.audience === "club" ? current.clubId : null;
  const kept = reading.some((c) => c.id === shared)
    ? []
    : mine.filter((c) => c.id === shared);
  return audienceOptions([...reading, ...kept]);
}

/** A new highlight's audience: the club when exactly one of yours is reading the book, else only you. */
export const defaultAudience = (
  clubs: readonly AudienceClub[],
): AudienceChoice => {
  const [only, ...rest] = clubs;
  return only && rest.length === 0 ? clubAudience(only.id) : ONLY_ME;
};

/** Who sees a highlight today, in words: `Only me`, the club's name, or `Everyone`. */
export function audienceLabel(
  choice: AudienceChoice,
  clubs: readonly AudienceClub[],
): string {
  switch (choice.audience) {
    case "private":
      return "Only me";
    case "everyone":
      return "Everyone";
    case "club":
      return clubs.find((c) => c.id === choice.clubId)?.name ?? "A club";
  }
}

/** Your clubs whose current book is `uuid`. */
export const clubsReading = (
  clubs: readonly ClubSummary[],
  uuid: BookUuid,
): AudienceClub[] =>
  clubs
    .filter((c) => c.current?.book.uuid === uuid)
    .map((c) => ({ id: c.id, name: c.name }));

/** Your clubs, and the ones reading `uuid` now. Clubs off, offline or still loading all read as none, so the choice stays Only me or Everyone. */
export function useBookClubs(uuid: BookUuid) {
  const clubs = useQuery({ ...myClubsQuery, retry: false });
  const mine = (clubs.data ?? []).map((c) => ({ id: c.id, name: c.name }));
  return {
    /** Every club you're in, for naming a highlight's club. */
    mine,
    /** The clubs whose current book this is: the club choices a new highlight offers. */
    reading: clubsReading(clubs.data ?? [], uuid),
  };
}
