import {
  type KeyboardEvent,
  type ReactNode,
  useEffect,
  useId,
  useRef,
} from "react";
import { CheckGlyph } from "../Glyphs/Glyphs";
import "./MoreMenu.css";

export type MoreMenuItem = {
  label: string;
  testId: string;
  onSelect: () => void;
  danger?: boolean;
  /** Makes the item a checkbox (a radio under `radio`); any checked item gives every item the check gutter. */
  checked?: boolean;
  disabled?: boolean;
  /** A mark before the label. */
  icon?: ReactNode;
  /** Quiet words after the label. */
  note?: string;
  /** A second line under the label, read as the item's description rather than its name. */
  description?: string;
  /** The item's spoken name, when it should say more than the label shows. */
  ariaLabel?: string;
  /** Leaves the menu open once chosen, for a checkbox among several that can be ticked together. */
  keepOpen?: boolean;
};

const ITEMS = '[role^="menuitem"]:not(:disabled)';

/**
 * The ⋯ menu's popup over a click-away scrim; choosing an item closes it first, unless the item
 * keeps it open. Focus starts on the checked item, else the first; the arrows, Home and End move
 * it; Escape and Tab close; closing hands focus back to what opened it.
 */
export function MoreMenu({
  label,
  items,
  onClose,
  radio = false,
  checkBesideIcon = false,
  checkAtEnd = false,
}: {
  label: string;
  items: MoreMenuItem[];
  onClose: () => void;
  /** Checked items are one choice among several: `menuitemradio`, not `menuitemcheckbox`. */
  radio?: boolean;
  /** Keep the check in the gutter of an item that also has an icon, instead of the icon replacing it. */
  checkBesideIcon?: boolean;
  /** Draw the checked item's check after its label, as a list of statuses does, with no gutter in front. */
  checkAtEnd?: boolean;
}) {
  const menu = useRef<HTMLDivElement>(null);
  const id = useId();
  const gutter =
    !checkAtEnd && items.some((item) => item.checked !== undefined);
  useEffect(() => {
    const opener = document.activeElement;
    const all = [...(menu.current?.querySelectorAll<HTMLElement>(ITEMS) ?? [])];
    (
      all.find((el) => el.getAttribute("aria-checked") === "true") ?? all[0]
    )?.focus();
    return () => {
      if (opener instanceof HTMLElement && opener.isConnected) opener.focus();
    };
  }, []);
  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (event.key === "Escape" || event.key === "Tab") {
      if (event.key === "Escape") {
        event.preventDefault();
        // The menu closes alone; a dialog or drawer around it stays open.
        event.stopPropagation();
      }
      return onClose();
    }
    const all = [...event.currentTarget.querySelectorAll<HTMLElement>(ITEMS)];
    const at = all.indexOf(document.activeElement as HTMLElement);
    const to: Record<string, number> = {
      ArrowDown: at + 1,
      ArrowUp: at < 0 ? all.length - 1 : at - 1,
      Home: 0,
      End: all.length - 1,
    };
    const next = to[event.key];
    if (next === undefined || all.length === 0) return;
    event.preventDefault();
    all[(next + all.length) % all.length]?.focus();
  };
  return (
    <>
      {/* biome-ignore lint/a11y/noStaticElementInteractions lint/a11y/useKeyWithClickEvents: a click-away scrim; the menu closes from the keyboard with Escape */}
      <div className="shd-menu-scrim" onClick={onClose} />
      <div
        ref={menu}
        className="shelf-actions-menu shd-menu"
        role="menu"
        aria-label={label}
        tabIndex={-1}
        onKeyDown={onKeyDown}
      >
        {items.map((item) => (
          <button
            key={item.testId}
            type="button"
            className={
              item.danger
                ? "shelf-menu-item shelf-menu-item--danger shd-menu-item"
                : "shelf-menu-item shd-menu-item"
            }
            {...(item.checked === undefined
              ? { role: "menuitem" }
              : {
                  role: radio ? "menuitemradio" : "menuitemcheckbox",
                  "aria-checked": item.checked,
                })}
            data-testid={item.testId}
            aria-label={item.ariaLabel}
            aria-describedby={
              item.description ? `${id}-${item.testId}` : undefined
            }
            disabled={item.disabled}
            onClick={() => {
              if (!item.keepOpen) onClose();
              item.onSelect();
            }}
          >
            {gutter && (checkBesideIcon || !item.icon) && (
              <span className="shd-menu-check" aria-hidden="true">
                {item.checked && "✓"}
              </span>
            )}
            {item.icon && (
              <span className="shd-menu-icon" aria-hidden="true">
                {item.icon}
              </span>
            )}
            {item.description ? (
              <span className="shd-menu-text">
                {item.label}
                {/* Hidden from the name, which would otherwise take every word in the button. */}
                <span
                  id={`${id}-${item.testId}`}
                  className="shd-menu-description"
                  aria-hidden="true"
                >
                  {item.description}
                </span>
              </span>
            ) : (
              item.label
            )}
            {item.note && <span className="shd-menu-note">{item.note}</span>}
            {checkAtEnd && item.checked && (
              <span className="shd-menu-check-end" aria-hidden="true">
                <CheckGlyph size={14} />
              </span>
            )}
          </button>
        ))}
      </div>
    </>
  );
}
