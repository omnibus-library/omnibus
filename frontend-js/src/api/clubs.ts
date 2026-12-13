import {
  type QueryClient,
  queryOptions,
  skipToken,
} from "@tanstack/react-query";
import { type BookDetail, toBookDetail } from "./books";
import type { BookUuid, UserId } from "./core";
import { ApiError, failure, ok, positiveInt, send } from "./core";
import {
  getAnswerInvitationUrl,
  browseClubs as getBrowseClubs,
  getCancelInvitationUrl,
  getClubsSetting,
  getClub as getClubWire,
  getDeleteClubUrl,
  getFinishBookUrl,
  getInviteUrl,
  getJoinClubUrl,
  getLeaveClubUrl,
  getPostClubsSettingUrl,
  getRemoveMemberUrl,
  getRemoveSuggestionUrl,
  getReorderSuggestionsUrl,
  getStartBookUrl,
  getSuggestBookUrl,
  getTransferOwnershipUrl,
  invitableUsers,
  listMyClubs,
  myInvitations,
  updateClub as patchClub,
  createClub as postClub,
} from "./generated/omnibus";
import type {
  ClubBookOutput,
  ClubInvitationOutput,
  ClubOutput,
  ClubPersonOutput,
  ClubSummaryOutput,
  CreateClubRequest,
  UpdateClubRequest,
} from "./generated/schemas";

export type ClubRole = ClubSummaryOutput["your_role"];
export type ClubVisibility = ClubSummaryOutput["visibility"];
export type ClubReadingState = ClubSummaryOutput["progress"][number]["state"];

/** The body a club route answers with, beside a 403, while an admin has turned clubs off. */
export const CLUBS_DISABLED = "clubs_disabled";

/** Whether `error` is the server saying clubs are off, the one answer that hides them. */
export const isClubsDisabled = (error: unknown) =>
  error instanceof ApiError &&
  error.status === 403 &&
  error.message.trim() === CLUBS_DISABLED;

/** Whether `error` never reached the server: the request itself failed, or the browser knows it is offline. */
export const isOffline = (error: unknown) =>
  !(error instanceof ApiError) &&
  (error instanceof TypeError ||
    (typeof navigator !== "undefined" && navigator.onLine === false));

/** A route parameter as a club id, or `null` unless it is a positive integer. */
export const parseClubId = (raw: string | null | undefined) => positiveInt(raw);

/** A reader as the club screens show one. */
export function toClubPerson(wire: ClubPersonOutput) {
  return {
    id: wire.user_id as UserId,
    name: wire.name,
    hasAvatar: wire.has_avatar,
  };
}

export type ClubPerson = ReturnType<typeof toClubPerson>;

/** A book the club reads or has read, with its dates in Unix seconds. */
export function toClubBook(wire: ClubBookOutput) {
  return {
    book: toBookDetail(wire.book),
    startedAt: wire.started_at,
    finishedAt: wire.finished_at ?? null,
  };
}

export type ClubBook = ReturnType<typeof toClubBook>;

/** Whether the library holds a file of the book, rather than knowing it from a paper copy or a wishlist. A club book comes without its file list, so its formats say. */
export const hasFile = (book: Pick<BookDetail, "formats">) =>
  book.formats.length > 0;

/** The screen's shape of a `ClubSummary`. */
export function toClubSummary(wire: ClubSummaryOutput) {
  return {
    id: wire.id,
    name: wire.name,
    description: wire.description,
    visibility: wire.visibility,
    owner: toClubPerson(wire.owner),
    memberCount: wire.member_count,
    role: wire.your_role,
    createdAt: wire.created_at,
    current: wire.current_book ? toClubBook(wire.current_book) : null,
    booksRead: wire.books_read,
    progress: wire.progress.map((p) => ({
      userId: p.user_id as UserId,
      state: p.state,
      percent: p.percent ?? null,
      lastReadAt: p.last_read_at ?? null,
    })),
  };
}

export type ClubSummary = ReturnType<typeof toClubSummary>;
export type MemberProgress = ClubSummary["progress"][number];

/** The screen's shape of `GET /api/clubs/{id}`. */
export function toClub(wire: ClubOutput) {
  return {
    ...toClubSummary(wire),
    members: wire.members.map((m) => ({
      ...toClubPerson(m),
      isOwner: m.is_owner,
      joinedAt: m.joined_at,
    })),
    invitations: wire.invitations.map((i) => ({
      ...toClubPerson(i),
      invitedBy: (i.invited_by ?? null) as UserId | null,
      invitedAt: i.invited_at,
    })),
    pastBooks: wire.past_books.map(toClubBook),
    upNext: wire.up_next.map((s) => ({
      book: toBookDetail(s.book),
      suggestedBy: s.suggested_by ? toClubPerson(s.suggested_by) : null,
    })),
  };
}

