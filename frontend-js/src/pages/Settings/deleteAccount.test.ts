import { describe, expect, it } from "vitest";
import { ApiError } from "../../api";
import { deleteRefusal, endsSession } from "./deleteAccount";

describe("deleteRefusal", () => {
  describe("a locked account", () => {
    it.each([
      ["600 seconds", 600, "10 minutes"],
      ["61 seconds, rounded up", 61, "2 minutes"],
      ["30 seconds, at least a minute", 30, "1 minute"],
      ["no seconds left", 0, "1 minute"],
    ])("tells the reader to try again in %s", (_case, secs, wait) => {
      const refusal = deleteRefusal(
        new ApiError(
          429,
          "Account locked after too many failed password attempts",
          secs,
        ),
      );

      expect(refusal).toEqual({
        message: `Your account is locked after too many failed password attempts. Try again in ${wait}.`,
        hint: null,
        field: false,
      });
    });

    it("asks to wait a minute when no Retry-After came back", () => {
      const refusal = deleteRefusal(new ApiError(429, "Too Many Requests"));

      expect(refusal).toEqual({
        message: "Too many attempts. Wait a minute and try again.",
        hint: null,
        field: false,
      });
    });
  });

  it("adds the way out to the last administrator's refusal", () => {
    const refusal = deleteRefusal(
      new ApiError(409, "Cannot remove the last administrator"),
    );

    expect(refusal).toEqual({
      message: "Cannot remove the last administrator",
      hint: "Make another reader an admin in Administration first.",
      field: false,
    });
  });

  it("passes the server's words for a wrong password and ties them to the field", () => {
    const refusal = deleteRefusal(new ApiError(403, "Password is incorrect."));

    expect(refusal).toEqual({
      message: "Password is incorrect.",
      hint: null,
      field: true,
    });
  });

  it.each([
    [
      "an impersonating admin",
      "End the impersonation before deleting this account.",
    ],
    [
      "a token or Basic caller",
      "Sign in with your password to delete your account.",
    ],
  ])("leaves the field alone for a 403 to %s", (_caller, text) => {
    const refusal = deleteRefusal(new ApiError(403, text));

    expect(refusal).toEqual({ message: text, hint: null, field: false });
  });

  it("passes on the message of any other failure", () => {
    const refusal = deleteRefusal(new TypeError("Failed to fetch"));

    expect(refusal).toEqual({
      message: "Failed to fetch",
      hint: null,
      field: false,
    });
  });
});

describe("endsSession", () => {
  it("reads a 401 as the session being gone", () => {
    expect(endsSession(new ApiError(401, "unauthorized"))).toBe(true);
  });

  it.each([
    ["a refusal", new ApiError(403, "Password is incorrect.")],
    ["a network failure", new TypeError("Failed to fetch")],
  ])("does not read %s as the session being gone", (_case, error) => {
    expect(endsSession(error)).toBe(false);
  });
});
