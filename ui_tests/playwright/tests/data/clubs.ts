import { uniqueSuffix } from "./unique";

/** A club as `POST /api/clubs` takes it. */
export type NewClub = {
  name: string;
  description?: string;
  visibility?: "open" | "private";
};

/** A private club whose name no other worker's shares. */
export function buildClub(label = "E2E club"): NewClub {
  return {
    name: `${label} ${uniqueSuffix()}`.slice(0, 80),
    description: "Reads one book at a time.",
    visibility: "private",
  };
}

/** A club a test made: its id and name. */
export type ClubRef = { id: number; name: string };

/** Who can see a highlight, as the create body and the audience routes take it. */
export type Audience = {
  audience: "private" | "club" | "everyone";
  /** The clubs, when `audience` is `club`: at least one. */
  club_ids?: number[];
};
