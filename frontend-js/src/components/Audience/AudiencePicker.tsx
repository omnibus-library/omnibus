import { useId } from "react";
import { type AudienceChoice, sameAudience } from "../../api";
import { classes } from "../../classes";
import {
  ChevronUpDownGlyph,
  EveryoneGlyph,
  LockGlyph,
  PeopleGlyph,
} from "../Glyphs/Glyphs";
import { MenuButton } from "../MoreMenu/MenuButton";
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

/** The mark each audience wears: a lock for only you, people for a club, a crowd for everyone. */
export function AudienceIcon({ choice }: { choice: AudienceChoice }) {
  if (choice.audience === "private") return <LockGlyph size={13} />;
  if (choice.audience === "club") return <PeopleGlyph size={14} />;
  return <EveryoneGlyph size={15} />;
}

/** Who can see it as one row: `Seen by` and the current choice, which opens the choices; the unlock line rides under the shared ones. */
export function AudienceSeenBy({ options, value, onChange }: PickerProps) {
  const current =
    options.find((o) => sameAudience(o.choice, value)) ?? options[0];
  if (!current) return null;
  return (
    <div className="aud-seen" data-testid="audience-seen-by">
      <span className="aud-seen-label" aria-hidden="true">
        Seen by
      </span>
      <MenuButton
        className="aud-seen-btn"
        wrapClass="aud-seen-more"
        ariaLabel={`Seen by ${current.label}`}
        menuLabel="Who can see it"
        radio
        checkBesideIcon
        items={options.map(({ choice, label }) => ({
          label,
          testId: `audience-${choice.audience}${choice.clubId === null ? "" : `-${choice.clubId}`}`,
          checked: sameAudience(choice, value),
          icon: <AudienceIcon choice={choice} />,
          description: choice.audience === "private" ? undefined : UNLOCK_HINT,
          onSelect: () => onChange(choice),
        }))}
      >
        <span className="aud-seen-icon">
          <AudienceIcon choice={current.choice} />
        </span>
        <span className="aud-seen-value">{current.label}</span>
        <span className="aud-seen-chevron">
          <ChevronUpDownGlyph size={12} />
        </span>
      </MenuButton>
    </div>
  );
}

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
