// A stateful fake of one reader's reads of one book, for stories: the status writes, the reads
// list, each read's sessions, deletes and position writes, with the server's status rules
// cut down to what the book page shows.
import { HttpResponse, http } from "msw";
import { legacyStatus, type ReadStatusValue } from "../api";
import type {
  ProgressUpdate,
  ReadingAttempt,
  ReadStatusRecord,
  SessionLogEntry,
} from "../api/generated/schemas";
import { nowSecs } from "../format";

type Outcome = ReadingAttempt["outcome"];

/** A read as the fake holds it: no number, which the list works out. */
export type FakeRead = Omit<ReadingAttempt, "number" | "origin"> & {
  sessions?: SessionLogEntry[];
};

/** A read of the book, finished in March 2024 unless told otherwise. */
export function aFakeRead(overrides: Partial<FakeRead> = {}): FakeRead {
  return {
    id: 1,
    started_at: 1_709_420_000,
    ended_at: 1_713_400_000,
    outcome: "finished",
    furthest_percent: 100,
    seconds: 3600,
    ...overrides,
  };
}

/** One sitting in a read, a reading session of 18 minutes unless told otherwise. */
export function aFakeSitting(
  started_at: number,
  overrides: Partial<SessionLogEntry> = {},
): SessionLogEntry {
  return {
    book_uuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
    title: "Red Rising",
    started_at,
    ended_at: started_at + 1080,
    seconds: 1080,
    format: "reading",
    ...overrides,
  };
}

const placed = (r: FakeRead) => r.started_at ?? r.ended_at ?? 0;

/** The status the reads and the last choice work out to, as the server's rules order them. */
function derive(
  reads: FakeRead[],
  chosen: { status: ReadStatusValue; at: number } | null,
): ReadStatusValue {
  const finished = reads.some((r) => r.outcome === "finished");
  if (reads.some((r) => r.outcome === "open")) {
    return finished ? "rereading" : "reading";
  }
  const latest = [...reads]
    .sort((a, b) => (a.ended_at ?? 0) - (b.ended_at ?? 0) || a.id - b.id)
    .at(-1);
  if (
    chosen &&
    (!latest || latest.ended_at == null || chosen.at >= latest.ended_at)
  ) {
    return chosen.status;
  }
  return latest ? (latest.outcome as ReadStatusValue) : "unread";
}

/**
 * The fake's handlers and what it was sent: `writes` are the statuses chosen, `positions` the
 * position bodies, `deletes` the read ids. `failDelete` refuses every delete.
 */
export function readsFake(
  uuid: string,
  initial: FakeRead[] = [],
  options: { chosen?: ReadStatusValue; failDelete?: boolean } = {},
) {
  let reads = [...initial];
  let chosen = options.chosen
    ? { status: options.chosen, at: nowSecs() }
    : null;
  let nextId = Math.max(0, ...reads.map((r) => r.id)) + 1;
  const writes: ReadStatusValue[] = [];
  const positions: ProgressUpdate[] = [];
  const deletes: number[] = [];

  const open = () => reads.find((r) => r.outcome === "open");
  const latestClosed = () =>
    [...reads]
      .filter((r) => r.outcome !== "open")
      .sort((a, b) => (a.ended_at ?? 0) - (b.ended_at ?? 0))
      .at(-1);

  const record = (): ReadStatusRecord | null => {
    if (reads.length === 0 && !chosen) return null;
    const status = derive(reads, chosen);
    const ended = (outcome: Outcome) =>
      latestClosed()?.outcome === outcome
        ? (latestClosed()?.ended_at ?? null)
        : null;
    return {
      book_uuid: uuid,
      status: legacyStatus(status),
      reading_status: status,
      updated_at: nowSecs(),
      finished_at: status === "finished" ? ended("finished") : null,
      stopped_at: status === "dnf" ? ended("dnf") : null,
      started_at:
        status === "reading" || status === "rereading"
          ? (open()?.started_at ?? null)
          : null,
      read_count: reads.length,
      has_finished_read: reads.some((r) => r.outcome === "finished"),
    };
  };

  const close = (outcome: Outcome) => {
    const now = nowSecs();
    const current = open();
    if (current) {
      reads = reads.map((r) =>
        r === current ? { ...r, outcome, ended_at: now } : r,
      );
    } else if (latestClosed()?.outcome !== outcome) {
      reads.push(
        aFakeRead({
          id: nextId++,
          started_at: null,
          ended_at: now,
          outcome,
          furthest_percent: null,
          seconds: 0,
        }),
      );
    }
  };

  const choose = (status: ReadStatusValue) => {
    writes.push(status);
    const now = nowSecs();
    if (status === "reading" || status === "rereading") {
      if (!open()) {
        reads.push(
          aFakeRead({
            id: nextId++,
            started_at: now,
            ended_at: null,
            outcome: "open",
            furthest_percent: null,
            seconds: 0,
          }),
        );
      }
    } else if (status === "finished" || status === "dnf") {
      close(status);
      if (chosen && derive(reads, chosen) === chosen.status) chosen = null;
    } else {
      const current = open();
      // A read with nothing in it goes; one with reading closes as DNF.
      if (current && current.seconds === 0) {
        reads = reads.filter((r) => r !== current);
      } else if (current) {
        close("dnf");
      }
      chosen = { status, at: now };
    }
  };

  const listed = () =>
    [...reads]
      .sort((a, b) => placed(a) - placed(b) || a.id - b.id)
      .map(({ sessions: _sessions, ...r }, i) => ({
        ...r,
        number: i + 1,
        origin: "web" as const,
      }))
      .reverse();

  const handlers = [
    http.get("/api/read-status/:uuid", () => HttpResponse.json(record())),
    http.put("/api/read-status", async ({ request }) => {
      const body = (await request.json()) as {
        reading_status?: ReadStatusValue;
        status?: ReadStatusValue;
      };
      choose(body.reading_status ?? body.status ?? "unread");
      return HttpResponse.json(record());
    }),
    http.get("/api/read-status/:uuid/reads", () => HttpResponse.json(listed())),
    http.get("/api/reads/:id/sessions", ({ params }) => {
      const read = reads.find((r) => r.id === Number(params.id));
      return read
        ? HttpResponse.json(read.sessions ?? [])
        : new HttpResponse("not found", { status: 404 });
    }),
    http.delete("/api/reads/:id", ({ params }) => {
      if (options.failDelete) {
        return new HttpResponse("failed with 500", { status: 500 });
      }
      deletes.push(Number(params.id));
      reads = reads.filter((r) => r.id !== Number(params.id));
      return new HttpResponse(null, { status: 204 });
    }),
    http.post("/api/progress", async ({ request }) => {
      const body = (await request.json()) as ProgressUpdate;
      positions.push(body);
      return HttpResponse.json(body);
    }),
  ];
  return { handlers, writes, positions, deletes };
}
