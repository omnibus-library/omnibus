import { expect } from "../fixtures/test";
import {
  type ExpectMutationOptions,
  type ForcedRequest,
  post,
} from "../utils/api";

/** The progress endpoints the reader posts to. */
export const progressUrls = {
  save: /\/api\/progress(?:\?|$)/,
  get: /\/api\/progress\/[0-9a-f-]{36}(?:\?|$)/,
  recent: /\/api\/progress\/recent(?:\?|$)/,
};

/** The writes the reader makes to the reader's saved position. */
export const progress = {
  /** The save a page turn makes. */
  save: (): ExpectMutationOptions => post(progressUrls.save),

  /** The save a paged reader makes, with the page anchor and percent it sends. */
  savePage: (
    bookUuid: string,
    epubCfi: string,
    percent: number,
  ): ExpectMutationOptions => ({
    ...progress.save(),
    expectedBody: {
      book_uuid: bookUuid,
      format: "epub",
      epub_cfi: epubCfi,
      progress_percent: percent,
      client_updated_at: expect.any(Number),
    },
  }),

  /** The ebook start a Reread from the beginning writes: percent 0 and no CFI, dated now. */
  saveStart: (bookUuid: string): ExpectMutationOptions => ({
    ...progress.save(),
    expectedBody: {
      book_uuid: bookUuid,
      format: "epub",
      progress_percent: 0,
      client_updated_at: expect.any(Number),
    },
  }),

  /** The save a contents jump makes, once the new chapter has rendered. */
  saveAfterJump: (): ExpectMutationOptions => ({
    ...progress.save(),
    timeout: 20_000,
  }),

  /** The read the user menu makes for its resume rows. */
  recent: (): ForcedRequest => ({ method: "GET", url: progressUrls.recent }),

  /** The save the audio player makes for a position, filed under the part it plays. */
  saveAudio: (
    bookUuid: string,
    seconds: number,
    bookFileId: number,
  ): ExpectMutationOptions => ({
    ...progress.save(),
    expectedBody: {
      book_uuid: bookUuid,
      format: "audio",
      audio_position_seconds: seconds,
      book_file_id: bookFileId,
    },
  }),
};
