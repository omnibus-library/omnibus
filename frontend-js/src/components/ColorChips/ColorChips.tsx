import type { HighlightColor } from "../../api";
import { classes } from "../../classes";
import "./ColorChips.css";

/** The highlight palette, in the order every chooser and sort lists it. */
export const HIGHLIGHT_COLORS = [
  "amber",
  "green",
  "blue",
  "rose",
  "violet",
] as const satisfies readonly HighlightColor[];

/** One toggle chip per highlight colour, `aria-pressed` on the active one. */
export function ColorChips({
  active,
  onPick,
  name = (color) => `Filter ${color}`,
  disabled,
}: {
  active: HighlightColor | null;
  onPick: (color: HighlightColor) => void;
  /** The chip's accessible name; "Filter amber" by default. */
  name?: (color: HighlightColor) => string;
  disabled?: boolean;
}) {
  return HIGHLIGHT_COLORS.map((color) => (
    <button
      key={color}
      type="button"
      className={classes("rd-chip", active === color && "on")}
      aria-label={name(color)}
      aria-pressed={active === color}
      disabled={disabled}
      onClick={() => onPick(color)}
    >
      <span className="rd-chip-dot" data-color={color} />
    </button>
  ));
}
