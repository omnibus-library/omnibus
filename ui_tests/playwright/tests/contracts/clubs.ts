import type { ExpectMutationOptions, MutationMethod } from "../utils/api";

/** The club endpoints the Clubs page and a club's page write to. */
export const clubsUrls = {
  create: /\/api\/clubs(?:\?|$)/,
  invite: /\/api\/clubs\/\d+\/invitations(?:\?|$)/,
  answer: /\/api\/club-invitations\/\d+(?:\?|$)/,
  startBook: /\/api\/clubs\/\d+\/books(?:\?|$)/,
  notes: /\/api\/clubs\/\d+\/notes(?:\?|$)/,
};

const write = (
  method: MutationMethod,
  url: RegExp,
  expectedBody?: unknown,
  expectedStatus = 204,
): ExpectMutationOptions => ({ method, url, expectedBody, expectedStatus });

/** The writes a club's members make. */
export const clubs = {
  create: (name: string): ExpectMutationOptions =>
    write(
      "POST",
      clubsUrls.create,
      { name, description: null, visibility: "private" },
      201,
    ),

  invite: (userId: number): ExpectMutationOptions =>
    write("POST", clubsUrls.invite, { user_id: userId }),

  accept: (): ExpectMutationOptions =>
    write("POST", clubsUrls.answer, { accept: true }),

  startBook: (bookUuid: string): ExpectMutationOptions =>
    write("POST", clubsUrls.startBook, { book_uuid: bookUuid }),
};
