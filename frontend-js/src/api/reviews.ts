import { queryOptions } from "@tanstack/react-query";
import type { BookUuid, UserId } from "./core";
import { ok, send } from "./core";
import {
  getBookReviews,
  getDeleteReviewShareUrl,
  getDeleteReviewUrl,
  getDeleteSharedReviewUrl,
  getPatchReviewUrl,
  getPostReviewLinksUrl,
  getPostReviewShareUrl,
  getReviewLinks,
  getReviewShare,
  getSharedReviews,
} from "./generated/omnibus";
import type {
  AttributedReview as AttributedReviewWire,
  BookReviewsOutput as BookReviewsWire,
  ReviewPatch,
  ReviewShare as ReviewShareWire,
  Review as ReviewWire,
  SharedReviewListing as SharedReviewWire,
  ReviewSummary as SummaryWire,
} from "./generated/schemas";
import {
  Review as ReviewSchema,
  ReviewShare as ReviewShareSchema,
} from "./generated/schemas";

/** The screen's shape of the reader's own review, private notes included. */
export function toReview(wire: ReviewWire) {
  return {
    stars: wire.stars ?? null,
    bodyMd: wire.body_md ?? null,
    bodyHtml: wire.body_html ?? null,
    notesMd: wire.notes_md ?? null,
    notesHtml: wire.notes_html ?? null,
    spoiler: wire.spoiler,
    ratedAt: wire.rated_at ?? null,
    createdAt: wire.created_at,
    updatedAt: wire.updated_at,
  };
}

export type MyReview = ReturnType<typeof toReview>;

/** Another reader's review: who wrote it, their stars and public text, never their notes. */
function toOtherReview(wire: AttributedReviewWire) {
  return {
    reader: {
      id: wire.user_id as UserId,
      name: wire.username,
      hasAvatar: wire.has_avatar ?? false,
    },
    stars: wire.stars ?? null,
    bodyMd: wire.body_md ?? null,
    bodyHtml: wire.body_html ?? null,
    spoiler: wire.spoiler,
    ratedAt: wire.rated_at ?? null,
    createdAt: wire.created_at,
    updatedAt: wire.updated_at,
  };
}

export type OtherReview = ReturnType<typeof toOtherReview>;

function toSummary(wire: SummaryWire) {
  return {
    average: wire.average_stars,
    ratings: wire.ratings,
    buckets: wire.buckets.map((b) => ({
      halfStars: b.half_stars,
      readers: b.readers,
    })),
  };
}

export type ReviewSummary = ReturnType<typeof toSummary>;

/** The screen's shape of `GET /api/reviews/{uuid}`; `summary` is `null` until the server has one to give. */
export function toBookReviews(wire: BookReviewsWire) {
  return {
    mine: wire.mine ? toReview(wire.mine) : null,
    others: wire.others.map(toOtherReview),
    summary: wire.summary ? toSummary(wire.summary) : null,
  };
}

export type BookReviews = ReturnType<typeof toBookReviews>;

/** Your review, everyone else's, and the household's stars summed up. */
export async function fetchReviews(uuid: BookUuid): Promise<BookReviews> {
  return toBookReviews(ok(await getBookReviews(encodeURIComponent(uuid))));
}

/**
 * The fields of your review to change: one left out stays as it is, `null`
 * clears it. Text is Markdown; blank text counts as cleared.
 */
export type ReviewChange = {
  stars?: number | null;
  bodyMd?: string | null;
  notesMd?: string | null;
  spoiler?: boolean;
};

/** The merge-patch body for `change`: only the fields it names, blank text sent as `null`. */
export function toReviewPatch(change: ReviewChange): ReviewPatch {
  const text = (md: string | null) => (md?.trim() ? md : null);
  return {
    ...(change.stars !== undefined && { stars: change.stars }),
    ...(change.bodyMd !== undefined && { body_md: text(change.bodyMd) }),
    ...(change.notesMd !== undefined && { notes_md: text(change.notesMd) }),
    ...(change.spoiler !== undefined && { spoiler: change.spoiler }),
  };
}

/** Changes your review; `null` means the change left it empty, and the server deleted it. */
export async function saveReview(
  uuid: BookUuid,
  change: ReviewChange,
): Promise<MyReview | null> {
  // The generated fetcher has no validator for a nullable 200, and would JSON-parse an error's plain text.
  const res = await send(
    getPatchReviewUrl(encodeURIComponent(uuid)),
    "PATCH",
    toReviewPatch(change),
  );
  const saved = ReviewSchema.nullable().parse(await res.json());
  return saved && toReview(saved);
}

/** Removes your stars, text and notes together. */
export async function deleteReview(uuid: BookUuid): Promise<void> {
  await send(getDeleteReviewUrl(encodeURIComponent(uuid)), "DELETE");
}

/**
 * Your review's public link: whether the server hands links out, why not when it doesn't
 * (`disabled`: an admin has review links off; `no_public_url`: the server has no public
 * address to build them on), and yours once you made one.
 */
function toReviewShare(wire: ReviewShareWire) {
  return {
    available: wire.available,
    blockedBy: wire.blocked_by ?? null,
    url: wire.url ?? null,
  };
}

export type ReviewLink = ReturnType<typeof toReviewShare>;

/** Whether you can share your review of the book, and its link if you have. */
export async function fetchReviewShare(uuid: BookUuid): Promise<ReviewLink> {
  return toReviewShare(ok(await getReviewShare(encodeURIComponent(uuid))));
}

/** Makes the link to your review, or hands back the one it has; the server's reason on a refusal. */
export async function shareReview(uuid: BookUuid): Promise<ReviewLink> {
  // `send`, not the generated fetcher, so a 409 surfaces the server's sentence.
  const res = await send(
    getPostReviewShareUrl(encodeURIComponent(uuid)),
    "POST",
  );
  return toReviewShare(ReviewShareSchema.parse(await res.json()));
}

/** Ends your review's link for good; sharing again makes a new one. */
export async function stopSharingReview(uuid: BookUuid): Promise<void> {
  await send(getDeleteReviewShareUrl(encodeURIComponent(uuid)), "DELETE");
}

// The admin's side of review links. Every query key starts with "admin".

/** Whether readers may share a review by public link. */
export const reviewLinksQuery = queryOptions({
  queryKey: ["admin", "review-links"],
  queryFn: async () => ok(await getReviewLinks()),
});

/** Turns review links on or off for the whole server. */
export async function setReviewLinksEnabled(enabled: boolean) {
  await send(getPostReviewLinksUrl(), "POST", { enabled });
}

/** One review a reader has shared by link, as the admin's list shows it. */
function toSharedReview(wire: SharedReviewWire) {
  return {
    reviewId: wire.review_id,
    reader: { id: wire.user_id as UserId, name: wire.username },
    bookUuid: wire.book_uuid as BookUuid,
    bookTitle: wire.book_title ?? null,
    sharedAt: wire.shared_at,
    url: wire.url ?? null,
  };
}

export type SharedReview = ReturnType<typeof toSharedReview>;

/** Every review shared by link, newest link first. */
export const sharedReviewsQuery = queryOptions({
  queryKey: ["admin", "review-shares"],
  queryFn: async () => ok(await getSharedReviews()).map(toSharedReview),
});

/** Ends one reader's link for good; they can share again, on a new link. */
export async function stopSharedReview(reviewId: number): Promise<void> {
  await send(getDeleteSharedReviewUrl(reviewId), "DELETE");
}
