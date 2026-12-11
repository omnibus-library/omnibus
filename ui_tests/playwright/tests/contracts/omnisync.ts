import type { OmnisyncAudioSource } from "../data/omnisync";
import type { ExpectMutationOptions, ForcedRequest } from "../utils/api";

/** The Omnisync endpoints the sync row, the generate dialog and the admin card call. */
export const omnisyncUrls = {
  map: /\/api\/books\/[^/]+\/omnisync(?:\?|$)/,
  request: /\/api\/books\/[^/]+\/omnisync\/request(?:\?|$)/,
  modelRetry: /\/api\/admin\/omnisync\/model\/retry(?:\?|$)/,
  settings: /\/api\/admin\/omnisync(?:\?|$)/,
};

/** The writes an admin makes to match a book word by word, and to the switch. */
export const omnisync = {
  /** The generate dialog's Generate, queueing `ebookFileId` with `audio`. */
  generate: (
    ebookFileId: number,
    audio: OmnisyncAudioSource,
  ): ExpectMutationOptions => ({
    method: "POST",
    url: omnisyncUrls.map,
    expectedBody: { ebook_file_id: ebookFileId, audio },
    expectedStatus: 202,
  }),

  /** Cancel, confirmed: the waiting or running match stops, a finished map stays. */
  cancel: (): ExpectMutationOptions => ({
    method: "DELETE",
    url: omnisyncUrls.request,
    expectedStatus: 204,
  }),

  /** Remove, confirmed. */
  remove: (): ExpectMutationOptions => ({
    method: "DELETE",
    url: omnisyncUrls.map,
    expectedStatus: 204,
  }),

  /** The admin card's switch. */
  setEnabled: (enabled: boolean): ExpectMutationOptions => ({
    method: "PUT",
    url: omnisyncUrls.settings,
    expectedBody: { enabled },
    expectedStatus: 200,
  }),

  /** The switch's write, for forcing it to fail. */
  settingsRequest: (): ForcedRequest => ({
    method: "PUT",
    url: omnisyncUrls.settings,
  }),

  /** The generate write, for forcing it to fail. */
  generateRequest: (): ForcedRequest => ({
    method: "POST",
    url: omnisyncUrls.map,
  }),
};
