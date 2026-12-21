import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useState } from "react";
import {
  type BookUuid,
  generateOmnisyncMap,
  type OmnisyncAudioChoice,
  type OmnisyncPairChoices,
} from "../../api";
import { Button } from "../../components/Button/Button";
import { ConfirmModal } from "../../components/ConfirmModal/ConfirmModal";
import { humanSize } from "../../components/FormatSwitcher/FormatSwitcher";
import { BusyLabel, Loading } from "../../components/Loading/Loading";
import {
  audioChoiceMeta,
  audioChoiceName,
  COST_LINE,
  sourceKey,
} from "./omnisync";
import { omnisyncChoicesQuery, omnisyncQuery } from "./queries";

/** Generate starts with nothing picked; Regenerate with the current map's pair. */
export type OmnisyncDialogMode = "generate" | "regenerate";

const TITLE = {
  generate: "Generate Omnisync map",
  regenerate: "Regenerate Omnisync map",
} as const;

/** One pick of a group: a bordered row, its name on the left and its size on the right. */
function Choice({
  name,
  checked,
  label,
  meta,
  onPick,
}: {
  name: string;
  checked: boolean;
  label: string;
  meta: string | null;
  onPick: () => void;
}) {
  return (
    <label className="bp-os-choice">
      <input type="radio" name={name} checked={checked} onChange={onPick} />
      <span className="bp-os-choice-name">{label}</span>
      {meta && <span className="bp-os-choice-meta">{meta}</span>}
    </label>
  );
}

/** The picks shown: the admin's own, else the current pair when regenerating. */
function usePicks(choices: OmnisyncPairChoices, mode: OmnisyncDialogMode) {
  const current = mode === "regenerate" ? choices.current : null;
  const [ebook, setEbook] = useState<number | null>(
    current?.ebook_file_id ?? null,
  );
  const [audio, setAudio] = useState<string | null>(
    current ? sourceKey(current.audio) : null,
  );
  // A pick that isn't on the list (a file since removed) counts as no pick.
  const ebookChoice = choices.ebooks.find((e) => e.book_file_id === ebook);
  const audioChoice = choices.audio.find((a) => sourceKey(a.source) === audio);
  return { ebookChoice, audioChoice, setEbook, setAudio };
}

type Generate = ReturnType<typeof useGenerate>;

/** Queues the pair, then shows the book's new status and closes. */
function useGenerate(uuid: BookUuid, onClose: () => void) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (pick: { ebookFileId: number; audio: OmnisyncAudioChoice }) =>
      generateOmnisyncMap(uuid, {
        ebookFileId: pick.ebookFileId,
        audio: pick.audio.source,
      }),
    onSuccess: (status) => {
      client.setQueryData(omnisyncQuery(uuid).queryKey, status);
      onClose();
    },
  });
}

function ChoiceGroups({
  choices,
  mode,
  generate,
  onClose,
}: {
  choices: OmnisyncPairChoices;
  mode: OmnisyncDialogMode;
  generate: Generate;
  onClose: () => void;
}) {
  const name = useId();
  const { ebookChoice, audioChoice, setEbook, setAudio } = usePicks(
    choices,
    mode,
  );
  const busy = generate.isPending;
  const ready = Boolean(ebookChoice && audioChoice);
  return (
    <form
      className="bp-os-form"
      onSubmit={(event) => {
        event.preventDefault();
        if (busy || !ebookChoice || !audioChoice) return;
        generate.mutate({
          ebookFileId: ebookChoice.book_file_id,
          audio: audioChoice,
        });
      }}
    >
      <div className="bp-os-groups">
        <fieldset className="bp-os-group" disabled={busy}>
          <legend className="label">Ebook</legend>
          {choices.ebooks.map((e) => (
            <Choice
              key={e.book_file_id}
              name={`${name}-ebook`}
              checked={ebookChoice?.book_file_id === e.book_file_id}
              label={e.label}
              meta={e.size_bytes > 0 ? humanSize(e.size_bytes) : null}
              onPick={() => setEbook(e.book_file_id)}
            />
          ))}
        </fieldset>
        <fieldset className="bp-os-group" disabled={busy}>
          <legend className="label">Audiobook</legend>
          {choices.audio.map((a) => (
            <Choice
              key={sourceKey(a.source)}
              name={`${name}-audio`}
              checked={
                audioChoice !== undefined &&
                sourceKey(audioChoice.source) === sourceKey(a.source)
              }
              label={audioChoiceName(a)}
              meta={audioChoiceMeta(a)}
              onPick={() => setAudio(sourceKey(a.source))}
            />
          ))}
        </fieldset>
      </div>
      {generate.isError && (
        <p role="alert" className="bp-os-error" data-testid="omnisync-error">
          Couldn’t start it: {generate.error.message}
        </p>
      )}
      <div className="bp-os-foot">
        <p className="bp-os-cost" data-testid="omnisync-cost">
          {COST_LINE}
        </p>
        <div className="bp-os-actions">
          <Button variant="ghost" disabled={busy} onClick={onClose}>
            Cancel
          </Button>
          <Button
            type="submit"
            variant="primary"
            disabled={busy || !ready}
            aria-busy={busy}
            data-testid="omnisync-generate-confirm"
          >
            <BusyLabel busy={busy} label="Generate" busyLabel="Starting…" />
          </Button>
        </div>
      </div>
    </form>
  );
}

/** The generate flow: pick one EPUB file and one audio source, read what it costs, then queue it. */
export function OmnisyncGenerateDialog({
  uuid,
  mode,
  onClose,
}: {
  uuid: BookUuid;
  mode: OmnisyncDialogMode;
  onClose: () => void;
}) {
  const titleId = useId();
  const choices = useQuery(omnisyncChoicesQuery(uuid));
  const generate = useGenerate(uuid, onClose);
  return (
    <ConfirmModal
      testId="omnisync-generate-dialog"
      labelledBy={titleId}
      dialogClass="mg-modal bp-os-dialog"
      busy={generate.isPending}
      onDismiss={onClose}
      focusOnOpen
    >
      <div className="bp-os-body">
        <div className="bp-os-head">
          <h2 className="bp-os-title" id={titleId}>
            {TITLE[mode]}
          </h2>
          <p className="bp-os-lede">
            Pick the ebook and the audio to match word by word.
          </p>
        </div>
        {choices.data ? (
          <ChoiceGroups
            choices={choices.data}
            mode={mode}
            generate={generate}
            onClose={onClose}
          />
        ) : choices.isError ? (
          <div className="bp-os-load-error">
            <p role="alert" className="bp-os-error">
              Couldn’t read the book’s files: {choices.error.message}
            </p>
            <Button
              variant="ghost"
              size="sm"
              disabled={choices.isFetching}
              onClick={() => void choices.refetch()}
            >
              Try again
            </Button>
          </div>
        ) : (
          <Loading
            kind="sheet"
            label="Reading the book’s files…"
            testId="omnisync-choices-loading"
          />
        )}
      </div>
    </ConfirmModal>
  );
}
