// The Reread prompt: one status write that opens the read, then, with the box ticked, a start
// position for each format the reader has one in. Every way into a reread on the book page
// (the hero's Read again, Reading or Rereading in the status menu) goes through it.
import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import {
  type BookUuid,
  replaceQueryData,
  saveReadStatus,
  saveStartPosition,
} from "../../api";
import {
  ConfirmBody,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import { useToast } from "../../components/Toast/Toast";
import { forgetLocalPosition as forgetListening } from "../../playback/boot";
import { usePlayback } from "../../playback/PlaybackProvider";
import { forgetLocalPosition as forgetReading } from "../Reader/start";
import {
  afterReadsChange,
  alignmentQuery,
  progressQuery,
  readStatusQuery,
} from "./queries";
import "./Reread.css";

/** Moves every format the reader has a place in back to the start, and forgets this device's copies. */
async function moveToStart(
  client: ReturnType<typeof useQueryClient>,
  uuid: BookUuid,
): Promise<void> {
  const progress = await client.fetchQuery(progressQuery(uuid));
  const writes: Promise<void>[] = [];
  if (progress.reading) {
    forgetReading(uuid);
    writes.push(
      saveStartPosition(uuid, {
        format: "epub",
        anchor: progress.reading.cfi,
      }),
    );
  }
  if (progress.listening) {
    forgetListening(uuid);
    // The first file is the start; with no timeline to read it from, the server's default file.
    const alignment = await client
      .fetchQuery(alignmentQuery(uuid))
      .catch(() => null);
    writes.push(
      saveStartPosition(uuid, {
        format: "audio",
        fileId: alignment?.audioFiles[0]?.id ?? null,
      }),
    );
  }
  try {
    await Promise.all(writes);
  } finally {
    for (const query of [progressQuery, alignmentQuery]) {
      void client.invalidateQueries({ queryKey: query(uuid).queryKey });
    }
  }
}

/** The two stamps in the corner: the finish that stands, and the read about to open. */
function Stamps() {
  return (
    <div className="rr-stamps" aria-hidden="true">
      <span className="rr-stamp">Finished</span>
      <span className="rr-stamp rr-stamp-open">Reading now</span>
    </div>
  );
}

/** Asks "Start a reread?" with "Start from the beginning" ticked; Cancel changes nothing. */
export function RereadPrompt({
  uuid,
  onClose,
}: {
  uuid: BookUuid;
  onClose: () => void;
}) {
  const client = useQueryClient();
  const playback = usePlayback();
  const toast = useToast();
  const [fromStart, setFromStart] = useState(true);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  const confirm = async () => {
    setBusy(true);
    setFailed(false);
    try {
      const saved = await saveReadStatus(uuid, "rereading");
      await replaceQueryData(client, readStatusQuery(uuid).queryKey, saved);
      for (const queryKey of afterReadsChange(uuid)) {
        void client.invalidateQueries({ queryKey });
      }
    } catch {
      setBusy(false);
      setFailed(true);
      return;
    }
    if (fromStart) {
      // A player holding the book would save its old place over the start, so it stops first.
      if (playback.uuid === uuid) playback.close();
      await moveToStart(client, uuid).catch(() =>
        toast("Reread started. Couldn’t move your place to the start."),
      );
    }
    onClose();
  };

  return (
    <ConfirmModal
      testId="reread-prompt"
      ariaLabel="Start a reread?"
      dialogClass="mg-modal confirm-modal rr-modal"
      busy={busy}
      onDismiss={onClose}
      focusOnOpen
    >
      <Stamps />
      <ConfirmBody
        title="Start a reread?"
        note={
          failed && (
            <p className="del-note rr-note" role="alert">
              Couldn’t start the reread.
            </p>
          )
        }
        actions={[
          {
            testId: "reread-prompt-cancel",
            label: "Cancel",
            tone: "ghost",
            disabled: busy,
            onClick: onClose,
          },
          {
            testId: "reread-prompt-confirm",
            label: "Reread",
            busyLabel: "Starting…",
            busy,
            tone: "primary",
            disabled: busy,
            onClick: () => void confirm(),
          },
        ]}
      >
        <label className="rr-option">
          <input
            className="del-check"
            type="checkbox"
            data-testid="reread-from-start"
            checked={fromStart}
            disabled={busy}
            onChange={(event) => setFromStart(event.target.checked)}
          />
          Start from the beginning
        </label>
      </ConfirmBody>
    </ConfirmModal>
  );
}
