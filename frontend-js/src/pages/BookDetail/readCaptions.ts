// The reading log's words: each read's caption on the rail, the name a screen reader gives its
// tab, and the head of the picked read's sessions. Pure, so the table tests pin them.
import type { Read } from "../../api";
import {
  count,
  formatLongDate,
  formatMediumDate,
  spacedDuration,
} from "../../format";

/** How a read ended, as its caption says it: `Reading now`, `Stopped at 34%`, `Finished`. */
export function outcomeLine(read: Pick<Read, "outcome" | "furthestPercent">) {
  switch (read.outcome) {
    case "open":
      return "Reading now";
    case "finished":
      return "Finished";
    case "dnf":
      return read.furthestPercent === null
        ? "Stopped"
        : `Stopped at ${read.furthestPercent}%`;
  }
}

/** The lines under a read's ribbon: its number, how it ended, its dates and its time. */
export function readCaption(read: Read) {
  return {
    title: `Read ${read.number}`,
    outcome: outcomeLine(read),
    start:
      read.startedAt === null ? "Unknown" : formatMediumDate(read.startedAt),
    // An open read has no end; a closed one with no known end still says so.
    end:
      read.outcome === "open"
        ? null
        : `to ${read.endedAt === null ? "Unknown" : formatMediumDate(read.endedAt)}`,
    time: spacedDuration(read.seconds),
  };
}

/** A length of time in words, `3 hours 5 minutes`, for a screen reader. */
export function spokenDuration(seconds: number): string {
  const mins = Math.floor(Math.max(0, seconds) / 60);
  const [h, m] = [Math.floor(mins / 60), mins % 60];
  if (h === 0) return count(m, "minute");
  return m === 0
    ? count(h, "hour")
    : `${count(h, "hour")} ${count(m, "minute")}`;
}

/** A read's tab name, the whole caption in words: `Read 2, stopped at 34%, June 9, 2025 to July 2, 2025, 3 hours 5 minutes`. */
export function readName(read: Read): string {
  const day = (at: number | null) =>
    at === null ? "unknown" : formatLongDate(at);
  const span =
    read.outcome === "open"
      ? `from ${day(read.startedAt)}`
      : `${read.startedAt === null ? "start unknown" : day(read.startedAt)} to ${day(read.endedAt)}`;
  const outcome = outcomeLine(read);
  return [
    `Read ${read.number}`,
    outcome.charAt(0).toLowerCase() + outcome.slice(1),
    span,
    spokenDuration(read.seconds),
  ].join(", ");
}

/** The head over a read's sessions, `Read 03 · 9 sessions`; the count is left out until it is known or when there are none. */
export function slipHead(number: number, sessions: number | null): string {
  const read = `Read ${String(number).padStart(2, "0")}`;
  return sessions
    ? `${read} · ${count(sessions, "session")}`
    : `${read} · Sessions`;
}