export type Club = ReturnType<typeof toClub>;
export type ClubMember = Club["members"][number];
export type ClubSuggestion = Club["upNext"][number];

/** An invitation waiting for your answer. */
export function toClubInvitation(wire: ClubInvitationOutput) {
  return {
    club: toClubSummary(wire.club),
    invitedBy: wire.invited_by ? toClubPerson(wire.invited_by) : null,
    invitedAt: wire.invited_at,
  };
}

export type ClubInvitation = ReturnType<typeof toClubInvitation>;

/** The clubs you are in. A 403 `clubs_disabled` means clubs are off. */
export const myClubsQuery = queryOptions({
  queryKey: ["clubs", "mine"],
  queryFn: async () => ok(await listMyClubs()).map(toClubSummary),
});

/** Open clubs you could join. */
export const browseClubsQuery = queryOptions({
  queryKey: ["clubs", "browse"],
  queryFn: async () => ok(await getBrowseClubs()).map(toClubSummary),
});

/** Your invitations, newest first. */
export const clubInvitationsQuery = queryOptions({
  queryKey: ["clubs", "invitations"],
  queryFn: async () => ok(await myInvitations()).map(toClubInvitation),
});

/** One club, or `null` when it is gone or private to you. */
export async function fetchClub(id: number): Promise<Club | null> {
  const res = await getClubWire(id);
  if (res.status === 404) return null;
  return toClub(ok(res));
}

export const clubQuery = (id: number | null) =>
  queryOptions({
    queryKey: ["clubs", "club", id],
    queryFn: id === null ? skipToken : () => fetchClub(id),
  });

/** Readers who could be invited to club `id`, matching `q`; up to 20. */
export const invitableQuery = (id: number, q: string) =>
  queryOptions({
    queryKey: ["clubs", "club", id, "invitable", q],
    queryFn: async ({ signal }) =>
      ok(await invitableUsers(id, q ? { q } : {}, { signal })).map(
        toClubPerson,
      ),
  });

/** Refetches every club read after a write; resolves once the active ones have answered. */
export const invalidateClubs = (client: QueryClient) =>
  client.invalidateQueries({ queryKey: ["clubs"] });

/** Creates a club you own. */
export async function createClub(body: CreateClubRequest): Promise<Club> {
  const res = await postClub(body);
  if (res.status !== 201) throw failure(res);
  return toClub(res.data);
}

/** Changes the fields sent and leaves the rest. */
export async function updateClub(
  id: number,
  body: UpdateClubRequest,
): Promise<Club> {
  return toClub(ok(await patchClub(id, body)));
}

export const deleteClub = (id: number) =>
  send(getDeleteClubUrl(id), "DELETE").then(() => {});

export const joinClub = (id: number) =>
  send(getJoinClubUrl(id), "POST").then(() => {});

export const leaveClub = (id: number) =>
  send(getLeaveClubUrl(id), "POST").then(() => {});

/** Accepts the invitation to club `id`, or declines it. */
export const answerInvitation = (id: number, accept: boolean) =>
  send(getAnswerInvitationUrl(id), "POST", { accept }).then(() => {});

export const inviteReader = (id: number, userId: UserId) =>
  send(getInviteUrl(id), "POST", { user_id: userId }).then(() => {});

export const cancelInvitation = (id: number, userId: UserId) =>
  send(getCancelInvitationUrl(id, userId), "DELETE").then(() => {});

export const removeMember = (id: number, userId: UserId) =>
  send(getRemoveMemberUrl(id, userId), "DELETE").then(() => {});

export const transferOwnership = (id: number, userId: UserId) =>
  send(getTransferOwnershipUrl(id), "PUT", { user_id: userId }).then(() => {});

export const startClubBook = (id: number, uuid: BookUuid) =>
  send(getStartBookUrl(id), "POST", { book_uuid: uuid }).then(() => {});

export const finishClubBook = (id: number) =>
  send(getFinishBookUrl(id), "POST").then(() => {});

export const suggestClubBook = (id: number, uuid: BookUuid) =>
  send(getSuggestBookUrl(id), "POST", { book_uuid: uuid }).then(() => {});

export const removeSuggestion = (id: number, uuid: BookUuid) =>
  send(getRemoveSuggestionUrl(id, encodeURIComponent(uuid)), "DELETE").then(
    () => {},
  );

/** Puts the whole up-next list in this order. */
export const reorderSuggestions = (id: number, uuids: BookUuid[]) =>
  send(getReorderSuggestionsUrl(id), "PUT", { book_uuids: uuids }).then(
    () => {},
  );

/** Whether clubs are on for the server; admins only. */
export const clubsSettingQuery = queryOptions({
  queryKey: ["admin", "clubs"],
  queryFn: async () => ok(await getClubsSetting()),
});

/** Turns clubs on or off for every reader. */
export const setClubsEnabled = (enabled: boolean) =>
  send(getPostClubsSettingUrl(), "POST", { enabled }).then(() => {});
