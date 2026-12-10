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

/** Whether `option`'s row is ticked under `value`: its club among the picked ones, or the same Only me or Everyone. */
export const audienceIncludes = (
  value: AudienceChoice,
  option: AudienceChoice,
): boolean =>
  option.audience === "club"
    ? value.audience === "club" &&
      option.clubIds.every((id) => value.clubIds.includes(id))
    : value.audience === option.audience;

/**
 * Ticking `option` under `current`: clubs combine, and ticking one clears Only me and Everyone;
 * Only me and Everyone each clear every club; unticking the last club falls back to Only me.
 */
export function toggleAudience(
  current: AudienceChoice,
  option: AudienceChoice,
): AudienceChoice {
  if (option.audience !== "club") return option;
  const held = current.audience === "club" ? current.clubIds : [];
  const next = audienceIncludes(current, option)
    ? held.filter((id) => !option.clubIds.includes(id))
    : [...held, ...option.clubIds];
  return next.length === 0 ? ONLY_ME : clubAudience(...next);
}

/** The names of the clubs `choice` is shared with, by name; a club you can't name reads as `A club`. */
export const audienceClubNames = (
  choice: AudienceChoice,
  clubs: readonly AudienceClub[],
): string[] =>
  choice.clubIds
    .map((id) => clubs.find((c) => c.id === id)?.name ?? "A club")
    .sort((a, b) => a.localeCompare(b));

/** Who sees a highlight today, in words: `Only me`, the clubs' names, or `Everyone`. */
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
      return audienceClubNames(choice, clubs).join(", ");
  }
}

/** The same, short enough for one row: several clubs read as the first by name and `+ N`. */
export function audienceShortLabel(
  choice: AudienceChoice,
  clubs: readonly AudienceClub[],
): string {
  const [first, ...rest] = audienceClubNames(choice, clubs);
  if (choice.audience !== "club" || first === undefined)
    return audienceLabel(choice, clubs);
  return rest.length === 0 ? first : `${first} + ${rest.length}`;
}

/** The same, said in full: `Sunday Readers and Night Owls`. */
export function audienceSpokenLabel(
  choice: AudienceChoice,
  clubs: readonly AudienceClub[],
): string {
  if (choice.audience !== "club") return audienceLabel(choice, clubs);
  return new Intl.ListFormat("en", { type: "conjunction" }).format(
    audienceClubNames(choice, clubs),
  );
}

/** The clubs an option list offers, by the names their rows carry. */
export const optionClubs = (
  options: readonly AudienceOption[],
): AudienceClub[] =>
  options.flatMap(({ choice, label }) =>
    choice.audience === "club" && choice.clubIds[0] !== undefined
      ? [{ id: choice.clubIds[0], name: label }]
      : [],
  );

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
