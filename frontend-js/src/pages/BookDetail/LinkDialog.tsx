import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useId, useState } from "react";
import {
  type Alignment,
  type BookUuid,
  confirmLink,
  type LinkChoice,
  unlinkFormats,
} from "../../api";
import { Button } from "../../components/Button/Button";
import {
  ConfirmBody,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import { BusyLabel, Loading } from "../../components/Loading/Loading";
import { formatHm, nowSecs } from "../../format";
import {
  type Lane,
  type LegendRow,
  type LinkPreview,
  linkPreview,
  savedChoice,
  unlinkCopy,
} from "./linkPreview";
import { alignmentQuery } from "./queries";
import "./LinkDialog.css";

const INTRO_UNLINKED =
  "Check that the mapped position lands about where it should, then confirm. Sync stays off until you do, and you can unlink any time.";
const INTRO_LINKED =
  "Check that the mapped position lands about where it should. Confirm again after a change, or unlink any time.";

/** A cached alignment as a write just left it, until the refetch brings what the server worked out. */
const relinked = (old: Alignment, link: Alignment["link"]): Alignment => ({
  ...old,
  link,
  anchorPairs: [],
  match: null,
});

type LinkDialogProps = { uuid: BookUuid; onClose: () => void };

/** Position sync: how the ebook and the audiobook line up, and the writes that link them and unlink them. */
export function LinkDialog({ uuid, onClose }: LinkDialogProps) {
  const client = useQueryClient();
  // The row behind it may have read the places some pages ago.
  const query = useQuery({ ...alignmentQuery(uuid), refetchOnMount: "always" });
  const { queryKey } = alignmentQuery(uuid);
  const [picked, setPicked] = useState<LinkChoice | null>(null);
  const [asking, setAsking] = useState(false);

  const finish = (link: (old: Alignment) => Alignment["link"]) => {
    // Show what the server took even if the refetch below fails.
    client.setQueryData<Alignment>(
      queryKey,
      (old) => old && relinked(old, link(old)),
    );
    void client.invalidateQueries({ queryKey });
    onClose();
  };
  const confirm = useMutation({
    mutationFn: (choice: LinkChoice) => confirmLink(uuid, choice),
    // A read begun before the write would answer with the old link.
    onMutate: () => client.cancelQueries({ queryKey }),
    onSuccess: (_done, choice) =>
      finish((old) => ({
        ...choice,
        stale: false,
        follow: old.link?.follow ?? true,
        confirmedAt: nowSecs(),
        syncPoints: old.link?.syncPoints ?? 0,
      })),
  });
  const unlink = useMutation({
    mutationFn: () => unlinkFormats(uuid),
    onMutate: () => client.cancelQueries({ queryKey }),
    onSuccess: () => finish(() => null),
  });
  const busy = confirm.isPending || unlink.isPending;

  const alignment = query.data;
  let pane: ReactNode;
  if (!alignment) {
    pane = (
      <div className="del-body">
        <h2 className="del-title">Position sync</h2>
        {query.isError && !query.isFetching ? (
          <p role="alert" className="bd-merge-error">
            Couldn't load how the formats line up. {query.error.message}
          </p>
        ) : (
          <Loading kind="sheet" label="Lining up the formats…" />
        )}
        <div className="del-actions">
          <Button
            variant="ghost"
            data-testid="alignment-cancel"
            onClick={onClose}
          >
            Cancel
          </Button>
          {query.isError && !query.isFetching && (
            <Button
              data-testid="alignment-retry"
              onClick={() => void query.refetch()}
            >
              Try again
            </Button>
          )}
        </div>
      </div>
    );
  } else if (asking) {
    pane = (
      <ConfirmBody
        title="Unlink the formats?"
        body={unlinkCopy(alignment.link?.syncPoints ?? 0)}
        note={unlink.isError && <Refusal error={unlink.error} />}
        actions={[
          {
            testId: "alignment-keep",
            label: "Keep linked",
            tone: "ghost",
            disabled: busy,
            onClick: () => {
              unlink.reset();
              setAsking(false);
            },
          },
          {
            testId: "alignment-unlink-confirm",
            label: "Unlink",
            busyLabel: "Unlinking…",
            busy: unlink.isPending,
            tone: "danger",
            disabled: busy,
            onClick: () => unlink.mutate(),
          },
        ]}
      />
    );
  } else {
    const choice = picked ?? savedChoice(alignment);
    pane = (
      <div className="del-body">
        <h2 className="del-title">Position sync</h2>
        <p className="del-copy">
          {alignment.link && !alignment.link.stale
            ? INTRO_LINKED
            : INTRO_UNLINKED}
        </p>
        <Preview preview={linkPreview(alignment, choice)}>
          {alignment.audioFiles.length > 1 && (
            <FileChoice
              files={alignment.audioFiles}
              choice={choice}
              disabled={busy}
              onPick={setPicked}
            />
          )}
        </Preview>
        {confirm.isError && <Refusal error={confirm.error} />}
        <div className="del-actions link-foot">
          {alignment.link && (
            <Button
              variant="bad"
              className="link-unlink"
              data-testid="alignment-unlink"
              disabled={busy}
              onClick={() => setAsking(true)}
            >
              Unlink
            </Button>
          )}
          <Button
            variant="ghost"
            data-testid="alignment-cancel"
            disabled={busy}
            onClick={onClose}
          >
            Cancel
          </Button>
          <Button
            variant="primary"
            data-testid="alignment-confirm"
            disabled={busy}
            aria-busy={confirm.isPending}
            onClick={() => confirm.mutate(choice)}
          >
            <BusyLabel
              busy={confirm.isPending}
              label="Looks right — sync positions"
              busyLabel="Saving…"
            />
          </Button>
        </div>
      </div>
    );
  }
  return (
    <ConfirmModal
      testId="alignment-modal"
      ariaLabel="Position sync"
      dialogClass="mg-modal link-modal"
      busy={busy}
      onDismiss={onClose}
      focusOnOpen
    >
      {pane}
    </ConfirmModal>
  );
}

function Refusal({ error }: { error: Error }) {
  return (
    <p role="alert" className="bd-merge-error">
      {error.message}
    </p>
  );
}

const pct = (fraction: number) => `${fraction * 100}%`;

function LaneTrack({ lane }: { lane: Lane }) {
  return (
    <div className="link-lane">
      {lane.ticks.map((at, i) => (
        <i
          // biome-ignore lint/suspicious/noArrayIndexKey: ticks are positions with no identity, and two can share one
          key={i}
          className="link-tick"
          style={{ left: pct(at) }}
        />
      ))}
      {lane.boundaries.map((at, i) => (
        <i
          // biome-ignore lint/suspicious/noArrayIndexKey: as above, around a file of unknown length
          key={i}
          className="link-boundary"
          style={{ left: pct(at) }}
        />
      ))}
      {lane.markers.map(({ kind, at }) => (
        <i
          key={kind}
          className={`link-marker is-${kind}`}
          data-testid={`alignment-marker-${kind}`}
          style={{ left: pct(at) }}
        />
      ))}
    </div>
  );
}

const spoken = (legend: LegendRow[]) =>
  legend.map((row) => `${row.label} ${row.value}`).join(", ");

const NOTE_MARK = { ok: "✓", warn: "!", plain: null } as const;

function Preview({
  preview: { ebook, audio, legend, note },
  children,
}: {
  preview: LinkPreview;
  children?: ReactNode;
}) {
  const mark = NOTE_MARK[note.tone];
  return (
    <>
      <div
        className="link-lanes"
        role="img"
        aria-label={[ebook.label, audio.label, spoken(legend)]
          .filter(Boolean)
          .join(". ")}
        data-testid="alignment-lanes"
      >
        <p className="link-lane-label">{ebook.label}</p>
        <LaneTrack lane={ebook} />
        <LaneTrack lane={audio} />
        <p className="link-lane-label">{audio.label}</p>
      </div>
      {legend.length > 0 ? (
        <dl className="link-legend" data-testid="alignment-legend">
          {legend.map((row) => (
            <div key={row.kind}>
              <dt className={`is-${row.kind}`}>{row.label}</dt>
              <dd>{row.value}</dd>
            </div>
          ))}
        </dl>
      ) : (
        <p className="del-copy">
          Nothing to compare yet — read or listen a little first, and the
          positions will land on these lanes.
        </p>
      )}
      {children}
      <p className={`link-note is-${note.tone}`} data-testid="alignment-note">
        {mark && <span aria-hidden="true">{mark}</span>}
        <span>{note.text}</span>
      </p>
    </>
  );
}

function FileChoice({
  files,
  choice,
  disabled,
  onPick,
}: {
  files: Alignment["audioFiles"];
  choice: LinkChoice;
  disabled: boolean;
  onPick: (choice: LinkChoice) => void;
}) {
  const name = useId();
  const narration = choice.fileId ?? files[0]?.id;
  return (
    <fieldset
      className="link-choice"
      data-testid="alignment-choice"
      disabled={disabled}
    >
      <legend>This book has {files.length} audio files</legend>
      <div className="link-choices">
        <label className="link-option">
          <input
            type="radio"
            name={`${name}-mode`}
            checked={choice.mode === "sequence"}
            onChange={() => onPick({ mode: "sequence", fileId: null })}
          />
          <span>
            <b>One book, in sequence</b>
            <small>The files play one after another.</small>
          </span>
        </label>
        <label className="link-option">
          <input
            type="radio"
            name={`${name}-mode`}
            checked={choice.mode === "narrations"}
            onChange={() =>
              narration !== undefined &&
              onPick({ mode: "narrations", fileId: narration })
            }
          />
          <span>
            <b>Different narrations</b>
            <small>Each file is the whole book. Pick the one to sync.</small>
          </span>
        </label>
      </div>
      {choice.mode === "narrations" && (
        <fieldset className="link-files">
          <legend className="sr-only">Narration to sync</legend>
          {files.map((file) => (
            <label key={file.id} className="link-option">
              <input
                type="radio"
                name={`${name}-file`}
                checked={choice.fileId === file.id}
                onChange={() => onPick({ mode: "narrations", fileId: file.id })}
              />
              <span className="link-file-name">{file.name}</span>
              <small>{formatHm(file.seconds)}</small>
            </label>
          ))}
        </fieldset>
      )}
    </fieldset>
  );
}
