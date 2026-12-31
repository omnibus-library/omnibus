import type { OthersHighlights } from "../../api";
import "../ThemePicker/ThemePicker.css";

/** Whose highlights the reader marks, in the order every control offers them. */
export const OTHERS_HIGHLIGHTS = [
  ["none", "None"],
  ["clubs", "Book clubs"],
  ["everyone", "Everyone"],
] as const satisfies readonly (readonly [OthersHighlights, string])[];

type OthersHighlightsPickerProps = {
  id: string;
  describedBy: string;
  value: OthersHighlights;
  disabled: boolean;
  onChange: (whose: OthersHighlights) => void;
};

/** Whose highlights the reader marks as one segmented group, the current choice pressed. */
export function OthersHighlightsPicker({
  id,
  describedBy,
  value,
  disabled,
  onChange,
}: OthersHighlightsPickerProps) {
  return (
    // biome-ignore lint/a11y/useSemanticElements: a fieldset brings default border and min-width that Atrium's .theme-seg never resets
    <div
      id={id}
      className="theme-seg"
      role="group"
      aria-label="Others’ highlights"
      aria-describedby={describedBy}
    >
      {OTHERS_HIGHLIGHTS.map(([whose, label]) => (
        <button
          key={whose}
          type="button"
          className={whose === value ? "theme-seg-btn on" : "theme-seg-btn"}
          data-testid={`others-highlights-${whose}`}
          aria-pressed={whose === value}
          disabled={disabled}
          onClick={() => onChange(whose)}
        >
          {label}
        </button>
      ))}
    </div>
  );
}
