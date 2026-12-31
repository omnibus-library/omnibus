import { useMutation } from "@tanstack/react-query";
import { useId, useState } from "react";
import { type Club, createClub, updateClub } from "../../api";
import { ClubDialog } from "./ClubParts";
import {
  type ClubDraft,
  DESCRIPTION_MAX,
  draftProblem,
  NAME_MAX,
  openToLabel,
} from "./clubsView";

/** Name, description and who it's open to: the fields the New and Edit club dialogs share. */
function ClubFields({
  draft,
  onChange,
}: {
  draft: ClubDraft;
  onChange: (draft: ClubDraft) => void;
}) {
  const id = useId();
  const count = (value: string, max: number) => `${[...value].length} / ${max}`;
  return (
    <>
      <div className="club-field">
        <div className="club-field-head">
          <label htmlFor={`${id}-name`}>Name</label>
          <span className="club-field-count" aria-hidden="true">
            {count(draft.name, NAME_MAX)}
          </span>
        </div>
        <input
          id={`${id}-name`}
          className="club-input"
          // biome-ignore lint/a11y/noAutofocus: the dialog opens to name the club
          autoFocus
          maxLength={NAME_MAX}
          value={draft.name}
          onChange={(e) => onChange({ ...draft, name: e.target.value })}
        />
      </div>
      <div className="club-field">
        <div className="club-field-head">
          <label htmlFor={`${id}-description`}>Description</label>
          <span className="club-field-count" aria-hidden="true">
            {count(draft.description, DESCRIPTION_MAX)}
          </span>
        </div>
        <textarea
          id={`${id}-description`}
          className="club-input"
          rows={3}
          maxLength={DESCRIPTION_MAX}
          value={draft.description}
          onChange={(e) => onChange({ ...draft, description: e.target.value })}
        />
      </div>
      {/* biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the toggle never resets */}
      <div className="club-field" role="group" aria-labelledby={`${id}-open`}>
        <span id={`${id}-open`} className="club-field-label">
          Open to
        </span>
        <div className="club-toggle">
          {(["private", "open"] as const).map((visibility) => (
            <button
              key={visibility}
              type="button"
              className="club-toggle-btn"
              aria-pressed={draft.visibility === visibility}
              onClick={() => onChange({ ...draft, visibility })}
            >
              {openToLabel(visibility)}
            </button>
          ))}
        </div>
      </div>
    </>
  );
}

/** New club: a private club unless opened up; the creator owns it. */
export function NewClubDialog({
  onClose,
  onCreated,
}: {
  onClose: () => void;
  onCreated: (club: Club) => void;
}) {
  const [draft, setDraft] = useState<ClubDraft>({
    name: "",
    description: "",
    visibility: "private",
  });
  const [tried, setTried] = useState(false);
  const create = useMutation({
    mutationFn: () =>
      createClub({
        name: draft.name.trim(),
        description: draft.description.trim() || null,
        visibility: draft.visibility,
      }),
    onSuccess: onCreated,
  });
  const problem = draftProblem(draft);
  return (
    <ClubDialog
      testId="new-club"
      title="New club"
      busy={create.isPending}
      onClose={onClose}
      error={(tried && problem) || create.error?.message}
      submit={{
        label: "Create club",
        busyLabel: "Creating…",
        onClick: () => {
          setTried(true);
          if (!problem) create.mutate();
        },
      }}
    >
      <ClubFields draft={draft} onChange={setDraft} />
    </ClubDialog>
  );
}

/** Edit club: sends only the fields that changed. */
export function EditClubDialog({
  club,
  onClose,
  onSaved,
}: {
  club: Pick<Club, "id" | "name" | "description" | "visibility">;
  onClose: () => void;
  onSaved: () => void;
}) {
  const [draft, setDraft] = useState<ClubDraft>({
    name: club.name,
    description: club.description,
    visibility: club.visibility,
  });
  const save = useMutation({
    mutationFn: () =>
      updateClub(club.id, {
        ...(draft.name.trim() !== club.name ? { name: draft.name.trim() } : {}),
        ...(draft.description.trim() !== club.description
          ? { description: draft.description.trim() }
          : {}),
        ...(draft.visibility !== club.visibility
          ? { visibility: draft.visibility }
          : {}),
      }),
    onSuccess: onSaved,
  });
  const problem = draftProblem(draft);
  return (
    <ClubDialog
      testId="edit-club"
      title="Edit club"
      busy={save.isPending}
      onClose={onClose}
      error={problem ?? save.error?.message}
      submit={{
        label: "Save",
        busyLabel: "Saving…",
        disabled: problem !== null,
        onClick: () => save.mutate(),
      }}
    >
      <ClubFields draft={draft} onChange={setDraft} />
    </ClubDialog>
  );
}
