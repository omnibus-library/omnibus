// The six reading statuses as every screen names and orders them: the book page's menu, the
// library's Status filter and the smart-shelf rule builder all draw from here.
import type { ReadStatusValue } from "./api";

/** The statuses in the order every list shows them. */
export const STATUS_ORDER = [
  "unread",
  "want_to_read",
  "reading",
  "rereading",
  "finished",
  "dnf",
] as const satisfies readonly ReadStatusValue[];

/** The word each status shows as. */
export const STATUS_LABELS = {
  unread: "Unread",
  want_to_read: "Want to read",
  reading: "Reading",
  rereading: "Rereading",
  finished: "Finished",
  dnf: "DNF",
} satisfies Record<ReadStatusValue, string>;

/** What a screen reader says for a status: DNF is spelled out, the rest read as shown. */
export const statusAccessibleName = (status: ReadStatusValue) =>
  status === "dnf" ? "Did not finish" : STATUS_LABELS[status];

/** Whether a string is one of the six status tokens. */
export const isReadStatus = (value: string): value is ReadStatusValue =>
  (STATUS_ORDER as readonly string[]).includes(value);
