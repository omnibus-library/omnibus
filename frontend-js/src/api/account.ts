import { queryOptions } from "@tanstack/react-query";
import { failure, ok, send } from "./core";
import {
  getChangePasswordUrl,
  getDeleteAccountUrl,
  getDeleteAvatarUrl,
  getKindleDelivery,
  getPostAvatarUrl,
  getPostBookDetailScrollStopsUrl,
  getPostHiddenFormatsUrl,
  getPostKindleEmailUrl,
  getPostOthersHighlightsUrl,
  getPostProfileUrl,
  getPostShareStatsUrl,
  getPostStackSeriesUrl,
  getPostStatsExclusionsUrl,
} from "./generated/omnibus";
import type { OthersHighlights as OthersHighlightsWire } from "./generated/schemas";
import type { FilterClause } from "./library";

/** Whose shared highlights the EPUB reader marks: nobody's, your book clubs', or those and ones shared with everyone. */
export type OthersHighlights = OthersHighlightsWire;

/** Saves the name other readers see; `null` clears it, so the username shows. */
export async function setDisplayName(name: string | null): Promise<void> {
  await send(getPostProfileUrl(), "POST", { display_name: name });
}

/** Replaces the signed-in reader's picture with `file`. */
export async function uploadAvatar(file: File): Promise<void> {
  const form = new FormData();
  form.append("avatar", file);
  // Multipart sets its own Content-Type, so this skips `send`.
  const res = await fetch(getPostAvatarUrl(), { method: "POST", body: form });
  if (!res.ok) throw failure({ status: res.status, data: await res.text() });
}

/** Removes the picture, so initials show instead. */
export async function deleteAvatar(): Promise<void> {
  await send(getDeleteAvatarUrl(), "DELETE");
}

const saveSwitch = (url: string) => async (enabled: boolean) => {
  await send(url, "POST", { enabled });
};

/** Saves the reader's Stack series preference. */
export const setStackSeries = saveSwitch(getPostStackSeriesUrl());

/** Saves whether a book's page stops at each section as it scrolls. */
export const setBookDetailScrollStops = saveSwitch(
  getPostBookDetailScrollStopsUrl(),
);

/** Saves whether other readers on this server may see the reader's stats. */
export const setShareStats = saveSwitch(getPostShareStatsUrl());

/** Saves whose shared highlights the EPUB reader marks. */
export async function setOthersHighlights(
  whose: OthersHighlights,
): Promise<void> {
  await send(getPostOthersHighlightsUrl(), "POST", {
    others_highlights: whose,
  });
}

/** Replaces the formats the reader's library view leaves out. */
export async function setHiddenFormats(formats: string[]): Promise<void> {
  await send(getPostHiddenFormatsUrl(), "POST", { formats });
}

/** Replaces the filter whose matching books the reader's stats leave out; no clauses leaves nothing out. */
export async function setStatsExclusions(
  clauses: FilterClause[],
): Promise<void> {
  await send(getPostStatsExclusionsUrl(), "POST", { clauses });
}

/** Saves the address Send to Kindle delivers to; `null` clears it. */
export async function setKindleEmail(email: string | null): Promise<void> {
  await send(getPostKindleEmailUrl(), "POST", { email });
}

/** The address books are sent from, or `null` when the server has no email delivery set up. */
export async function fetchKindleSender(): Promise<string | null> {
  return ok(await getKindleDelivery()).sender_address ?? null;
}

export const kindleSenderQuery = queryOptions({
  queryKey: ["kindle-delivery"],
  queryFn: fetchKindleSender,
});

/** Switches the password; every other session is signed out and this one stays. */
export async function changePassword(
  currentPassword: string,
  newPassword: string,
): Promise<void> {
  await send(getChangePasswordUrl(), "POST", {
    current_password: currentPassword,
    new_password: newPassword,
  });
}

/** Deletes the signed-in account for good; refusals are `ApiError`s (403 wrong password, 409 only admin, 429 locked). */
export async function deleteAccount(password: string): Promise<void> {
  await send(getDeleteAccountUrl(), "DELETE", { password });
}
