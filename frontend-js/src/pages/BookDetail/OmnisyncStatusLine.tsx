import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import {
  type BookUuid,
  cancelOmnisyncRequest,
  removeOmnisyncMap,
} from "../../api";
import { Button } from "../../components/Button/Button";
import { ConfirmDialog } from "../../components/ConfirmModal/ConfirmModal";
import { useCurrentUser } from "../../session";
import {
  type OmnisyncDialogMode,
  OmnisyncGenerateDialog,
} from "./OmnisyncGenerateDialog";
import { omnisyncControls, omnisyncLines, runningShare } from "./omnisync";
import { alignmentQuery, omnisyncQuery } from "./queries";

/** What the two confirmations say and send. Cancel leaves a finished map in place; Remove deletes it. */
const CONFIRM = {
  cancel: {
    send: cancelOmnisyncRequest,
    title: "Stop matching this book?",
    body: "Matching that is waiting or under way stops. A map already made stays in use.",
    action: "Stop matching",
    busyLabel: "Stopping…",
    dismiss: "Keep matching",
    failed: "Couldn’t stop it",
  },
  remove: {
    send: removeOmnisyncMap,
    title: "Remove the Omnisync map?",
    body: "Linked readers go back to syncing this book by chapter until a new map is made.",
    action: "Remove",
    busyLabel: "Removing…",
    dismiss: undefined,
    failed: "Couldn’t remove it",
  },
} as const;

/** Cancel or Remove, confirmed; the row reads again once the server has answered. */
function StopDialog({
  uuid,
  kind,
  onClose,
}: {
  uuid: BookUuid;
  kind: keyof typeof CONFIRM;
  onClose: () => void;
}) {
  const client = useQueryClient();
  const copy = CONFIRM[kind];
  const stop = useMutation({
    mutationFn: () => copy.send(uuid),
    onSuccess: async () => {
      await Promise.all(
        [omnisyncQuery(uuid), alignmentQuery(uuid)].map(({ queryKey }) =>
          client.invalidateQueries({ queryKey }),
        ),
      );
      onClose();
    },
  });
  return (
    <ConfirmDialog
      testId={`omnisync-${kind}-dialog`}
      title={copy.title}
      body={copy.body}
      action={copy.action}
      busyLabel={copy.busyLabel}
      dismissLabel={copy.dismiss}
      busy={stop.isPending}
      note={
        stop.isError && (
          <p
            className="settings-status error"
            role="alert"
            data-testid={`omnisync-${kind}-error`}
          >
            {copy.failed}: {stop.error.message}
          </p>
        )
      }
      onCancel={onClose}
      onConfirm={() => stop.mutate()}
    />
  );
}

/** Whether the formats are matched word by word, and an admin's Generate, Cancel, Regenerate and Remove. */
export function OmnisyncStatusLine({ uuid }: { uuid: BookUuid }) {
  const { isAdmin } = useCurrentUser();
  const query = useQuery(omnisyncQuery(uuid));
  const status = query.data;
  const [open, setOpen] = useState<
    OmnisyncDialogMode | "cancel" | "remove" | null
  >(null);
  if (!status) {
    // Only an admin acts on the status; a reader whose book was never matched would see nothing.
    return query.isError && isAdmin ? (
      <div className="bp-omnisync" data-testid="omnisync-row">
        <div className="bp-omnisync-status">
          <p className="bp-omnisync-name">Omnisync</p>
          <p className="bp-omnisync-line is-warn" role="status">
            Couldn’t read the word-by-word match
          </p>
        </div>
        <Button
          size="sm"
          data-testid="omnisync-retry"
          disabled={query.isFetching}
          onClick={() => void query.refetch()}
        >
          Retry
        </Button>
      </div>
    ) : null;
  }
  const lines = omnisyncLines(status, isAdmin);
  const { generate, cancel, remove } = omnisyncControls(status, isAdmin);
  // A book never matched says nothing to a reader, and nothing to an admin who can't match it yet.
  if (lines.length === 0 && !open) return null;
  const share = runningShare(status);
  return (
    <div className="bp-omnisync" data-testid="omnisync-row">
      <div className="bp-omnisync-status">
        <p className="bp-omnisync-name">Omnisync</p>
        <div className="bp-omnisync-lines" role="status" aria-live="polite">
          {lines.map((line) => (
            <p
              key={line.text}
              className={
                line.tone === "warn"
                  ? "bp-omnisync-line is-warn"
                  : "bp-omnisync-line"
              }
            >
              {line.text}
            </p>
          ))}
        </div>
      </div>
      {(generate || cancel || remove) && (
        <div className="bp-omnisync-controls">
          {generate && (
            <Button
              size="sm"
              data-testid={`omnisync-${generate}`}
              onClick={() => setOpen(generate)}
            >
              {generate === "generate" ? "Generate Omnisync Map" : "Regenerate"}
            </Button>
          )}
          {cancel && (
            <Button
              variant="ghost"
              size="sm"
              className="bp-omnisync-stop"
              data-testid="omnisync-cancel"
              onClick={() => setOpen("cancel")}
            >
              Cancel
            </Button>
          )}
          {remove && (
            <Button
              variant="ghost"
              size="sm"
              className="bp-omnisync-stop"
              data-testid="omnisync-remove"
              onClick={() => setOpen("remove")}
            >
              Remove
            </Button>
          )}
        </div>
      )}
      {share != null && (
        <progress
          className="bp-omnisync-bar"
          max={1}
          value={share}
          aria-label="Matching progress"
          data-testid="omnisync-progress"
        />
      )}
      {(open === "cancel" || open === "remove") && (
        <StopDialog uuid={uuid} kind={open} onClose={() => setOpen(null)} />
      )}
      {(open === "generate" || open === "regenerate") && (
        <OmnisyncGenerateDialog
          uuid={uuid}
          mode={open}
          onClose={() => setOpen(null)}
        />
      )}
    </div>
  );
}
