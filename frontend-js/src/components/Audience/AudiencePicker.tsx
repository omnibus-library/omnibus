import type { AudienceChoice } from "../../api";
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
  audienceIncludes,
  audienceLabel,
  audienceShortLabel,
  audienceSpokenLabel,
  optionClubs,
  toggleAudience,
  UNLOCK_HINT,
} from "./audience";
import "./AudiencePicker.css";

type PickerProps = {
  options: readonly AudienceOption[];
  value: AudienceChoice;
  /** The audience after a tick, and the row ticked. */
  onChange: (next: AudienceChoice, ticked: AudienceChoice) => void;
};

/** The mark each audience wears: a lock for only you, people for a club, a crowd for everyone. */
export function AudienceIcon({ choice }: { choice: AudienceChoice }) {
  if (choice.audience === "private") return <LockGlyph size={13} />;
  if (choice.audience === "club") return <PeopleGlyph size={14} />;
  return <EveryoneGlyph size={15} />;
}

/**
 * Who can see it as one row: `Seen by` and the current choice, which opens the choices; the unlock
 * line rides under the shared ones. Every choice is a checkbox: clubs tick together and leave the
 * menu open, while Only me and Everyone clear the clubs and close it.
 */
export function AudienceSeenBy({ options, value, onChange }: PickerProps) {
  const clubs = optionClubs(options);
  return (
    <div className="aud-seen" data-testid="audience-seen-by">
      <span className="aud-seen-label" aria-hidden="true">
        Seen by
      </span>
      <MenuButton
        className="aud-seen-btn"
        wrapClass="aud-seen-more"
        ariaLabel={`Seen by ${audienceSpokenLabel(value, clubs)}`}
        menuLabel="Who can see it"
        checkBesideIcon
        items={options.map(({ choice, label }) => ({
          label,
          testId: `audience-${choice.audience}${choice.audience === "club" ? `-${choice.clubIds.join("-")}` : ""}`,
          checked: audienceIncludes(value, choice),
          keepOpen: choice.audience === "club",
          icon: <AudienceIcon choice={choice} />,
          description: choice.audience === "private" ? undefined : UNLOCK_HINT,
          onSelect: () => onChange(toggleAudience(value, choice), choice),
        }))}
      >
        <span className="aud-seen-icon">
          <AudienceIcon choice={value} />
        </span>
        <span className="aud-seen-value">
          {audienceShortLabel(value, clubs)}
        </span>
        <span className="aud-seen-chevron">
          <ChevronUpDownGlyph size={12} />
        </span>
      </MenuButton>
    </div>
  );
}

/** Who can see it, as a list of checkbox rows: clubs tick together, Only me and Everyone stand alone; a lock beside Only me, people beside a club, and the unlock line under a shared choice. */
export function AudienceList({ options, value, onChange }: PickerProps) {
  return (
    <fieldset className="aud-list" data-testid="audience-list">
      <legend className="aud-legend">Who can see it</legend>
      {options.map(({ choice, label }) => {
        const on = audienceIncludes(value, choice);
        return (
          <label
            key={`${choice.audience}-${choice.clubIds.join("-")}`}
            className={classes("aud-row", on && "on")}
          >
            <input
              type="checkbox"
              checked={on}
              onChange={() => onChange(toggleAudience(value, choice), choice)}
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

/** Who to share with, as a row of pills: clubs tick together, Only me and Everyone stand alone. */
export function AudienceChips({
  options,
  value,
  onChange,
  legend,
}: PickerProps & { legend: string }) {
  return (
    <fieldset className="aud-chips">
      <legend className="aud-chips-legend">{legend}</legend>
      <div className="aud-chip-row">
        {options.map(({ choice, label }) => {
          const on = audienceIncludes(value, choice);
          return (
            <label
              key={`${choice.audience}-${choice.clubIds.join("-")}`}
              className={classes("aud-chip", on && "on")}
            >
              <input
                type="checkbox"
                checked={on}
                onChange={() => onChange(toggleAudience(value, choice), choice)}
              />
              {label}
            </label>
          );
        })}
      </div>
    </fieldset>
  );
}

/** Who sees a highlight today: a lock for only you, people for clubs or everyone; a long list of clubs trims, with the whole of it in the title. */
export function AudienceTag({
  choice,
  named,
}: {
  choice: AudienceChoice;
  named: readonly AudienceClub[];
}) {
  const label = audienceLabel(choice, named);
  return (
    <span
      className="aud-tag"
      data-testid="highlight-audience"
      title={choice.audience === "club" ? label : undefined}
    >
      {choice.audience === "private" ? (
        <LockGlyph size={11} />
      ) : (
        <PeopleGlyph size={12} />
      )}
      <span className="aud-tag-text">{label}</span>
    </span>
  );
}
