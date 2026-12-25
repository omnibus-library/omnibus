import { describe, expect, it } from "vitest";
import {
  aWireAbridgedStatus,
  aWireOmnisyncChoices,
  aWireOmnisyncPair,
  aWireOmnisyncRequest,
  aWireOmnisyncStatus,
  aWireReadyStatus,
} from "../../testing/omnisyncHandlers";
import {
  audioChoiceMeta,
  audioChoiceName,
  OMNISYNC_POLL_MS,
  omnisyncControls,
  omnisyncLines,
  omnisyncPollMs,
  pairLabel,
  runningShare,
} from "./omnisync";

const ONE_FILE = aWireOmnisyncPair({
  audio: { file: 21 },
  audio_label: "Part 1.m4b",
  audio_file_count: 1,
});

const texts = (status: Parameters<typeof omnisyncLines>[0], admin = false) =>
  omnisyncLines(status, admin).map((line) => line.text);

describe("omnisyncLines", () => {
  it("names the mapped pair with all files when the map is ready", () => {
    expect(texts(aWireReadyStatus())).toEqual([
      "Matched word by word · Book.epub with all files",
    ]);
  });

  it("names the single audio file a ready map covers", () => {
    expect(texts(aWireReadyStatus(ONE_FILE))).toEqual([
      "Matched word by word · Book.epub with Part 1.m4b",
    ]);
  });

  it("says an abridged map is abridged, with the share of the text and the pair", () => {
    expect(texts(aWireAbridgedStatus())).toEqual([
      "Matched, abridged · 64% of the text · Book.epub with all files",
    ]);
  });

  it("floors an abridged share as the server does, without losing a percent", () => {
    const status = aWireAbridgedStatus();
    const map = status.map && { ...status.map, coverage: 0.29 };
    expect(texts({ ...status, map })).toEqual([
      "Matched, abridged · 29% of the text · Book.epub with all files",
    ]);
  });

  it("says how many are ahead of a waiting book, or that it is next", () => {
    const waiting = (ahead: number) =>
      aWireOmnisyncStatus({
        state: "queued",
        request: aWireOmnisyncRequest("queued", { queue_position: ahead }),
      });
    expect(texts(waiting(2))).toEqual(["Waiting to match · 2 ahead"]);
    expect(texts(waiting(0))).toEqual(["Waiting to match · next up"]);
  });

  it("gives a running match its percent, floored", () => {
    const running = aWireOmnisyncStatus({
      state: "running",
      request: aWireOmnisyncRequest("running", { progress: 0.389 }),
    });
    expect(texts(running)).toEqual(["Matching · 38%"]);
  });

  it("keeps naming the map in use while a new one runs", () => {
    const status = {
      ...aWireReadyStatus(),
      state: "running" as const,
      request: aWireOmnisyncRequest("running", { progress: 0.5 }),
    };
    expect(texts(status)).toEqual([
      "Matching · 50%",
      "Matched word by word · Book.epub with all files",
    ]);
  });

  it("says a map whose files changed is out of date, as a warning", () => {
    const ready = aWireReadyStatus();
    const stale = aWireOmnisyncStatus({
      state: "stale",
      map: ready.map && { ...ready.map, stale: true },
    });
    expect(omnisyncLines(stale, false)).toEqual([
      {
        text: "Out of date · a file changed after Book.epub with all files was matched",
        tone: "warn",
      },
    ]);
  });

  it("gives a failed match the server's reason", () => {
    const failed = aWireOmnisyncStatus({
      state: "failed",
      request: aWireOmnisyncRequest("failed", {
        reason: "matching took longer than its time limit",
      }),
    });
    expect(omnisyncLines(failed, false)).toEqual([
      {
        text: "Couldn’t match · matching took longer than its time limit",
        tone: "warn",
      },
    ]);
  });

  it.each([
    "only 41% of the text lined up",
    "only 60% of the audio lined up",
    "the audio ends at 80% of the text",
  ])("gives a match that fell short of a bar its reason: %s", (reason) => {
    const failed = aWireOmnisyncStatus({
      state: "failed",
      request: aWireOmnisyncRequest("failed", {
        reason,
        coverage: 0.41,
        audio_coverage: 0.6,
      }),
    });
    expect(omnisyncLines(failed, false)).toEqual([
      { text: `Couldn’t match · ${reason}`, tone: "warn" },
    ]);
  });

  it("gives a match that failed on coverage the share that lined up", () => {
    const failed = aWireOmnisyncStatus({
      state: "failed",
      request: aWireOmnisyncRequest("failed", { coverage: 0.728 }),
    });
    expect(texts(failed)).toEqual([
      "Couldn’t match · only 72% of the text lined up",
    ]);
  });

  it("shows a failed regeneration beside the map it left in use", () => {
    const status = {
      ...aWireReadyStatus(),
      request: aWireOmnisyncRequest("failed", {
        reason: "only 72% of the text lined up",
      }),
    };
    expect(omnisyncLines(status, false)).toEqual([
      {
        text: "Matched word by word · Book.epub with all files",
        tone: "plain",
      },
      {
        text: "Couldn’t regenerate · only 72% of the text lined up",
        tone: "warn",
      },
    ]);
  });

  it("says a book in another language isn't supported yet", () => {
    expect(
      texts(
        aWireOmnisyncStatus({
          state: "unsupported_language",
          can_generate: false,
        }),
      ),
    ).toEqual(["Language not supported yet · English only for now"]);
  });

  it("says nothing of a book never matched, except to an admin who could match it", () => {
    expect(texts(aWireOmnisyncStatus(), false)).toEqual([]);
    expect(texts(aWireOmnisyncStatus(), true)).toEqual([
      "Not matched word by word yet.",
    ]);
    expect(texts(aWireOmnisyncStatus({ can_generate: false }), true)).toEqual(
      [],
    );
  });
});

