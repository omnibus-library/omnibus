import { HttpResponse, http } from "msw";
import {
  type OmnisyncGenerateRequest,
  OmnisyncGenerateRequest as OmnisyncGenerateRequestSchema,
  type OmnisyncPair,
  type OmnisyncPairChoices,
  type OmnisyncSettings,
  OmnisyncSettingsUpdate,
  type OmnisyncStatus,
} from "../api/generated/schemas";

// MSW fakes of the Omnisync routes, in the shape the server sends them. A generate,
// cancel, remove, switch or retry a story makes shows in the next read, and lands in `writes`.

const NOW = Math.floor(Date.now() / 1000);

/** A map's pair: the EPUB with all three audio files unless told otherwise. */
export function aWireOmnisyncPair(
  overrides: Partial<OmnisyncPair> = {},
): OmnisyncPair {
  return {
    ebook_file_id: 11,
    ebook_label: "Book.epub",
    audio: { all: true },
    audio_label: null,
    audio_file_count: 3,
    ...overrides,
  };
}

/** A book never matched, which an admin could match now. */
export function aWireOmnisyncStatus(
  overrides: Partial<OmnisyncStatus> = {},
): OmnisyncStatus {
  return {
    state: "none",
    map: null,
    request: null,
    can_generate: true,
    ...overrides,
  };
}

/** A book whose map is in use, for the pair in `pair`. */
export function aWireReadyStatus(
  pair: OmnisyncPair = aWireOmnisyncPair(),
): OmnisyncStatus {
  return aWireOmnisyncStatus({
    state: "ready",
    map: {
      pair,
      coverage: 0.97,
      audio_coverage: 0.99,
      abridged: false,
      model_id: "conformer-ctc-small-v1",
      stale: false,
      finished_at: NOW - 3600,
    },
  });
}

/** A book whose map is in use but abridged: 64% of its text matched. */
export function aWireAbridgedStatus(
  pair: OmnisyncPair = aWireOmnisyncPair(),
): OmnisyncStatus {
  const ready = aWireReadyStatus(pair);
  return {
    ...ready,
    map: ready.map && { ...ready.map, coverage: 0.64, abridged: true },
  };
}

/** A request for `pair` in `state`, as the status carries it. */
export function aWireOmnisyncRequest(
  state: "queued" | "running" | "failed",
  overrides: Partial<NonNullable<OmnisyncStatus["request"]>> = {},
): NonNullable<OmnisyncStatus["request"]> {
  return {
    pair: aWireOmnisyncPair(),
    state,
    progress: null,
    queue_position: null,
    reason: null,
    coverage: null,
    requested_at: NOW - 60,
    ...overrides,
  };
}

/** The generate dialog's choices: two EPUBs, all files, and three single files. */
export function aWireOmnisyncChoices(
  overrides: Partial<OmnisyncPairChoices> = {},
): OmnisyncPairChoices {
  const file = (id: number, label: string, seconds: number) => ({
    source: { file: id },
    label,
    file_count: 1,
    duration_seconds: seconds,
  });
  return {
    ebooks: [
      { book_file_id: 11, label: "Book.epub", size_bytes: 312_000 },
      { book_file_id: 12, label: "Book (2nd ed).epub", size_bytes: 340_000 },
    ],
    audio: [
      {
        source: { all: true },
        label: null,
        file_count: 3,
        duration_seconds: 39_720,
      },
      file(21, "Part 1.m4b", 14_400),
      file(22, "Part 2.m4b", 12_660),
      file(23, "Part 3.m4b", 12_660),
    ],
    current: null,
    ...overrides,
  };
}

/** The admin view: on, the model installed, nothing running or waiting. */
export function aWireOmnisyncSettings(
  overrides: Partial<OmnisyncSettings> = {},
): OmnisyncSettings {
  return {
    enabled: true,
    model: {
      id: "conformer-ctc-small-v1",
      status: "installed",
      progress: null,
      error: null,
      attribution:
        "Speech model: NVIDIA NeMo stt_en_conformer_ctc_small, licensed CC BY 4.0.",
    },
    running: null,
    queued: 0,
    ...overrides,
  };
}

export type OmnisyncWrite =
  | { kind: "generate"; body: OmnisyncGenerateRequest }
  | { kind: "cancel" }
  | { kind: "remove" };

/**
 * A book's status, its choices, generate, cancel and remove. A generate queues the pair it
 * names (first in line), a cancel drops the request and keeps the map, and a remove clears
 * both; each lands in `writes`.
 */
export function omnisyncHandlers(
  initial: OmnisyncStatus,
  {
    choices = aWireOmnisyncChoices(),
    writes = [],
  }: { choices?: OmnisyncPairChoices; writes?: OmnisyncWrite[] } = {},
) {
  let status = initial;
  const labelOf = (id: number) =>
    choices.ebooks.find((e) => e.book_file_id === id)?.label ?? "Book.epub";
  return [
    http.get("/api/books/:uuid/omnisync", () => HttpResponse.json(status)),
    http.get("/api/books/:uuid/omnisync/choices", () =>
      HttpResponse.json(choices),
    ),
    http.post("/api/books/:uuid/omnisync", async ({ request }) => {
      const body = OmnisyncGenerateRequestSchema.parse(await request.json());
      writes.push({ kind: "generate", body });
      const audio = choices.audio.find(
        (a) => JSON.stringify(a.source) === JSON.stringify(body.audio),
      );
      status = {
        ...status,
        state: "queued",
        request: aWireOmnisyncRequest("queued", {
          queue_position: 0,
          pair: aWireOmnisyncPair({
            ebook_file_id: body.ebook_file_id,
            ebook_label: labelOf(body.ebook_file_id),
            audio: body.audio,
            audio_label: audio?.label ?? null,
            audio_file_count: audio?.file_count ?? 1,
          }),
        }),
      };
      return HttpResponse.json(status, { status: 202 });
    }),
    http.delete("/api/books/:uuid/omnisync/request", () => {
      writes.push({ kind: "cancel" });
      status = {
        ...status,
        state: status.map ? (status.map.stale ? "stale" : "ready") : "none",
        request: null,
      };
      return new HttpResponse(null, { status: 204 });
    }),
    http.delete("/api/books/:uuid/omnisync", () => {
      writes.push({ kind: "remove" });
      status = { ...status, state: "none", map: null, request: null };
      return new HttpResponse(null, { status: 204 });
    }),
  ];
}

/**
 * `GET`/`PUT /api/admin/omnisync` and the model retry. A switch lands in `saved`; off drops
 * the queue, as on the server. A retry counts in `retries` and sets the model downloading.
 */
export function omnisyncSettingsHandlers(
  initial: OmnisyncSettings = aWireOmnisyncSettings(),
  saved: boolean[] = [],
  retries: number[] = [],
) {
  let settings = initial;
  return [
    http.get("/api/admin/omnisync", () => HttpResponse.json(settings)),
    http.put("/api/admin/omnisync", async ({ request }) => {
      const { enabled } = OmnisyncSettingsUpdate.parse(await request.json());
      saved.push(enabled);
      settings = enabled
        ? { ...settings, enabled }
        : { ...settings, enabled, running: null, queued: 0 };
      return HttpResponse.json(settings);
    }),
    http.post("/api/admin/omnisync/model/retry", () => {
      retries.push(retries.length + 1);
      settings = {
        ...settings,
        model: {
          ...settings.model,
          status: "downloading",
          progress: 0,
          error: null,
        },
      };
      return HttpResponse.json(settings);
    }),
  ];
}
