import { ApiError } from "../../api";
import { count } from "../../format";

/** What a refused delete says: `field` when it is the password's fault, `hint` a second line on how to go on. */
export type DeleteRefusal = {
  message: string;
  hint: string | null;
  field: boolean;
};

/** Turns a refused or failed delete into what the dialog shows. */
export function deleteRefusal(error: Error): DeleteRefusal {
  const refusal = { message: error.message, hint: null, field: false };
  if (!(error instanceof ApiError)) return refusal;
  switch (error.status) {
    case 403:
      return { ...refusal, field: true };
    case 409:
      return {
        ...refusal,
        hint: "Make another reader an admin in Administration first.",
      };
    case 429:
      return {
        ...refusal,
        message:
          error.retryAfterSecs === null
            ? "Too many attempts. Wait a minute and try again."
            : `Your account is locked after too many failed password attempts. Try again in ${count(Math.max(1, Math.ceil(error.retryAfterSecs / 60)), "minute")}.`,
      };
    default:
      return refusal;
  }
}
