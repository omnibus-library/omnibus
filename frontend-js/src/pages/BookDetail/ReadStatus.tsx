import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import {
  type BookUuid,
  type ReadStatusRecord,
  type ReadStatusValue,
  saveReadStatus,
} from "../../api";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { StatusGlyph } from "../../components/Glyphs/StatusGlyphs";
import { MoreMenu } from "../../components/MoreMenu/MoreMenu";
import { useToast } from "../../components/Toast/Toast";
import { nowSecs } from "../../format";
import {
  STATUS_LABELS,
  STATUS_ORDER,
  statusAccessibleName,
} from "../../readingStatuses";
import { afterReadsChange, readStatusQuery } from "./queries";
import { savedStatus } from "./readout";
import { useOptimisticSave } from "./useOptimisticSave";

const NO_RECORD: ReadStatusRecord = {
  status: "unread",
  finishedAt: null,
  startedAt: null,
  stoppedAt: null,
  readCount: 0,
  hasFinishedRead: false,
};

/** The statuses the menu offers: Rereading only once a read has finished. */
export function menuStatuses(
  record: Pick<ReadStatusRecord, "status" | "hasFinishedRead"> | null,
): ReadStatusValue[] {
  const reread = record?.hasFinishedRead || record?.status === "rereading";
  return STATUS_ORDER.filter((status) => status !== "rereading" || reread);
}

/** What the pill shows while a choice is in flight: the choice, with the dates it clears. */
function guess(
  previous: ReadStatusRecord | null | undefined,
  status: ReadStatusValue,
): ReadStatusRecord {
  const base = previous ?? NO_RECORD;
  const now = nowSecs();
  return {
    ...base,
    status,
    finishedAt: status === "finished" ? (base.finishedAt ?? now) : null,
    startedAt: status === "reading" ? (base.startedAt ?? now) : null,
    stoppedAt: status === "dnf" ? now : null,
  };
}

/**
 * The status pill and its menu of the six statuses; a refused pick reverts and says so. Reading
 * or Rereading on a finished book asks first, through `onReread`, rather than saving.
 */
export function ReadStatus({
  uuid,
  onFinish,
  onFinishRefused,
  onReread,
}: {
  uuid: BookUuid;
  /** Told when the reader picks Finished after another status. */
  onFinish: () => void;
  /** Told when the server refused that pick, so what it celebrated is taken down. */
  onFinishRefused: () => void;
  /** Asks whether to start a reread, for Reading or Rereading picked on a finished book. */
  onReread: () => void;
}) {
  const toast = useToast();
  const { queryKey } = readStatusQuery(uuid);
  const record = useQuery(readStatusQuery(uuid));
  const save = useOptimisticSave(
    queryKey,
    (status: ReadStatusValue) => saveReadStatus(uuid, status),
    {
      optimistic: (status) => guess(record.data, status),
      // A smart shelf may now hold the book, and a read may have opened or closed.
      alsoInvalidate: afterReadsChange(uuid),
      onFailure: (status) => {
        toast("Couldn’t save your reading status");
        if (status === "finished") onFinishRefused();
      },
    },
  );
  const [open, setOpen] = useState(false);
  // Unknown while loading or unreadable; Unread for a book with no record.
  const shown = savedStatus(record.data);
  return (
    <div className="shd-more bp-status" data-testid="read-status-control">
      <button
        type="button"
        className="bp-button bp-button-large bp-tinted bp-status-pill"
        aria-label={`Read status: ${shown ? statusAccessibleName(shown) : "loading"}`}
        aria-haspopup="menu"
        aria-expanded={open}
        disabled={shown === undefined}
        onClick={() => setOpen(!open)}
      >
        {shown ? (
          <span>
            <StatusGlyph status={shown} size={20} />
            {STATUS_LABELS[shown]}
          </span>
        ) : (
          <span className="ld-sheen">Reading status</span>
        )}
        <ChevronDownGlyph />
      </button>
      {open && (
        <MoreMenu
          label="Read status"
          radio
          checkAtEnd
          onClose={() => setOpen(false)}
          items={menuStatuses(record.data ?? null).map((status) => ({
            label: STATUS_LABELS[status],
            ariaLabel:
              status === "dnf" ? statusAccessibleName(status) : undefined,
            icon: <StatusGlyph status={status} />,
            testId: `read-status-${status}`,
            checked: status === shown,
            onSelect: () => {
              if (status === shown) return;
              if (
                shown === "finished" &&
                (status === "reading" || status === "rereading")
              ) {
                return onReread();
              }
              if (status === "finished") onFinish();
              save.mutate(status);
            },
          }))}
        />
      )}
      {record.isError && (
        <span className="bp-status-error" data-testid="read-status-meta">
          Couldn’t load your reading status
          <button
            type="button"
            className="bdmq-synclink"
            onClick={() => record.refetch()}
          >
            Retry
          </button>
        </span>
      )}
    </div>
  );
}
