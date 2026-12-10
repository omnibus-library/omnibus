import { useId } from "react";
import { type AudienceChoice, sameAudience } from "../../api";
import { classes } from "../../classes";
import { LockGlyph, PeopleGlyph } from "../Glyphs/Glyphs";
import {
  type AudienceClub,
  type AudienceOption,
  audienceLabel,
  UNLOCK_HINT,
} from "./audience";
import "./AudiencePicker.css";

type PickerProps = {
  options: readonly AudienceOption[];
  value: AudienceChoice;
  onChange: (choice: AudienceChoice) => void;
};

/** Who can see it, as a list of radio rows: a lock beside Only me, people beside a club, and the unlock line under a shared choice. */
export function AudienceList({ options, value, onChange }: PickerProps) {
  const name = useId();
  return (
    <fieldset className="aud-list" data-testid="audience-list">
      <legend className="aud-legend">Who can see it</legend>
      {options.map(({ choice, label }) => {
        const on = sameAudience(choice, value);
        return (
          <label
            key={`${choice.audience}-${choice.clubId}`}
            className={classes("aud-row", on && "on")}
          >
            <input
              type="radio"
              name={name}
              checked={on}
              onChange={() => onChange(choice)}
            />
            <span className="aud-text">
              <span className="aud-label">{label}</span>
              {on && choice.audience !== "private" && (
                <span className="aud-hint">{UNLOCK_HINT}</span>
              )}
            </span>
            <span className="aud-icon" aria-hidden="true">
              {choice.audience === "private" ? (
                <LockGlyph size={13} />
              ) : choice.audience === "club" ? (
                <PeopleGlyph size={14} />
              ) : null}
            </span>
          </label>
        );
      })}
    </fieldset>
  );
}

/** Who to share with, as a row of pills; one of them is always picked. */
export function AudienceChips({
  options,
  value,
  onChange,
  legend,
}: PickerProps & { legend: string }) {
  const name = useId();
  return (
    <fieldset className="aud-chips">
      <legend className="aud-chips-legend">{legend}</legend>
      <div className="aud-chip-row">
        {options.map(({ choice, label }) => {
          const on = sameAudience(choice, value);
          return (
            <label
              key={`${choice.audience}-${choice.clubId}`}
              className={classes("aud-chip", on && "on")}
            >
              <input
                type="radio"
                name={name}
                checked={on}
                onChange={() => onChange(choice)}
              />
              {label}
            </label>
          );
        })}
      </div>
    </fieldset>
  );
}

/** Who sees a highlight today: a lock for only you, people for a club or everyone. */
export function AudienceTag({
  choice,
  named,
}: {
  choice: AudienceChoice;
  named: readonly AudienceClub[];
}) {
  return (
    <span className="aud-tag" data-testid="highlight-audience">
      {choice.audience === "private" ? (
        <LockGlyph size={11} />
      ) : (
        <PeopleGlyph size={12} />
      )}
      {audienceLabel(choice, named)}
    </span>
  );
}
