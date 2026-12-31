import { afterEach, describe, expect, it, vi } from "vitest";
import {
  ago,
  bookCount,
  capitalize,
  durationLabel,
  facetQuery,
  fileSize,
  fixed,
  formatDateShort,
  formatHm,
  formatInstantShort,
  formatLongDate,
  formatShortDate,
  formatUtcDay,
  formatUtcTimestamp,
  formatYear,
  initialOf,
  initialsFor,
  noneIfBlank,
  plateAuthor,
  recency,
  singleFacetValue,
  spacedDuration,
  summaryIsSparse,
  versionLabel,
  wishlistSource,
} from "./format";

describe("plateAuthor", () => {
  it.each([
    [["Ada Lovelace"], "LOVELACE"],
    [["Lovelace, Ada"], "LOVELACE"],
    [[], ""],
  ])("reads %j as %s", (authors, label) => {
    expect(plateAuthor(authors)).toBe(label);
  });
});

describe("wishlistSource", () => {
  it.each([
    ["scan", "a scan"],
    ["detail", "this page"],
    ["manual", "an ISBN you entered"],
    ["search", "a title search"],
  ] as const)("names a wishlist entry added from a %s", (source, phrase) => {
    expect(wishlistSource(source)).toBe(phrase);
  });
});

describe("fileSize", () => {
  it.each([
    [0, null],
    [-5, null],
    [512, "512 B"],
    [1_500, "1.5 KB"],
    [3_100_000, "3.1 MB"],
    [2_400_000_000, "2.4 GB"],
  ])("sizes %i bytes as %s", (bytes, label) => {
    expect(fileSize(bytes)).toBe(label);
  });
});

describe("initialsFor", () => {
  it("returns the first two letters of a single name", () => {
    expect(initialsFor("ada")).toBe("AD");
  });

  it("returns the first letter of each of the first two names", () => {
    expect(initialsFor("Ada King Lovelace")).toBe("AK");
  });

  it.each([
    ["dots", "ada.lovelace"],
    ["underscores", "ada_lovelace"],
    ["hyphens", "ada-lovelace"],
  ])("splits names on %s", (_separator, name) => {
    expect(initialsFor(name)).toBe("AL");
  });

  it("returns a question mark for an empty name", () => {
    expect(initialsFor("  ")).toBe("?");
  });

  it("keeps an emoji whole", () => {
    expect(initialsFor("😀 Bob")).toBe("😀B");
  });
});

describe("initialOf", () => {
  it("returns the first character uppercased", () => {
    expect(initialOf("dune")).toBe("D");
  });

  it("keeps an emoji whole", () => {
    expect(initialOf("😀 Bob")).toBe("😀");
  });

  it("returns a question mark for an empty name", () => {
    expect(initialOf("")).toBe("?");
  });
});

describe("facetQuery", () => {
  it("leaves a single word bare", () => {
    expect(facetQuery("tag", " fantasy ")).toBe("tag:fantasy");
  });

  it("quotes a multi-word name", () => {
    expect(facetQuery("genre", "Dark academia")).toBe('genre:"Dark academia"');
  });

  it("doubles an embedded quote", () => {
    expect(facetQuery("tag", 'say"what')).toBe('tag:"say""what"');
  });
});

describe("singleFacetValue", () => {
  it("reads the name back from a quoted facet", () => {
    expect(singleFacetValue('tag:"Say ""hi"""')).toBe('Say "hi"');
  });

  it.each([
    ["free text", "dune messiah"],
    ["a facet followed by more text", 'tag:"Sci-fi" dune'],
  ])("returns null for %s", (_case, query) => {
    expect(singleFacetValue(query)).toBeNull();
  });
});

describe("versionLabel", () => {
  it.each([
    ["0.8.9", "v0.8.9"],
    ["v0.8.9", "v0.8.9"],
    ["vv0.8.9", "v0.8.9"],
    [" v0.8.9 ", "v0.8.9"],
    ["dev", "dev"],
    ["v", "dev"],
    ["  ", "dev"],
  ])("labels %j as %s", (raw, label) => {
    expect(versionLabel(raw)).toBe(label);
  });
});

describe("bookCount", () => {
  it.each([
    [0, "0 books"],
    [1, "1 book"],
    [2, "2 books"],
  ])("counts %i as %s", (n, words) => {
    expect(bookCount(n)).toBe(words);
  });
});

