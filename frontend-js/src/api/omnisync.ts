import { queryOptions } from "@tanstack/react-query";
import type { BookUuid } from "./core";
import { ok, send } from "./core";
import {
  getAdminOmnisync,
  getCancelOmnisyncRequestUrl,
  getDeleteOmnisyncUrl,
  getOmnisync,
  getOmnisyncChoices,
  getPostOmnisyncUrl,
  getPutAdminOmnisyncUrl,
  getRetryOmnisyncModelUrl,
} from "./generated/omnibus";
import type {
  OmnisyncAudioSourceOutput as OmnisyncAudioSource,
  OmnisyncPairChoicesOutput as OmnisyncPairChoices,
  OmnisyncSettingsOutput as OmnisyncSettings,
  OmnisyncStatusOutput as OmnisyncStatus,
} from "./generated/schemas";
import {
  OmnisyncSettings as OmnisyncSettingsSchema,
  OmnisyncStatus as OmnisyncStatusSchema,
} from "./generated/schemas";

// The screens read these wire shapes unchanged, so they are re-exported verbatim.
export type {
  OmnisyncAudioChoiceOutput as OmnisyncAudioChoice,
  OmnisyncAudioSourceOutput as OmnisyncAudioSource,
  OmnisyncBookRefOutput as OmnisyncBookRef,
  OmnisyncEbookChoiceOutput as OmnisyncEbookChoice,
  OmnisyncPairChoicesOutput as OmnisyncPairChoices,
  OmnisyncPairOutput as OmnisyncPair,
  OmnisyncSettingsOutput as OmnisyncSettings,
  OmnisyncStatusOutput as OmnisyncStatus,
} from "./generated/schemas";

/** Whether a book's formats are matched word by word, and any generation waiting, running or failed. */
export async function fetchOmnisyncStatus(
  uuid: BookUuid,
): Promise<OmnisyncStatus> {
  return ok(await getOmnisync(encodeURIComponent(uuid)));
}

/** The EPUB files and audio sources an admin can generate a book's map from, with the current pair. */
export async function fetchOmnisyncChoices(
  uuid: BookUuid,
): Promise<OmnisyncPairChoices> {
  return ok(await getOmnisyncChoices(encodeURIComponent(uuid)));
}

/** Queues a map for one EPUB file and one audio source; answers the book's new status. */
export async function generateOmnisyncMap(
  uuid: BookUuid,
  pair: { ebookFileId: number; audio: OmnisyncAudioSource },
): Promise<OmnisyncStatus> {
  // `send`, not the generated fetcher, so a 409 or 422 surfaces the server's sentence.
  const res = await send(getPostOmnisyncUrl(encodeURIComponent(uuid)), "POST", {
    ebook_file_id: pair.ebookFileId,
    audio: pair.audio,
  });
  return OmnisyncStatusSchema.parse(await res.json());
}

/** Stops a book's generation if one is waiting or running; a finished map stays in use. */
export async function cancelOmnisyncRequest(uuid: BookUuid): Promise<void> {
  await send(getCancelOmnisyncRequestUrl(encodeURIComponent(uuid)), "DELETE");
}

/** Deletes a book's map and stops any generation waiting or running for it. */
export async function removeOmnisyncMap(uuid: BookUuid): Promise<void> {
  await send(getDeleteOmnisyncUrl(encodeURIComponent(uuid)), "DELETE");
}

// The admin's side. Every query key starts with "admin".

/** The switch, the speech model's install state, the book being matched and the queue. */
export const omnisyncSettingsQuery = queryOptions({
  queryKey: ["admin", "omnisync"],
  queryFn: async () => ok(await getAdminOmnisync()),
});

/** Turns Omnisync on (installing the model) or off (dropping the queue); answers the new settings. */
export async function setOmnisyncEnabled(
  enabled: boolean,
): Promise<OmnisyncSettings> {
  const res = await send(getPutAdminOmnisyncUrl(), "PUT", { enabled });
  return OmnisyncSettingsSchema.parse(await res.json());
}

/** Starts the speech model download again after it failed; answers the new settings. */
export async function retryOmnisyncModel(): Promise<OmnisyncSettings> {
  const res = await send(getRetryOmnisyncModelUrl(), "POST");
  return OmnisyncSettingsSchema.parse(await res.json());
}
