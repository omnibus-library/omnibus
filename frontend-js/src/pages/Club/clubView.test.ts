import { describe, expect, it } from "vitest";
import { toClub, type UserId } from "../../api";
import {
  clubWire,
  clubWorld,
  day,
  PEOPLE,
  sundayReaders,
} from "../../testing/clubHandlers";
import type { Chapter } from "../BookDetail/readout";
import {
  canCancel,
  chapterAt,
  clubTabOf,
  dayLabel,
  lanes,
  monthYear,
  moveItem,
  pastByYear,
  spanLabel,
  stillReadingLine,
} from "./clubView";

const ADA = PEOPLE.ada as UserId;
const club = toClub(clubWire(clubWorld(), sundayReaders()));
const CHAPTERS: Chapter[] = [0, 15, 40, 70, 85].map((percent, i) => ({
  title: `Chapter ${i + 1}`,
  percent,
  spineIndex: i,
  anchorPath: null,
}));
const NOW = day(12, 8);

describe("dayLabel", () => {
  it("says today and yesterday, then the date, with the year only when it isn't this one", () => {
    expect(dayLabel(day(12, 8), NOW)).toBe("today");
    expect(dayLabel(day(12, 7), NOW)).toBe("yesterday");
    expect(dayLabel(day(12, 2), NOW)).toBe("2 Dec");
    expect(dayLabel(day(12, 2, 2025), NOW)).toBe("2 Dec 2025");
  });
});

describe("monthYear", () => {
  it("names the month and year", () => {
    expect(monthYear(day(1, 12, 2025))).toBe("January 2025");
  });
});

describe("chapterAt", () => {
  it("finds the chapter a percent falls in, and none without a table", () => {
    expect(chapterAt(CHAPTERS, 62)).toBe(3);
    expect(chapterAt(CHAPTERS, 70)).toBe(4);
    expect(chapterAt(CHAPTERS, 0)).toBe(1);
    expect(chapterAt(null, 62)).toBeNull();
    expect(chapterAt(CHAPTERS.slice(0, 1), 62)).toBeNull();
  });
});

describe("lanes", () => {
  it("gives each member their status, chapter and last read, owner first", () => {
    const result = lanes(club, CHAPTERS, ADA, NOW);
    expect(
      result.map(({ member, you, status, detail }) => [
        member.name,
        you,
        status,
        detail,
      ]),
    ).toEqual([
      ["Ada Lovelace", true, "62%", "Ch. 3 · last read today"],
      ["Maya", false, "Finished", "Last read 1 Dec"],
      ["Ines", false, "38%", "Ch. 2 · last read 2 Dec"],
      ["Sam", false, "Not tracked", null],
      ["Theo", false, "Not tracked", null],
    ]);
  });

  it("cuts a bar by chapter, filled to the member's place, and leaves an untracked one empty", () => {
    const [ada, maya, , sam] = lanes(club, CHAPTERS, ADA, NOW);
    expect(ada?.segments.map((s) => s.state)).toEqual([
      "done",
      "done",
      "current",
      "ahead",
      "ahead",
    ]);
    expect(maya?.segments.every((s) => s.state === "done")).toBe(true);
    expect(sam?.segments.every((s) => s.state === "ahead")).toBe(true);
  });

  it("shows percent alone without a chapter table", () => {
    const [ada] = lanes(club, null, ADA, NOW);
    expect(ada?.detail).toBe("Last read today");
    expect(ada?.segments).toHaveLength(1);
  });
});

describe("stillReadingLine", () => {
  it("counts the members reading, in words, and says nothing when no one is", () => {
    expect(stillReadingLine(club.progress)).toBe(
      "Two members are still reading.",
    );
    expect(stillReadingLine(club.progress.slice(0, 1))).toBe(
      "One member is still reading.",
    );
    expect(stillReadingLine([])).toBeNull();
  });
});

describe("spanLabel", () => {
  it("names the start and finish months, or one month", () => {
    expect(spanLabel({ startedAt: day(10, 2), finishedAt: day(11, 10) })).toBe(
      "Oct – Nov",
    );
    expect(spanLabel({ startedAt: day(10, 2), finishedAt: day(10, 30) })).toBe(
      "Oct",
    );
  });
});

describe("pastByYear", () => {
  it("groups past books by the year they finished, latest year first", () => {
    expect(
      pastByYear(club.pastBooks).map(({ year, books }) => [
        year,
        books.map((b) => b.book.title),
      ]),
    ).toEqual([
      [2026, ["Dune", "Project Hail Mary"]],
      [2025, ["Wool"]],
    ]);
  });
});

describe("moveItem", () => {
  it("moves one item to a new place and ignores a move out of range", () => {
    expect(moveItem(["a", "b", "c", "d"], 3, 1)).toEqual(["a", "d", "b", "c"]);
    expect(moveItem(["a", "b"], 0, 5)).toEqual(["a", "b"]);
  });
});

describe("canCancel", () => {
  it("lets the inviter and a manager withdraw an invitation", () => {
    const sent = { invitedBy: ADA };
    expect(canCancel(sent, ADA, false)).toBe(true);
    expect(canCancel(sent, 9 as UserId, true)).toBe(true);
    expect(canCancel(sent, 9 as UserId, false)).toBe(false);
  });
});

describe("clubTabOf", () => {
  it("opens the tab the link names, and Overview for none or an unknown one", () => {
    expect(clubTabOf("books")).toBe("books");
    expect(clubTabOf("notes")).toBe("notes");
    expect(clubTabOf(null)).toBe("overview");
    expect(clubTabOf("reviews")).toBe("overview");
  });
});