describe("omnisyncControls", () => {
  const none = { generate: null, cancel: false, remove: false };

  it("offers nothing to a reader who isn't an admin, or before the status loads", () => {
    expect(omnisyncControls(aWireReadyStatus(), false)).toEqual(none);
    expect(omnisyncControls(undefined, true)).toEqual(none);
  });

  it("offers Generate before a map exists and Regenerate with Remove after", () => {
    expect(omnisyncControls(aWireOmnisyncStatus(), true)).toEqual({
      ...none,
      generate: "generate",
    });
    expect(omnisyncControls(aWireReadyStatus(), true)).toEqual({
      generate: "regenerate",
      cancel: false,
      remove: true,
    });
  });

  it("offers only Cancel while a match waits or runs, even over a map in use", () => {
    const waiting = aWireOmnisyncStatus({
      state: "queued",
      request: aWireOmnisyncRequest("queued"),
    });
    const regenerating = {
      ...aWireReadyStatus(),
      state: "running" as const,
      request: aWireOmnisyncRequest("running"),
    };
    expect(omnisyncControls(waiting, true)).toEqual({ ...none, cancel: true });
    expect(omnisyncControls(regenerating, true)).toEqual({
      ...none,
      cancel: true,
    });
  });

  it("offers Generate again after a failure with no map", () => {
    const failed = aWireOmnisyncStatus({
      state: "failed",
      request: aWireOmnisyncRequest("failed"),
    });
    expect(omnisyncControls(failed, true)).toEqual({
      ...none,
      generate: "generate",
    });
  });

  it("offers nothing while Omnisync is off, even over a finished map", () => {
    const off = { ...aWireReadyStatus(), can_generate: false };
    expect(omnisyncControls(off, true)).toEqual(none);
    expect(
      omnisyncControls(aWireOmnisyncStatus({ can_generate: false }), true),
    ).toEqual(none);
  });
});

describe("runningShare", () => {
  it("is the running match's progress, and nothing otherwise", () => {
    const at = (state: "queued" | "running", progress: number | null) =>
      runningShare(
        aWireOmnisyncStatus({
          state,
          request: aWireOmnisyncRequest(state, { progress }),
        }),
      );
    expect(at("running", 0.38)).toBe(0.38);
    expect(at("running", null)).toBeNull();
    expect(at("queued", 0.38)).toBeNull();
    expect(runningShare(aWireReadyStatus())).toBeNull();
    expect(runningShare(undefined)).toBeNull();
  });
});

describe("omnisyncPollMs", () => {
  it("polls while a match waits or runs, and stops otherwise", () => {
    const at = (state: "queued" | "running" | "failed") =>
      omnisyncPollMs(
        aWireOmnisyncStatus({ request: aWireOmnisyncRequest(state) }),
      );
    expect(at("queued")).toBe(OMNISYNC_POLL_MS);
    expect(at("running")).toBe(OMNISYNC_POLL_MS);
    expect(at("failed")).toBe(false);
    expect(omnisyncPollMs(aWireReadyStatus())).toBe(false);
    expect(omnisyncPollMs(undefined)).toBe(false);
  });
});

describe("pairLabel", () => {
  it("names the EPUB and all files or the one file", () => {
    expect(pairLabel(aWireOmnisyncPair())).toBe("Book.epub with all files");
    expect(pairLabel(ONE_FILE)).toBe("Book.epub with Part 1.m4b");
  });
});

describe("audioChoiceName and audioChoiceMeta", () => {
  it("name all files or the single one, with the count and length beside it", () => {
    const [all, part] = aWireOmnisyncChoices().audio;
    expect(all && [audioChoiceName(all), audioChoiceMeta(all)]).toEqual([
      "All files, played in order",
      "3 files · 11 h 2 m",
    ]);
    expect(part && [audioChoiceName(part), audioChoiceMeta(part)]).toEqual([
      "Part 1.m4b",
      "4 h",
    ]);
  });
});
