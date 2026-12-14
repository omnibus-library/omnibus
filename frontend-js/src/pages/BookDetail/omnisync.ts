import type {
  OmnisyncAudioChoice,
  OmnisyncAudioSource,
  OmnisyncPair,
  OmnisyncStatus,
} from "../../api";
import { spacedDuration } from "../../format";

/** One line of the Omnisync status; `warn` for a map that isn't in use. */
export type OmnisyncLine = { text: string; tone: "plain" | "warn" };

/** How often the status is asked for again while a map waits or runs. */
export const OMNISYNC_POLL_MS = 2000;

/** The status poll: on while a generation waits or runs, off otherwise. */
export const omnisyncPollMs = (status: OmnisyncStatus | undefined) =>
  status?.request?.state === "queued" || status?.request?.state === "running"
    ? OMNISYNC_POLL_MS
    : false;

/** "Book.epub with all files" or "Book.epub with Part 1.m4b": the pair a map covers. */
export function pairLabel(pair: OmnisyncPair): string {
  const audio =
    "all" in pair.audio ? "all files" : (pair.audio_label ?? "one file");
  return `${pair.ebook_label} with ${audio}`;
}

/** A share as a whole percent, floored as the server floors it: the nudge keeps 0.29 from reading 28. */
const percent = (share: number) => Math.floor(share * 100 + 1e-9);

/** Why a run failed, in the server's words, or from the share it matched. */
function failureReason(request: NonNullable<OmnisyncStatus["request"]>) {
  if (request.reason) return request.reason;
  if (request.coverage != null)
    return `only ${percent(request.coverage)}% of the text lined up`;
  return null;
}

/** How a map in use lines up: word by word, or abridged with the share of the text it matched. */
function matchedLead(map: NonNullable<OmnisyncStatus["map"]>) {
  return map.abridged
    ? `Matched, abridged · ${percent(map.coverage)}% of the text`
    : "Matched word by word";
}

const withReason = (lead: string, reason: string | null) =>
  reason ? `${lead} · ${reason}` : lead;

/** The line for a generation waiting or running, or `null` for anything else. */
function workLine(request: OmnisyncStatus["request"]): OmnisyncLine | null {
  if (request?.state === "running") {
    const done = request.progress;
    return {
      text: done == null ? "Matching" : `Matching · ${percent(done)}%`,
      tone: "plain",
    };
  }
  if (request?.state === "queued") {
    const ahead = request.queue_position ?? 0;
    return {
      text: `Waiting to match · ${ahead === 0 ? "next up" : `${ahead} ahead`}`,
      tone: "plain",
    };
  }
  return null;
}

/**
 * The sync row's word-match lines, headline first. A map in use is named beside a run that
 * would replace it, and a failed regeneration beside the map it left in place. A book never
 * matched says nothing, except to an admin who could match it now.
 */
export function omnisyncLines(
  status: OmnisyncStatus,
  viewerIsAdmin: boolean,
): OmnisyncLine[] {
  const { map, request } = status;
  const inUse =
    map && !map.stale
      ? {
          text: `${matchedLead(map)} · ${pairLabel(map.pair)}`,
          tone: "plain" as const,
        }
      : null;
  switch (status.state) {
    case "running":
    case "queued": {
      const work = workLine(request);
      return [work, inUse].filter((line) => line !== null);
    }
    case "ready": {
      const failed =
        request?.state === "failed"
          ? {
              text: withReason("Couldn’t regenerate", failureReason(request)),
              tone: "warn" as const,
            }
          : null;
      return [inUse, failed].filter((line) => line !== null);
    }
    case "failed":
      return [
        {
          text: withReason(
            "Couldn’t match",
            request ? failureReason(request) : null,
          ),
          tone: "warn",
        },
      ];
    case "stale":
      return [
        {
          text: map
            ? `Out of date · a file changed after ${pairLabel(map.pair)} was matched`
            : "Out of date",
          tone: "warn",
        },
      ];
    case "unsupported_language":
      return [
        {
          text: "Language not supported yet · English only for now",
          tone: "plain",
        },
      ];
    case "none":
      return viewerIsAdmin && status.can_generate
        ? [{ text: "Not matched word by word yet.", tone: "plain" }]
        : [];
    default: {
      const _exhaustive: never = status.state;
      return _exhaustive;
    }
  }
}

/** How far a running generation is, from 0 to 1, or `null` when none is running or it hasn't said. */
export const runningShare = (status: OmnisyncStatus | undefined) =>
  status?.request?.state === "running"
    ? (status.request.progress ?? null)
    : null;

/**
 * Which admin controls the Omnisync line offers, all of them only while Omnisync is on.
 * While a generation waits or runs there is only Cancel, which leaves a finished map in
 * place. Otherwise Generate, or Regenerate with Remove once a map exists.
 */
export function omnisyncControls(
  status: OmnisyncStatus | undefined,
  viewerIsAdmin: boolean,
): {
  generate: "generate" | "regenerate" | null;
  cancel: boolean;
  remove: boolean;
} {
  const none = { generate: null, cancel: false, remove: false } as const;
  // `can_generate` is the server saying Omnisync is on, its model installed, and the book fit to match.
  if (!viewerIsAdmin || !status?.can_generate) return none;
  const working =
    status.request?.state === "queued" || status.request?.state === "running";
  if (working) return { ...none, cancel: true };
  const hasMap = Boolean(status.map);
  return {
    generate: hasMap ? "regenerate" : "generate",
    cancel: false,
    remove: hasMap,
  };
}

/** A stable key for an audio source, for a radio's value and comparing picks. */
export const sourceKey = (source: OmnisyncAudioSource) =>
  "all" in source ? "all" : `file:${source.file}`;

/** An audio choice's name: "All files, played in order" or the file's own. */
export const audioChoiceName = (choice: OmnisyncAudioChoice) =>
  "all" in choice.source
    ? "All files, played in order"
    : (choice.label ?? "Audio file");

/** An audio choice's size: "3 files · 11 h 2 m" or "4 h". */
export function audioChoiceMeta(choice: OmnisyncAudioChoice): string {
  const duration = spacedDuration(choice.duration_seconds);
  return "all" in choice.source
    ? `${choice.file_count} files · ${duration}`
    : duration;
}

/** What a generation costs, said before the admin confirms. */
export const COST_LINE =
  "Matching can take an hour or more on a small server. One book is matched at a time.";
