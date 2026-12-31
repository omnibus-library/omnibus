import { afterEach, describe, expect, it, vi } from "vitest";
import { forgetAccountData } from "./localData";

const stored = () => Object.keys(localStorage).sort();

describe("forgetAccountData", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
  });

  it("removes what this browser keeps for the account, and its books' local positions", () => {
    for (const key of [
      "omn.listening.rate::7::book-a",
      "omn.syncprompt::7::book-a::kobo",
      "omn.reading::book-a",
      "omn.listening::book-a",
    ]) {
      localStorage.setItem(key, "x");
    }

    forgetAccountData(7);

    expect(stored()).toEqual([]);
  });

  it("keeps another reader's keys and the device's own preferences", () => {
    for (const key of [
      "omn.listening.rate::8::book-a",
      "omnibus.view_prefs.last_library",
      "omn.theme",
      "omnibus.listen.volume",
    ]) {
      localStorage.setItem(key, "x");
    }

    forgetAccountData(7);

    expect(stored()).toEqual([
      "omn.listening.rate::8::book-a",
      "omn.theme",
      "omnibus.listen.volume",
      "omnibus.view_prefs.last_library",
    ]);
  });

  it("does not take a reader 17 for reader 7", () => {
    localStorage.setItem("omn.listening.rate::17::book-a", "x");

    forgetAccountData(7);

    expect(stored()).toEqual(["omn.listening.rate::17::book-a"]);
  });

  it("does not throw when the browser blocks storage", () => {
    vi.spyOn(window, "localStorage", "get").mockImplementation(() => {
      throw new DOMException("blocked", "SecurityError");
    });

    expect(() => forgetAccountData(7)).not.toThrow();
  });
});
