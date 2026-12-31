import type { BookUuid, Position } from "../../api";

/** Whether an anchor is an EPUB CFI at all; a `pdf-page:` or `comic-page:` anchor on a mixed book never reaches epub.js. */
export const isEpubCfi = (anchor: string) =>
  anchor.trimStart().startsWith("epubcfi(");

/** The `?file_id=` a reader opens, for a book with several files of one format; `null` when absent or not a number. */
export const fileIdParam = (search: URLSearchParams) => {
  const raw = search.get("file_id");
  return raw !== null && /^\d+$/.test(raw) ? Number(raw) : null;
};

/** The localStorage key prefix of a book's local reading position. */
export const READING_POSITION_PREFIX = "omn.reading::";

// One local position per book per origin.
const localKey = (uuid: BookUuid) => `${READING_POSITION_PREFIX}${uuid}`;

/** This device's last saved CFI for a book, the first-paint cache behind the server's row. */
export function loadLocalPosition(uuid: BookUuid): string | null {
  try {
    return localStorage.getItem(localKey(uuid));
  } catch {
    return null;
  }
}

export function saveLocalPosition(uuid: BookUuid, cfi: string) {
  try {
    localStorage.setItem(localKey(uuid), cfi);
  } catch {
    // Storage blocked: the server's row still holds the position.
  }
}

/** Drops this device's saved CFI, so a reread that moved the server's row to the start opens there. */
export function forgetLocalPosition(uuid: BookUuid) {
  try {
    localStorage.removeItem(localKey(uuid));
  } catch {
    // Storage blocked: there is nothing saved to drop.
  }
}

/** The stored whole-book percent when it places the reader past the cover (1 to 100); a 0 is the start itself. */
export const furtherInPercent = (record: Position | null) => {
  const percent = record?.percent ?? null;
  return percent !== null && percent >= 1 && percent <= 100 ? percent : null;
};

/** Where the reader opens; `holdFirstWrite` stops the cover landing under a stored percent it could not place from overwriting it. */
export function readerStart(
  deepLink: string | null,
  record: Position | null,
  localSaved: string | null,
): { cfi: string | null; holdFirstWrite: boolean } {
  if (deepLink !== null) return { cfi: deepLink, holdFirstWrite: false };
  const placeable = (anchor: string | null) =>
    anchor !== null && isEpubCfi(anchor) ? anchor : null;
  // The server's row outranks the local save: an accepted write replaces the whole row, so a
  // percent-only row is newer than any CFI this client posted.
  const cfi =
    placeable(record?.cfi ?? null) ??
    placeable(record?.derivedCfi ?? null) ??
    localSaved;
  return {
    cfi,
    holdFirstWrite: cfi === null && furtherInPercent(record) !== null,
  };
}