describe("formatYear", () => {
  it("returns the year of a full date", () => {
    expect(formatYear("2021-03-01T00:00:00+00:00")).toBe("2021");
  });

  it("returns null for calibre's 0101 placeholder", () => {
    expect(formatYear("0101")).toBeNull();
  });
});

describe("formatDateShort", () => {
  it.each([
    ["a full date", "2021-03-01", "Mar 1st, 2021"],
    ["an ISO timestamp", "2026-07-31T00:01:35Z", "Jul 31st, 2026"],
    ["the 11th to 13th", "2026-08-12", "Aug 12th, 2026"],
    ["a 2nd and a 23rd", "2026-08-22", "Aug 22nd, 2026"],
    ["a month alone", "2026-08", "Aug 2026"],
    ["a year alone", "2026", "2026"],
    ["a month out of range", "2026-13-05", "2026"],
    ["a day out of range", "2026-08-40", "Aug 2026"],
    ["a 1st, a 3rd and an 11th", "2026-08-11", "Aug 11th, 2026"],
    ["a 3rd", "2026-08-03", "Aug 3rd, 2026"],
    ["a 13th", "2026-08-13", "Aug 13th, 2026"],
    ["a day past the month's end", "2016-05-32", "May 2016"],
    ["an offset timestamp", "2016-05-02T21:00:00+00:00", "May 2nd, 2016"],
    ["a SQLite datetime", "2024-01-02 03:04:05", "Jan 2nd, 2024"],
    ["the earliest real year", "0102-01-01", "Jan 1st, 102"],
  ])("reads %s", (_condition, raw, shown) => {
    expect(formatDateShort(raw)).toBe(shown);
  });

  it.each([
    ["calibre's placeholder", "0101-01-01T00:00:00+00:00"],
    ["text", "unknown"],
    ["nothing", ""],
    ["year one", "0001-01-01"],
  ])("returns null for %s", (_condition, raw) => {
    expect(formatDateShort(raw)).toBeNull();
  });
});

describe("formatInstantShort", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
  });

  it("cuts an instant on the browser's local day by default", () => {
    vi.stubEnv("TZ", "America/Detroit");

    expect(formatInstantShort("2026-09-08T03:36:00Z")).toBe("Sep 7th, 2026");
    expect(formatInstantShort("2026-09-08 03:36:00")).toBe("Sep 7th, 2026");
  });

  it("puts an instant on the calendar of the zone asked for", () => {
    expect(formatInstantShort("2026-09-08T03:36:00Z", "UTC")).toBe(
      "Sep 8th, 2026",
    );
    expect(formatInstantShort("2026-09-08T03:36:00Z", "America/Detroit")).toBe(
      "Sep 7th, 2026",
    );
  });

  it("reads the SQLite datetime shape as UTC", () => {
    expect(formatInstantShort("2024-01-02 03:04:05", "UTC")).toBe(
      "Jan 2nd, 2024",
    );
  });

  it("leaves a bare calendar date unshifted", () => {
    expect(formatInstantShort("2021-03-01", "Pacific/Kiritimati")).toBe(
      "Mar 1st, 2021",
    );
  });
});

describe("ago", () => {
  it.each([
    [30, "just now"],
    [60, "1 minute ago"],
    [59 * 60, "59 minutes ago"],
    [3 * 3600, "3 hours ago"],
    [86_400, "1 day ago"],
    [-5, "just now"],
  ])("reads %i seconds as %s", (secs, phrase) => {
    expect(ago(1_000_000 + secs, 1_000_000)).toBe(phrase);
  });
});

describe("recency", () => {
  it.each([
    [89, "just now"],
    [90, "1m ago"],
    [7200, "2h ago"],
    [86_400, "yesterday"],
    [172_800, "2d ago"],
  ])("reads %i seconds as %s", (secs, phrase) => {
    expect(recency(1_000_000 + secs, 1_000_000)).toBe(phrase);
  });
});

describe("formatHm", () => {
  it.each([
    [0, "0m"],
    [2459, "40m"],
    [3600, "1h 00m"],
    [23_460, "6h 31m"],
    [-5, "0m"],
  ])("reads %i seconds as %s", (secs, label) => {
    expect(formatHm(secs)).toBe(label);
  });
});

