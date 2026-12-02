import { type ExpectMutationOptions, post } from "../utils/api";

/** The endpoints a shared review is made, switched and stopped through. */
export const reviewSharingUrls = {
  links: /\/api\/settings\/review-links(?:\?|$)/,
  adminShare: /\/api\/admin\/review-shares\/\d+(?:\?|$)/,
};

const shareUrl = (bookUuid: string) =>
  new RegExp(`/api/reviews/${bookUuid}/share(?:\\?|$)`);

/** The writes that make a review public, and the ones that take it back. */
export const reviewSharing = {
  /** A reader making the link to their own review; the request has no body. */
  create: (bookUuid: string): ExpectMutationOptions => ({
    method: "POST",
    url: shareUrl(bookUuid),
    expectedStatus: 200,
  }),

  /** An admin flipping the server-wide switch. */
  setLinks: (enabled: boolean): ExpectMutationOptions =>
    post(reviewSharingUrls.links, { enabled }, 204),

  /** An admin stopping one reader's link from the shared reviews list. */
  stopAsAdmin: (): ExpectMutationOptions => ({
    method: "DELETE",
    url: reviewSharingUrls.adminShare,
    expectedStatus: 204,
  }),
};
