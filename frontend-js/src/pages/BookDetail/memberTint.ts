import type { CSSProperties } from "react";

import type { ClubPerson } from "../../api";

/** The golden angle, which spreads consecutive ids around the hue wheel rather than bunching them. */
const GOLDEN_ANGLE = 137.508;

/** A reader's own colour on the highlight screens: one stable hue per id, at a lightness white initials read on. */
export const memberTint = (person: Pick<ClubPerson, "id">): CSSProperties =>
  ({
    "--av": `oklch(0.58 0.1 ${Math.round((Number(person.id) * GOLDEN_ANGLE) % 360)})`,
  }) as CSSProperties;