describe("durationLabel", () => {
  it.each([
    [0, "0m"],
    [2460, "41m"],
    [7200, "2h"],
    [7500, "2h 5m"],
    [-1, "0m"],
  ])("reads %i seconds as %s", (secs, label) => {
    expect(durationLabel(secs)).toBe(label);
  });
});

describe("spacedDuration", () => {
  it.each([
    [0, "0 m"],
    [59, "0 m"],
    [2460, "41 m"],
    [7200, "2 h"],
    [21_420, "5 h 57 m"],
    [-1, "0 m"],
  ])("reads %i seconds as %s", (secs, label) => {
    expect(spacedDuration(secs)).toBe(label);
  });
});

describe("formatLongDate", () => {
  it("puts a unix time on the calendar day of the zone asked for", () => {
    expect(formatLongDate(1_786_586_400, "UTC")).toBe("August 13, 2026");
    expect(formatLongDate(1_786_586_400, "America/Detroit")).toBe(
      "August 12, 2026",
    );
  });
});

describe("summaryIsSparse", () => {
  it("counts the words outside the tags against the 10-word minimum", () => {
    const words = (n: number) => `<p>${"word ".repeat(n)}</p>`;

    expect(summaryIsSparse(words(9))).toBe(true);
    expect(summaryIsSparse(words(10))).toBe(false);
    expect(summaryIsSparse("")).toBe(true);
  });
});

describe("formatUtcTimestamp", () => {
  it.each([
    [1_700_000_000, "2023-11-14 22:13:20 UTC"],
    [0, "1970-01-01 00:00:00 UTC"],
    [-1, "1969-12-31 23:59:59 UTC"],
  ])("writes %i unix seconds as %s", (secs, text) => {
    expect(formatUtcTimestamp(secs)).toBe(text);
  });
});

describe("formatUtcDay", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
  });

  it.each([
    [1_700_000_000, "Nov 14, 2023"],
    [0, "Jan 1, 1970"],
    [1_704_067_200, "Jan 1, 2024"],
    [1_704_067_199, "Dec 31, 2023"],
    [-1, "Dec 31, 1969"],
  ])("writes %i unix seconds as %s", (secs, text) => {
    expect(formatUtcDay(secs)).toBe(text);
  });

  it("names the UTC day however far the runner's zone is ahead", () => {
    vi.stubEnv("TZ", "Pacific/Kiritimati");

    expect(formatUtcDay(1_704_067_199)).toBe("Dec 31, 2023");
  });
});

describe("capitalize", () => {
  it("upper-cases the first letter only", () => {
    expect(capitalize("library scan")).toBe("Library scan");
  });

  it("leaves an empty string empty", () => {
    expect(capitalize("")).toBe("");
  });
});

describe("noneIfBlank", () => {
  it("returns the text trimmed", () => {
    expect(noneIfBlank("  omnibus::backend ")).toBe("omnibus::backend");
  });

  it.each([
    ["empty", ""],
    ["only spaces", "   "],
  ])("reads %s as null", (_condition, value) => {
    expect(noneIfBlank(value)).toBeNull();
  });
});

describe("fixed", () => {
  // Each expectation is what `rustc` prints for `{:.N}` of the same value.
  it.each([
    [0.25, 1, "0.2"],
    [0.35, 1, "0.3"],
    [0.75, 1, "0.8"],
    [1.25, 1, "1.2"],
    [2.5, 0, "2"],
    [1.5, 0, "2"],
    [8.5, 0, "8"],
    [0.125, 2, "0.12"],
    [0.375, 2, "0.38"],
    [-2.5, 0, "-2"],
    [-1.5, 0, "-2"],
    [0.05, 1, "0.1"],
    [0.15, 1, "0.1"],
    [3, 1, "3.0"],
    [0.2500001, 1, "0.3"],
    [-0.2500001, 1, "-0.3"],
  ])("writes %d to %d places as %s", (value, digits, written) => {
    expect(fixed(value, digits)).toBe(written);
  });
});

describe("formatShortDate", () => {
  const now = new Date("2026-12-10T12:00:00Z");

  it("leaves the year off a day in the current year", () => {
    expect(formatShortDate(1_786_586_400, "UTC", now)).toBe("Aug 13");
  });

  it("adds the year to a day in another year", () => {
    expect(formatShortDate(1_760_875_200, "UTC", now)).toBe("Oct 19, 2025");
  });
});
