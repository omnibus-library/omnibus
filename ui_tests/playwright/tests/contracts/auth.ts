import { type ExpectMutationOptions, post } from "../utils/api";

/** The sign-in endpoints the auth pages and the user menu talk to. */
export const authUrls = {
  login: /\/api\/auth\/login(?:\?|$)/,
  logout: /\/api\/auth\/logout(?:\?|$)/,
  register: /\/api\/auth\/register(?:\?|$)/,
  registration: /\/api\/auth\/registration(?:\?|$)/,
  account: /\/api\/auth\/account(?:\?|$)/,
  me: /\/api\/auth\/me(?:\?|$)/,
};

/** The writes a reader makes to start and end a session, to sign up, or to delete their account. */
export const auth = {
  login: (status = 200): ExpectMutationOptions =>
    post(authUrls.login, undefined, status),

  logout: (): ExpectMutationOptions => post(authUrls.logout, undefined, 204),

  register: (status = 200): ExpectMutationOptions =>
    post(authUrls.register, undefined, status),

  deleteAccount: (status = 204): ExpectMutationOptions => ({
    method: "DELETE",
    url: authUrls.account,
    expectedStatus: status,
  }),
};
