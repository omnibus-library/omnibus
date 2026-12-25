import type { OmnisyncSettings } from "../../api";
import { count } from "../../format";

/** How often the card asks again while the model downloads or a book is being matched. */
export const OMNISYNC_SETTINGS_POLL_MS = 2000;

/**
 * The card's poll: on while a map waits or runs, and while Omnisync is on with the model
 * downloading or not yet started (the install starts after the switch answers); off otherwise.
 */
export const omnisyncSettingsPollMs = (
  settings: OmnisyncSettings | undefined,
) => {
  if (!settings) return false;
  const installing =
    settings.enabled &&
    (settings.model.status === "downloading" ||
      settings.model.status === "missing");
  return installing || settings.running || settings.queued > 0
    ? OMNISYNC_SETTINGS_POLL_MS
    : false;
};

/** The words beside the switch: its state, or that it hasn't loaded. */
export function switchLabel(enabled: boolean | null): string {
  if (enabled === null) return "Omnisync";
  return enabled ? "Omnisync is on" : "Omnisync is off";
}

/** The note under the switch: what flipping it will do, or that it hasn't loaded. */
export function switchNote(
  enabled: boolean | null,
  model: OmnisyncSettings["model"]["status"] | undefined,
): string {
  if (enabled === null) return "Checking whether Omnisync is on…";
  if (enabled) {
    return "Turning it off stops and clears anything waiting. Books already matched stay matched.";
  }
  const asked =
    "Nothing is matched until you ask for it on a book’s Files tab.";
  // A model installed before it was last turned off is still on disk: nothing to download.
  return model === "installed"
    ? asked
    : `Turning it on downloads an 85 MB speech model. ${asked}`;
}

/**
 * What turning Omnisync off would drop, for the confirmation, or `null` when nothing
 * runs or waits and the switch may turn off in one click.
 */
export function turnOffLoss(
  settings: Pick<OmnisyncSettings, "running" | "queued"> | undefined,
): string | null {
  if (!settings) return null;
  const { running, queued } = settings;
  const waiting =
    queued > 0
      ? `${count(queued, "waiting book")} ${queued === 1 ? "is" : "are"} dropped`
      : null;
  if (!running && !waiting) return null;
  const lost = running
    ? `Matching ${running.title} stops${waiting ? `, and ${waiting}` : ""}.`
    : `${waiting}.`;
  return `${lost} Books already matched stay matched.`;
}

const percent = (share: number) => `${Math.floor(share * 100)}%`;

/** Where the speech model stands: one line, whether it is still working, and whether it failed. */
export function modelLine(model: OmnisyncSettings["model"]): {
  text: string;
  busy: boolean;
  error: boolean;
} {
  switch (model.status) {
    case "installed":
      return { text: "Ready", busy: false, error: false };
    case "downloading":
      return {
        text:
          model.progress == null
            ? "Downloading"
            : `Downloading · ${percent(model.progress)}`,
        busy: true,
        error: false,
      };
    case "failed":
      return {
        // The server's reason is already a whole sentence.
        text: model.error ?? "Couldn’t download the model.",
        busy: false,
        error: true,
      };
    case "missing":
      return { text: "Starting the download", busy: true, error: false };
    default: {
      const _exhaustive: never = model.status;
      return _exhaustive;
    }
  }
}

/** How many books wait their turn: "2 books". */
export const waitingLine = (queued: number) => count(queued, "book");

/** The running book's progress, "38%", or `null` before the matcher reports any. */
export const runningProgress = (running: OmnisyncSettings["running"]) =>
  running?.progress == null ? null : percent(running.progress);
