import {
  type QueryClient,
  queryOptions,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { useNavigate } from "react-router";
import {
  type BookDetail,
  type BookUuid,
  fetchAlignment,
  fetchBook,
  fetchBookHousehold,
  fetchChapterList,
  fetchCopies,
  fetchHighlights,
  fetchInsights,
  fetchJournalEntries,
  fetchOmnisyncChoices,
  fetchOmnisyncStatus,
  fetchProgress,
  fetchReadSessions,
  fetchReadStatus,
  fetchReads,
  fetchReviewShare,
  fetchReviews,
  fetchShelves,
  fetchShelvesContaining,
  fetchSmartShelvesContaining,
  fetchSuggestions,
  fetchWishlist,
  type Suggestions,
} from "../../api";
import { omnisyncPollMs } from "./omnisync";
import type { ShelfFacts } from "./shelves";

// The cached answers more than one stop reads; the keys let a write invalidate by prefix.

export const bookQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid],
    queryFn: () => fetchBook(uuid),
  });

/** Drops every cached answer about a book, for a page that is about to leave it. */
export const forgetBook = (client: QueryClient, uuid: BookUuid) =>
  client.removeQueries({ queryKey: bookQuery(uuid).queryKey });

/** Forgets the book and goes home, for a delete that took the whole book with it. */
export function useLeaveBook(uuid: BookUuid) {
  const client = useQueryClient();
  const navigate = useNavigate();
  return () => {
    forgetBook(client, uuid);
    navigate("/", { replace: true });
  };
}

export const progressQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "progress"],
    queryFn: () => fetchProgress(uuid),
  });

export const alignmentQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "alignment"],
    queryFn: () => fetchAlignment(uuid),
  });

/** Whether the formats are matched word by word; asked again while a generation waits or runs. */
export const omnisyncQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "omnisync"],
    queryFn: () => fetchOmnisyncStatus(uuid),
    refetchInterval: (query) => omnisyncPollMs(query.state.data),
  });

/** What an admin can generate the book's map from, read when the generate dialog opens. */
export const omnisyncChoicesQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "omnisync", "choices"],
    queryFn: () => fetchOmnisyncChoices(uuid),
    // The current pair moves with every finished map.
    staleTime: 0,
  });

/** The book's table of contents or PDF outline, and how many spine documents or pages it has. */
export const chaptersQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "chapters"],
    queryFn: () => fetchChapterList(uuid),
  });

export const readStatusQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "readStatus"],
    queryFn: () => fetchReadStatus(uuid),
  });

/** Your reads of the book, newest first. */
export const readsQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "reads"],
    queryFn: () => fetchReads(uuid),
  });

/** Every sitting in one read, newest first; under the book's key so a write to it refreshes them. */
export const readSessionsQuery = (uuid: BookUuid, readId: number) =>
  queryOptions({
    queryKey: ["book", uuid, "reads", readId, "sessions"],
    queryFn: () => fetchReadSessions(readId),
  });

/** What a status write or a deleted read makes stale besides the status itself: the reads, the smart shelves and stats. */
export const afterReadsChange = (uuid: BookUuid) => [
  readsQuery(uuid).queryKey,
  shelvesQuery(uuid).queryKey,
  ["stats"],
];

/** Your review, other readers' and the household summary: one read, so the summary agrees with the list. */
export const reviewsQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "reviews"],
    queryFn: () => fetchReviews(uuid),
  });

/** Whether the server hands out review links, and the link to your review once you made one. */
export const reviewShareQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "reviews", "share"],
    queryFn: () => fetchReviewShare(uuid),
  });

export const highlightsQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "highlights"],
    queryFn: () => fetchHighlights(uuid),
  });

export const journalQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "journal"],
    queryFn: () => fetchJournalEntries(uuid),
  });

export const copiesQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "copies"],
    queryFn: () => fetchCopies(uuid),
  });

export const wishlistQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "wishlist"],
    queryFn: () => fetchWishlist(uuid),
  });

/** The reader's wishlist entry for a book with no files, which the page draws as a wish; else `null`. */
export function useWish(book: BookDetail) {
  const fileless = book.formats.length === 0;
  const wish = useQuery({ ...wishlistQuery(book.uuid), enabled: fileless });
  // A disabled query still answers from the cache: an entry read before an import must not outlive the file.
  return fileless ? (wish.data ?? null) : null;
}

/** The shelf list and the shelves holding the book by hand and by rule: one read, so they agree. */
export const shelvesQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "shelves"],
    queryFn: async (): Promise<ShelfFacts> => {
      const [all, manualIds, smartIds] = await Promise.all([
        fetchShelves(),
        fetchShelvesContaining(uuid),
        fetchSmartShelvesContaining(uuid),
      ]);
      return { all, manualIds, smartIds };
    },
  });

const SUGGESTION_POLL_MS = 2500;
/** How many times a still-pending answer is asked for again before it settles as unavailable. */
export const SUGGESTION_POLLS = 5;

/** The wait before asking again: while the server is still fetching, up to {@link SUGGESTION_POLLS} more times. */
export const suggestionPollMs = (
  data: Suggestions | undefined,
  answers: number,
) =>
  data?.status === "pending" && answers <= SUGGESTION_POLLS
    ? SUGGESTION_POLL_MS
    : false;

/** Whether the lookup has given up: the server says it failed, or a pending answer was asked for as often as it will be. */
export const suggestionsUnavailable = (
  data: Suggestions | undefined,
  answers: number,
) =>
  data?.status === "unavailable" ||
  (data?.status === "pending" && suggestionPollMs(data, answers) === false);

export const suggestionsQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "suggestions"],
    queryFn: () => fetchSuggestions(uuid),
    // A repeated "pending" must still reach the screen, which counts the answers.
    structuralSharing: false,
    refetchInterval: (query) =>
      suggestionPollMs(query.state.data, query.state.dataUpdateCount),
  });

export const insightsQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "insights"],
    queryFn: () => fetchInsights(uuid),
  });

/** The other readers who share their stats and have sat down with the book. */
export const householdQuery = (uuid: BookUuid) =>
  queryOptions({
    queryKey: ["book", uuid, "household"],
    queryFn: () => fetchBookHousehold(uuid),
  });

// A copy write changes the record (`hasPhysical`, visibility), the copies and the shelf facts; a
// wishlist write the record and the wish. Both share this refresh, and nothing else on the page moves.
export function refreshAround(client: QueryClient, uuid: BookUuid) {
  return Promise.all([
    client.invalidateQueries({
      queryKey: bookQuery(uuid).queryKey,
      exact: true,
    }),
    ...[copiesQuery, wishlistQuery, shelvesQuery].map((query) =>
      client.invalidateQueries({ queryKey: query(uuid).queryKey }),
    ),
  ]);
}
