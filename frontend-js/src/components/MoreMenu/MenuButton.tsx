import { type ReactNode, useState } from "react";
import { classes } from "../../classes";
import { MoreMenu, type MoreMenuItem } from "./MoreMenu";

/** A trigger button and the `MoreMenu` it opens, which holds its own open state. */
export function MenuButton({
  children,
  ariaLabel,
  className,
  wrapClass,
  menuLabel,
  items,
  radio,
  checkBesideIcon,
  disabled,
}: {
  /** The trigger's content: text and a chevron, or a glyph alone. */
  children: ReactNode;
  /** Names a trigger whose `children` are only a glyph. */
  ariaLabel?: string;
  className: string;
  /** Added beside `shd-more` on the wrapper, which the menu's CSS positions against. */
  wrapClass?: string;
  menuLabel: string;
  items: MoreMenuItem[];
  radio?: boolean;
  checkBesideIcon?: boolean;
  disabled?: boolean;
}) {
  const [open, setOpen] = useState(false);
  return (
    <div className={classes("shd-more", wrapClass)}>
      <button
        type="button"
        className={className}
        aria-label={ariaLabel}
        aria-haspopup="menu"
        aria-expanded={open}
        disabled={disabled}
        onClick={() => setOpen(!open)}
      >
        {children}
      </button>
      {open && (
        <MoreMenu
          label={menuLabel}
          radio={radio}
          checkBesideIcon={checkBesideIcon}
          onClose={() => setOpen(false)}
          items={items}
        />
      )}
    </div>
  );
}
