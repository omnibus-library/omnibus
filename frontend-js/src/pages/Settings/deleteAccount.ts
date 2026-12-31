import { ApiError } from "../../api";
import { count } from "../../format";

const WRONG_PASSWORD = "Password is incorrect.";

/** What a refused delete says: `field` when it is the password's fault, `hint` a second line on how to go on, `clearPassword` when the typed password is no use any more. */
export type DeleteRefusal = {
  message: string;
  hint: string | null;
  field: boolean;
  clearPassword: boolean;
};

/** Turns a refused or failed delete into what the dialog shows. */
export function deleteRefusal(error: Error): DeleteRefusal {
  const refusal = {
    message: error.message,
    hint: null,
    field: false,
    clearPassword: false,
  };
  if (!(error instanceof ApiError)) return refusal;
  switch (error.status) {
    case 403:
      // Other 403s (impersonating, a token) are about the request, not the password.
      return { ...refusal, field: error.message === WRONG_PASSWORD };
    case 409:
      return {
        ...refusal,
        hint: "Make another reader an admin in Administration first.",
      };
    case 429:
      return {
        ...refusal,
        clearPassword: true,
        message:
          error.retryAfterSecs === null
            ? "Too many attempts. Wait a minute and try again."
            : `Your account is locked after too many failed password attempts. Try again in ${count(Math.max(1, Math.ceil(error.retryAfterSecs / 60)), "minute")}.`,
      };
    default:
      return refusal;
  }
}
