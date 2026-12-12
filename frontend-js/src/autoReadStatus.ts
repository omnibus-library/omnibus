import { useEffect, useRef, useState } from "react";
import {
  type BookUuid,
  fetchReadStatus,
  inOrder,
  type ReadStatusValue,
  saveReadStatus,
} from "./api";

const statusWrites = new Map<string, Promise<void>>();

/**
 * The status to write for a book stored as `current`; `null` for no write. At the end it is
 * `finished` only when the reader turned onto the end in this open: a book that opened there
 * (an unticked Reread, a one-page PDF) records no finish without any reading. Anywhere else,
 * an open end included, only an `unread` book moves, to `reading`; Want to read and DNF are
 * left to the server, which opens a read once the position moves.
 */
export function autoTransition(
  current: ReadStatusValue,
  atEnd: boolean,
  openedAtEnd: boolean,
): ReadStatusValue | null {
  if (atEnd && !openedAtEnd) return current === "finished" ? null : "finished";
  return current === "unread" ? "reading" : null;
}

/** Moves the book's read status once: `reading` on first play, `finished` at the end. Best-effort; a failed fetch decides nothing. */
export async function applyAutoReadStatus(
  uuid: BookUuid,
  atEnd: boolean,
): Promise<void> {
  // Read, decide and write as one step in the book's queue, so a slow `reading` can't land after `finished`.
  await inOrder(statusWrites, uuid, async () => {
    const stored = await fetchReadStatus(uuid).then(
      (record) => record?.status ?? "unread",
      () => null,
    );
    if (stored === null) return;
    // The player reports an end only after playback moved this session, so it was turned onto.
    const next = autoTransition(stored, atEnd, false);
    if (next === null) return;
    await saveReadStatus(uuid, next).catch(() => {});
  });
}

/**
 * Moves the read status as the reader goes: opening an unread book marks it reading, and
 * turning onto the end marks it finished. `atEnd` is `null` until the reader knows where it
 * opened. Writes are best-effort; the next open retries.
 */
export function useAutoReadStatus(uuid: BookUuid, atEnd: boolean | null): void {
  // Keyed by the book it describes, so no decision is made against another book's status.
  const [stored, setStored] = useState<{
    uuid: BookUuid;
    status: ReadStatusValue;
  } | null>(null);
  // The book the reader has been away from the end in during this open; until then, reaching
  // the end is where the book opened, not a page they turned onto.
  const awayFromEnd = useRef<BookUuid | null>(null);

  useEffect(() => {
    let cancelled = false;
    setStored(null);
    fetchReadStatus(uuid).then(
      (record) => {
        if (!cancelled) {
          setStored({ uuid, status: record?.status ?? "unread" });
        }
      },
      // A failed fetch decides nothing: writing `reading` over an unfetched `finished` would downgrade it.
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, [uuid]);

  useEffect(() => {
    if (atEnd === false) awayFromEnd.current = uuid;
    if (stored?.uuid !== uuid) return;
    const next = autoTransition(
      stored.status,
      atEnd === true,
      awayFromEnd.current !== uuid,
    );
    if (!next) return;
    // Optimistic, so the re-render this causes settles instead of repeating the write.
    setStored({ uuid, status: next });
    // Ordered, so a slow `reading` can't land after `finished` and overwrite it.
    inOrder(statusWrites, uuid, () => saveReadStatus(uuid, next)).catch(
      () => {},
    );
  }, [stored, atEnd, uuid]);
}
