import type { UserId } from "../../api";
import type { FullList } from "./narrow";

/** Why a shelf is read-only for this viewer: it is someone else's, and the viewer isn't an admin. */
export type LockReason = { owner: string };

/** What the viewer may do with one shelf. An admin changing another's shelf is allowed but told apart. */
export type ShelfAccess =
  | { kind: "owner" }
  | { kind: "admin" }
  | { kind: "locked"; reason: LockReason };

/** The owner or an admin may edit. */
export function resolveAccess(
  viewer: { id: UserId; isAdmin: boolean },
  shelf: { owner: { id: UserId; name: string } },
): ShelfAccess {
  if (viewer.id === shelf.owner.id) return { kind: "owner" };
  if (viewer.isAdmin) return { kind: "admin" };
  return { kind: "locked", reason: { owner: shelf.owner.name } };
}

/** Whether the edit controls act. */
export const canEdit = (access: ShelfAccess) => access.kind !== "locked";

/** Whether Add books acts, and why not: it waits on the whole member list, which marks what the shelf already holds. `null` when it isn't offered. */
export function addBooksState(
  editable: boolean,
  full: FullList,
): { ready: boolean; title?: string } | null {
  if (!editable) return null;
  // A list from before the add would offer a book it just filed as not yet on the shelf.
  if (full.ready && !full.settling) return { ready: true };
  return {
    ready: false,
    title: full.errored
      ? "This shelf’s books couldn’t be loaded."
      : "Still loading this shelf’s books…",
  };
}

/** The one-line refusal. */
export function lockHeadline(reason: LockReason): string {
  return `You can’t edit this shelf — it belongs to ${reason.owner}.`;
}

/** What would change it instead. */
export function lockDetail(): string {
  return "Only its owner or an admin can rename it, change its books, or delete it.";
}
