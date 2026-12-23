// The reading log on the Your reading card: the rail of reads, and a slip listing every
// session of the picked read, with Delete read behind its confirmation.
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useState } from "react";
import { type BookUuid, deleteRead, type Read, type Sitting } from "../../api";
import { ConfirmDialog } from "../../components/ConfirmModal/ConfirmModal";
import { RowSkeletons, Skeleton } from "../../components/Loading/Loading";
import { formatMediumDate, spacedDuration } from "../../format";
import {
  afterReadsChange,
  readSessionsQuery,
  readStatusQuery,
  readsQuery,
} from "./queries";
import { ReadsRail } from "./ReadsRail";
import { slipHead } from "./readCaptions";
import { clockTime } from "./stats";
import "./ReadingLog.css";

const KIND = {
  reading: "Read",
  listening: "Listened",
  mixed: "Read & listened",
} satisfies Record<Sitting["format"], string>;

/** A failed read with its Retry, for the rail or the slip on its own. */
function Failed({ what, retry }: { what: string; retry: () => void }) {
  return (
    <p className="bp-reading-note" role="alert">
      Couldn’t load {what}
      <button type="button" className="bdmq-synclink" onClick={retry}>
        Retry
      </button>
    </p>
  );
}

/** One session's row: its day, its clock time, a stamp for what kind it was, and its length. */
function SessionRow({ sitting }: { sitting: Sitting }) {
  return (
    <tr data-testid="reading-log-session">
      <td className="rl-day">
        {formatMediumDate(sitting.startedAt)}
        {/* On a narrow card the time sits under the date, its own column folded away. */}
        <span className="rl-clock rl-clock-under">
          {clockTime(sitting.startedAt)}
        </span>
      </td>
      <td className="rl-clock rl-time-col">{clockTime(sitting.startedAt)}</td>
      <td>
        <span className={`rl-stamp is-${sitting.format}`}>
          {KIND[sitting.format]}
        </span>
      </td>
      <td className="rl-length">{spacedDuration(sitting.seconds)}</td>
    </tr>
  );
}

/** The picked read's sessions, newest first, all of them in one scrolling table. */
function ReadSlip({
  uuid,
  read,
  panelId,
  onDelete,
}: {
  uuid: BookUuid;
  read: Read;
  panelId: string;
  onDelete: () => void;
}) {
  const sessions = useQuery(readSessionsQuery(uuid, read.id));
  const rows = sessions.data;
  return (
    <section
      className="rl-slip"
      id={panelId}
      role="tabpanel"
      aria-label={`Read ${read.number} sessions`}
      data-testid="reading-log-slip"
    >
      <div className="rl-slip-head">
        <span className="rl-label">
          {slipHead(read.number, rows?.length ?? null)}
        </span>
        <button
          type="button"
          className="rl-delete"
          data-testid="read-delete"
          onClick={onDelete}
        >
          Delete read
        </button>
      </div>
      {sessions.isError ? (
        <Failed what="this read’s sessions" retry={() => sessions.refetch()} />
      ) : (
        <div className="rl-table-scroll">
          <table className="rl-table">
            <thead>
              <tr>
                <th scope="col">Date</th>
                <th scope="col" className="rl-time-col">
                  Time
                </th>
                <th scope="col">Kind</th>
                <th scope="col">Length</th>
              </tr>
            </thead>
            <tbody>
              {/* Where the next session of an open read lands. */}
              {read.outcome === "open" && rows && (
                <tr className="rl-next">
                  <td />
                  <td className="rl-time-col" />
                  <td>
                    <span className="rl-stamp is-next" />
                  </td>
                  <td />
                </tr>
              )}
              {rows === undefined ? (
                <tr>
                  <td colSpan={4}>
                    <RowSkeletons count={3} avatar={false} />
                  </td>
                </tr>
              ) : rows.length === 0 ? (
                <>
                  <tr className="rl-empty-row">
                    <td colSpan={4} />
                  </tr>
                  <tr className="rl-empty-row">
                    <td colSpan={4} className="rl-empty">
                      <span>No sessions in this read</span>
                    </td>
                  </tr>
                  <tr className="rl-empty-row">
                    <td colSpan={4} />
                  </tr>
                </>
              ) : (
                rows.map((sitting) => (
                  <SessionRow key={sitting.startedAt} sitting={sitting} />
                ))
              )}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}

/** "Delete this read?", warning about stats only for a finished read; a failure keeps it open and says so. */
function DeleteReadDialog({
  uuid,
  read,
  onClose,
}: {
  uuid: BookUuid;
  read: Read;
  onClose: () => void;
}) {
  const client = useQueryClient();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);
  const confirm = async () => {
    setBusy(true);
    setFailed(false);
    try {
      await deleteRead(read.id);
    } catch {
      setBusy(false);
      setFailed(true);
      return;
    }
    // The status is worked out again from the reads left.
    await Promise.all(
      [readStatusQuery(uuid).queryKey, ...afterReadsChange(uuid)].map(
        (queryKey) => client.invalidateQueries({ queryKey }),
      ),
    );
    onClose();
  };
  return (
    <ConfirmDialog
      testId="read-delete-modal"
      title="Delete this read?"
      body={
        read.outcome === "finished"
          ? "Its finish comes out of your stats. Your reading time stays."
          : undefined
      }
      action="Delete"
      busyLabel="Deleting…"
      busy={busy}
      note={
        failed && (
          <p className="del-note rl-note" role="alert">
            Couldn’t delete this read.
          </p>
        )
      }
      onCancel={onClose}
      onConfirm={() => void confirm()}
    />
  );
}

/** The rail's place while the reads load: three blank columns, never an empty rail. */
function RailSkeleton() {
  return (
    <div className="rl-rail" data-testid="reading-log-loading">
      <div className="rl-track rl-track-loading" style={{ "--reads": 3 }}>
        {[0, 1, 2].map((i) => (
          <div key={i} className="rl-read">
            <Skeleton shape="block" index={i} />
          </div>
        ))}
      </div>
    </div>
  );
}

/** Every read of the book, newest first and the newest picked, with the picked read's sessions below. */
export function ReadingLog({ uuid }: { uuid: BookUuid }) {
  const reads = useQuery(readsQuery(uuid));
  const [pickedId, setPickedId] = useState<number | null>(null);
  const [deleting, setDeleting] = useState<Read | null>(null);
  const panelId = useId();
  const list = reads.data;
  // The newest read until another is picked, and again once the picked one is gone.
  const picked = list?.find((r) => r.id === pickedId) ?? list?.[0] ?? null;
  return (
    <section
      className="rl-log"
      aria-labelledby={`${panelId}-label`}
      data-testid="reading-log"
    >
      <h3 className="rl-label" id={`${panelId}-label`}>
        Reading log
      </h3>
      {reads.isPending ? (
        <RailSkeleton />
      ) : reads.isError ? (
        <Failed what="your reads" retry={() => reads.refetch()} />
      ) : picked ? (
        <>
          <ReadsRail
            reads={reads.data}
            pickedId={picked.id}
            onPick={setPickedId}
            panelId={panelId}
          />
          <ReadSlip
            key={picked.id}
            uuid={uuid}
            read={picked}
            panelId={panelId}
            onDelete={() => setDeleting(picked)}
          />
        </>
      ) : null}
      {deleting && (
        <DeleteReadDialog
          uuid={uuid}
          read={deleting}
          onClose={() => setDeleting(null)}
        />
      )}
    </section>
  );
}
