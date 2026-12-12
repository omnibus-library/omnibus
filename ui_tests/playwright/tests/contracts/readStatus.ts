import type { ReadStatus } from "../data/readStatus";
import { legacyStatus } from "../data/readStatus";
import { expect } from "../fixtures/test";
import type { ExpectMutationOptions } from "../utils/api";

/** The read-status and reads endpoints the book page and readers write to. */
export const readStatusUrls = {
  set: /\/api\/read-status(?:\?|$)/,
  deleteRead: /\/api\/reads\/\d+(?:\?|$)/,
};

/** The read-status writes a reader makes, and the reads they delete. */
export const readStatus = {
  /** The write a reader or the book page's control makes: the full status, the legacy one and when; no arguments pins no body. */
  set: (bookUuid?: string, status?: ReadStatus): ExpectMutationOptions => ({
    method: "PUT",
    url: readStatusUrls.set,
    expectedBody:
      bookUuid && status
        ? {
            book_uuid: bookUuid,
            reading_status: status,
            status: legacyStatus(status),
            at: expect.any(Number),
          }
        : undefined,
    expectedStatus: 200,
  }),

  /** The write an open makes, once the page load and its fetches settle. */
  setOnOpen: (bookUuid: string, status: ReadStatus): ExpectMutationOptions => ({
    ...readStatus.set(bookUuid, status),
    timeout: 20_000,
  }),

  /** Delete read in the reading log; the server always answers 204. */
  deleteRead: (): ExpectMutationOptions => ({
    method: "DELETE",
    url: readStatusUrls.deleteRead,
    expectedStatus: 204,
  }),
};
