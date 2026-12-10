/**
 * The club Notes tab's own rules over the notes it lists, beside the Book Map's: which of your highlights are the
 * club's, and which note is the newest for the Overview's Latest note.
 */
import type { Highlight } from "../../api";

/** Your highlights shared with club `clubId`: the club's notes route leaves them out, so they come from your own list. */
export const ownClubNotes = (
  highlights: readonly Highlight[],
  clubId: number,
): Highlight[] =>
  highlights.filter(
    (h) =>
      h.audience.audience === "club" && h.audience.clubIds.includes(clubId),
  );

/** The most recently made note, or null with none; a tie goes to the higher id, whichever arrived first. */
export const latestNote = (notes: readonly Highlight[]): Highlight | null =>
  notes.reduce<Highlight | null>(
    (newest, n) =>
      newest === null ||
      n.createdAt > newest.createdAt ||
      (n.createdAt === newest.createdAt && n.id > newest.id)
        ? n
        : newest,
    null,
  );
