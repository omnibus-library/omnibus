import type {
  Club,
  ClubBook,
  ClubMember,
  MemberProgress,
  UserId,
} from "../../api";
import { MONTHS } from "../../format";
import {
  type Chapter,
  chapterSegments,
  lastIndexWhere,
  type Segment,
} from "../BookDetail/readout";

const DAY = 86_400;

/** A day as the club page names it: `today`, `yesterday`, `2 Dec`, or `2 Dec 2025` in another year; on the viewer's calendar. */
export function dayLabel(unixSecs: number, now: number): string {
  const [when, today] = [new Date(unixSecs * 1000), new Date(now * 1000)];
  const midnight = (d: Date) =>
    new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime() / 1000;
  const days = Math.round((midnight(today) - midnight(when)) / DAY);
  if (days === 0) return "today";
  if (days === 1) return "yesterday";
  const date = `${when.getDate()} ${MONTHS[when.getMonth()]}`;
  return when.getFullYear() === today.getFullYear()
    ? date
    : `${date} ${when.getFullYear()}`;
}

/** A month as About names when a club started: `January 2025`. */
export const monthYear = (unixSecs: number) =>
  new Date(unixSecs * 1000).toLocaleDateString("en-US", {
    month: "long",
    year: "numeric",
  });

/** The 1-based chapter a whole-book percent falls in, or null without a chapter table. */
export function chapterAt(
  chapters: readonly Chapter[] | null,
  percent: number,
): number | null {
  if (!chapters || chapters.length < 2) return null;
  const starts = chapters.map((c, i) => (i === 0 ? 0 : c.percent));
  return lastIndexWhere(starts, (s) => s <= percent) + 1;
}

/** One member's lane: who, where they are, and the bar to draw. */
export type Lane = {
  member: ClubMember;
  you: boolean;
  /** `Finished`, `62%` or `Not tracked`. */
  status: string;
  /** The line under the bar: `Ch. 5 · last read today`; null when nothing is known. */
  detail: string | null;
  /** The bar, empty while their place isn't known. */
  segments: Segment[];
  state: MemberProgress["state"];
};

/** The line under a member's bar, from where they are and when they last read. */
function laneDetail(
  progress: MemberProgress | undefined,
  chapters: readonly Chapter[] | null,
  now: number,
): string | null {
  if (!progress || progress.lastReadAt === null) return null;
  const last = dayLabel(progress.lastReadAt, now);
  const chapter =
    progress.state === "reading" && progress.percent !== null
      ? chapterAt(chapters, progress.percent)
      : null;
  return chapter ? `Ch. ${chapter} · last read ${last}` : `Last read ${last}`;
}

/** A lane per member in the order the server lists them, owner first, each with their bar cut by the book's chapters. */
export function lanes(
  club: Pick<Club, "members" | "progress">,
  chapters: readonly Chapter[] | null,
  me: UserId,
  now: number,
): Lane[] {
  const ahead = chapterSegments(chapters, 0).map((s) => ({
    ...s,
    state: "ahead" as const,
    fill: 0,
  }));
  return club.members.map((member) => {
    const progress = club.progress.find((p) => p.userId === member.id);
    const state = progress?.state ?? "not_tracked";
    const percent =
      state === "finished"
        ? 100
        : state === "reading"
          ? progress?.percent
          : null;
    return {
      member,
      you: member.id === me,
      state,
      status:
        state === "finished"
          ? "Finished"
          : percent != null
            ? `${percent}%`
            : "Not tracked",
      detail: laneDetail(progress, chapters, now),
      segments: percent == null ? ahead : chapterSegments(chapters, percent),
    };
  });
}

const COUNTS = [
  "No",
  "One",
  "Two",
  "Three",
  "Four",
  "Five",
  "Six",
  "Seven",
  "Eight",
  "Nine",
];

/** What the Finish dialog says about who is still reading, or null when no one is. */
export function stillReadingLine(progress: readonly MemberProgress[]) {
  const n = progress.filter(
    (p) => p.state === "reading" && (p.percent ?? 0) < 100,
  ).length;
  if (n === 0) return null;
  const count = COUNTS[n] ?? String(n);
  return n === 1
    ? `${count} member is still reading.`
    : `${count} members are still reading.`;
}

/** When a book was read, `Oct – Nov`, or one month when it started and ended in it. */
export function spanLabel(book: Pick<ClubBook, "startedAt" | "finishedAt">) {
  const month = (secs: number) => MONTHS[new Date(secs * 1000).getMonth()];
  const start = month(book.startedAt);
  const end = book.finishedAt === null ? null : month(book.finishedAt);
  return end && end !== start ? `${start} – ${end}` : start;
}

/** Past books by the year they were finished, the latest year first, keeping the server's order inside each. */
export function pastByYear(
  books: readonly ClubBook[],
): { year: number; books: ClubBook[] }[] {
  const years = new Map<number, ClubBook[]>();
  for (const book of books) {
    const year = new Date(
      (book.finishedAt ?? book.startedAt) * 1000,
    ).getFullYear();
    years.set(year, [...(years.get(year) ?? []), book]);
  }
  return [...years]
    .sort(([a], [b]) => b - a)
    .map(([year, inYear]) => ({ year, books: inYear }));
}

/** `items` with the one at `from` moved to `to`; out-of-range moves change nothing. */
export function moveItem<T>(items: readonly T[], from: number, to: number) {
  if (from === to || from < 0 || to < 0) return [...items];
  if (from >= items.length || to >= items.length) return [...items];
  const next = [...items];
  const [moved] = next.splice(from, 1);
  if (moved !== undefined) next.splice(to, 0, moved);
  return next;
}

/** Whether you may withdraw an invitation: you sent it, or you hold the owner's powers. */
export const canCancel = (
  invitation: { invitedBy: UserId | null },
  me: UserId,
  manages: boolean,
) => manages || invitation.invitedBy === me;

/** The club page's tabs, in strip order. */
export const CLUB_TABS = ["overview", "notes", "books"] as const;
export type ClubTab = (typeof CLUB_TABS)[number];

/** The tab a club link's `?tab=` names: Overview for none, or for one the page doesn't have. */
export const clubTabOf = (value: string | null): ClubTab =>
  CLUB_TABS.find((tab) => tab === value) ?? "overview";
