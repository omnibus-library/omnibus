import type { HighlightColor } from "../../api";
import { classes } from "../../classes";
import "./ColorChips.css";

/** The five highlight colours, in the order every picker and filter lists them. */
export const HIGHLIGHT_COLORS = [
  "amber",
  "green",
  "blue",
  "rose",
  "violet",
] as const satisfies readonly HighlightColor[];

/** One chip per highlight colour, pressed on `active`; `verb` names what a chip does, as in "Filter amber". */
export function ColorChips({
  active,
  onPick,
  verb = "Filter",
  chipClass = "rd-chip",
  disabled = false,
}: {
  active: HighlightColor | null;
  onPick: (color: HighlightColor) => void;
  verb?: string;
  chipClass?: string;
  disabled?: boolean;
}) {
  return HIGHLIGHT_COLORS.map((color) => (
    <button
      key={color}
      type="button"
      className={classes(chipClass, active === color && "on")}
      aria-label={`${verb} ${color}`}
      aria-pressed={active === color}
      disabled={disabled}
      data-testid={`color-chip-${color}`}
      onClick={() => onPick(color)}
    >
      <span className="rd-chip-dot" data-color={color} />
    </button>
  ));
}
