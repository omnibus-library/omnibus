/** The six statuses a reader can have on a book. */
export type ReadStatus =
  | "unread"
  | "want_to_read"
  | "reading"
  | "rereading"
  | "finished"
  | "dnf";

/** The three-value status older clients know, which the server keeps beside the full one. */
export type LegacyReadStatus = "unread" | "reading" | "finished";

/** The legacy status a full one reads as: Want to read is unread, Rereading and DNF are reading. */
export function legacyStatus(status: ReadStatus): LegacyReadStatus {
  switch (status) {
    case "unread":
    case "want_to_read":
      return "unread";
    case "reading":
    case "rereading":
    case "dnf":
      return "reading";
    case "finished":
      return "finished";
  }
}

/** The six statuses in the order the book page's menu lists them, with their shown labels. */
export const STATUS_MENU: [ReadStatus, string][] = [
  ["unread", "Unread"],
  ["want_to_read", "Want to read"],
  ["reading", "Reading"],
  ["rereading", "Rereading"],
  ["finished", "Finished"],
  ["dnf", "DNF"],
];

/** One book's read status, as `GET /api/read-status/{uuid}` reports it. */
export type ReadStatusRecord = {
  book_uuid: string;
  status: LegacyReadStatus;
  reading_status?: ReadStatus;
  read_count?: number;
  has_finished_read?: boolean;
};

/** One of the reader's reads of a book, as `GET /api/read-status/{uuid}/reads` lists it. */
export type ReadingAttempt = {
  id: number;
  number: number;
  started_at: number | null;
  ended_at: number | null;
  outcome: "open" | "finished" | "dnf";
  furthest_percent: number | null;
  seconds: number;
};
