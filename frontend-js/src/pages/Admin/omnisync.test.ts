import { describe, expect, it } from "vitest";
import { aWireOmnisyncSettings } from "../../testing/omnisyncHandlers";
import {
  modelLine,
  OMNISYNC_SETTINGS_POLL_MS,
  omnisyncSettingsPollMs,
  runningProgress,
  switchLabel,
  switchNote,
  turnOffLoss,
  waitingLine,
} from "./omnisync";

const RUNNING = {
  book_uuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
  title: "Piranesi",
  progress: 0.389,
};

describe("omnisyncSettingsPollMs", () => {
  it("polls while the model downloads or a book is matched or waiting", () => {
    const downloading = aWireOmnisyncSettings();
    downloading.model = { ...downloading.model, status: "downloading" };
    expect(omnisyncSettingsPollMs(downloading)).toBe(OMNISYNC_SETTINGS_POLL_MS);
    expect(
      omnisyncSettingsPollMs(aWireOmnisyncSettings({ running: RUNNING })),
    ).toBe(OMNISYNC_SETTINGS_POLL_MS);
    expect(omnisyncSettingsPollMs(aWireOmnisyncSettings({ queued: 2 }))).toBe(
      OMNISYNC_SETTINGS_POLL_MS,
    );
  });

  it("polls once turned on until the install starts, but not while off", () => {
    const missing = aWireOmnisyncSettings();
    missing.model = { ...missing.model, status: "missing" };
    expect(omnisyncSettingsPollMs(missing)).toBe(OMNISYNC_SETTINGS_POLL_MS);
    expect(omnisyncSettingsPollMs({ ...missing, enabled: false })).toBe(false);
    const failed = aWireOmnisyncSettings();
    failed.model = { ...failed.model, status: "failed" };
    expect(omnisyncSettingsPollMs(failed)).toBe(false);
  });

  it("stops once nothing moves, and before the first answer", () => {
    expect(omnisyncSettingsPollMs(aWireOmnisyncSettings())).toBe(false);
    expect(omnisyncSettingsPollMs(undefined)).toBe(false);
  });
});

describe("switchLabel and switchNote", () => {
  it("say the state and what flipping the switch does, and wait while unknown", () => {
    expect([switchLabel(false), switchNote(false, "missing")]).toEqual([
      "Omnisync is off",
      "Turning it on downloads an 85 MB speech model. Nothing is matched until you ask for it on a book’s Files tab.",
    ]);
    expect([switchLabel(true), switchNote(true, "installed")]).toEqual([
      "Omnisync is on",
      "Turning it off stops and clears anything waiting. Books already matched stay matched.",
    ]);
    expect([switchLabel(null), switchNote(null, undefined)]).toEqual([
      "Omnisync",
      "Checking whether Omnisync is on…",
    ]);
  });

  it("promises no download once the model is installed", () => {
    expect(switchNote(false, "installed")).toBe(
      "Nothing is matched until you ask for it on a book’s Files tab.",
    );
    expect(switchNote(false, "failed")).toMatch(/^Turning it on downloads/);
  });
});

describe("turnOffLoss", () => {
  it("names the match under way and counts the books waiting", () => {
    expect(turnOffLoss({ running: RUNNING, queued: 2 })).toBe(
      "Matching Piranesi stops, and 2 waiting books are dropped. Books already matched stay matched.",
    );
    expect(turnOffLoss({ running: RUNNING, queued: 0 })).toBe(
      "Matching Piranesi stops. Books already matched stay matched.",
    );
    expect(turnOffLoss({ running: null, queued: 1 })).toBe(
      "1 waiting book is dropped. Books already matched stay matched.",
    );
  });

  it("has nothing to confirm when nothing runs or waits, or before the first answer", () => {
    expect(turnOffLoss({ running: null, queued: 0 })).toBeNull();
    expect(turnOffLoss(undefined)).toBeNull();
  });
});

describe("modelLine", () => {
  const model = (overrides: object) => ({
    ...aWireOmnisyncSettings().model,
    ...overrides,
  });

  it("says the model is ready", () => {
    expect(modelLine(model({}))).toEqual({
      text: "Ready",
      busy: false,
      error: false,
    });
  });

  it("gives a download its progress, floored, or none before it reports any", () => {
    expect(
      modelLine(model({ status: "downloading", progress: 0.426 })),
    ).toEqual({ text: "Downloading · 42%", busy: true, error: false });
    expect(modelLine(model({ status: "downloading" })).text).toBe(
      "Downloading",
    );
  });

  it("says a failed download couldn’t finish when the server gives no reason", () => {
    expect(modelLine(model({ status: "failed" })).text).toBe(
      "Couldn’t download the model.",
    );
  });

  it("gives a failed download the server's reason as an error", () => {
    expect(
      modelLine(
        model({
          status: "failed",
          error:
            "The model couldn’t be downloaded. Check the server can reach GitHub, or install it by hand.",
        }),
      ),
    ).toEqual({
      text: "The model couldn’t be downloaded. Check the server can reach GitHub, or install it by hand.",
      busy: false,
      error: true,
    });
  });

  it("says the download is starting before the server reports it", () => {
    expect(modelLine(model({ status: "missing" }))).toEqual({
      text: "Starting the download",
      busy: true,
      error: false,
    });
  });
});

describe("waitingLine", () => {
  it("counts the books waiting", () => {
    expect(waitingLine(1)).toBe("1 book");
    expect(waitingLine(3)).toBe("3 books");
  });
});

describe("runningProgress", () => {
  it("floors the running book's share, or has none to show", () => {
    expect(runningProgress(RUNNING)).toBe("38%");
    expect(runningProgress({ ...RUNNING, progress: null })).toBeNull();
    expect(runningProgress(null)).toBeNull();
  });
});
