import { type ReactNode, useState } from "react";
import type { HighlightColor } from "../../api";
import { classes } from "../../classes";
import { ColorChips, HIGHLIGHT_COLORS } from "../ColorChips/ColorChips";
import {
  ChaptersGlyph,
  ChevronDownGlyph,
  ListGlyph,
  SearchGlyph,
  XGlyph,
} from "../Glyphs/Glyphs";
import { MoreMenu } from "../MoreMenu/MoreMenu";
import { SCOPES, type SearchScope, SORTS, type SortKey } from "./highlightList";

/** The search box, with a × that clears it. */
export function SearchField({
  query,
  onChange,
  autoFocus = false,
}: {
  query: string;
  onChange: (query: string) => void;
  autoFocus?: boolean;
}) {
  const label = "Search passages and notes";
  return (
    <div className="bm-search">
      <SearchGlyph size={14} />
      <input
        type="search"
        placeholder={label}
        aria-label={label}
        value={query}
        // biome-ignore lint/a11y/noAutofocus: opened by the phone's search button, which hands focus here
        autoFocus={autoFocus}
        onChange={(e) => onChange(e.target.value)}
      />
      {query !== "" && (
        <button
          type="button"
          className="bm-search-clear"
          aria-label="Clear search"
          onClick={() => onChange("")}
        >
          <XGlyph size={12} />
        </button>
      )}
    </div>
  );
}

/** A row of pressed-or-not buttons, one choice among a few. */
function Segments<K extends string>({
  label,
  value,
  options,
  onChange,
  testId,
}: {
  label: string;
  value: K;
  options: { key: K; label: ReactNode }[];
  onChange: (key: K) => void;
  testId?: string;
}) {
  return (
    <fieldset className="bm-seg" aria-label={label} data-testid={testId}>
      {options.map((o) => (
        <button
          key={o.key}
          type="button"
          className={classes("bm-seg-btn", value === o.key && "on")}
          aria-pressed={value === o.key}
          onClick={() => onChange(o.key)}
        >
          {o.label}
        </button>
      ))}
    </fieldset>
  );
}

/** Where a search looks: passages, notes or both. */
export function ScopeSwitch({
  scope,
  onChange,
}: {
  scope: SearchScope;
  onChange: (scope: SearchScope) => void;
}) {
  return (
    <Segments
      label="Search in"
      value={scope}
      options={SCOPES}
      onChange={onChange}
      testId="book-map-scope"
    />
  );
}

/** All, or one highlight colour; the chips are the only place the map's colours are named. */
export function ColourFilter({
  color,
  onChange,
}: {
  color: HighlightColor | null;
  onChange: (color: HighlightColor | null) => void;
}) {
  return (
    <fieldset className="bm-seg bm-colours" aria-label="Colour">
      <button
        type="button"
        className={classes("bm-seg-btn", color === null && "on")}
        aria-pressed={color === null}
        onClick={() => onChange(null)}
      >
        All
      </button>
      <ColorChips
        active={color}
        chipClass="bm-seg-btn bm-seg-dot"
        onPick={(c) => onChange(c === color ? null : c)}
      />
    </fieldset>
  );
}

export type MapView = "chapters" | "all";

/** By chapter, or every note in one list. */
export function ViewSwitch({
  view,
  onChange,
}: {
  view: MapView;
  onChange: (view: MapView) => void;
}) {
  return (
    <Segments
      label="View"
      value={view}
      options={[
        {
          key: "chapters",
          label: (
            <>
              <ChaptersGlyph size={14} />
              By chapter
            </>
          ),
        },
        {
          key: "all",
          label: (
            <>
              <ListGlyph size={14} />
              All
            </>
          ),
        },
      ]}
      onChange={onChange}
      testId="book-map-view"
    />
  );
}

/** The All view's order, named on its button. */
export function SortMenu({
  sort,
  onChange,
}: {
  sort: SortKey;
  onChange: (sort: SortKey) => void;
}) {
  const [open, setOpen] = useState(false);
  const label = SORTS.find((s) => s.key === sort)?.label ?? "Book order";
  return (
    <span className="bm-sort">
      <button
        type="button"
        className="bm-sort-btn"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={`Sort: ${label}`}
        onClick={() => setOpen(!open)}
      >
        {label}
        <ChevronDownGlyph size={12} />
      </button>
      {open && (
        <MoreMenu
          label="Sort"
          radio
          onClose={() => setOpen(false)}
          items={SORTS.map((s) => ({
            label: s.label,
            testId: `book-map-sort-${s.key}`,
            checked: s.key === sort,
            onSelect: () => onChange(s.key),
          }))}
        />
      )}
    </span>
  );
}

/** A chapter's colour mix, as one thin bar. */
export function MixBar({ colors }: { colors: readonly HighlightColor[] }) {
  return (
    <span className="bm-mix" aria-hidden="true">
      {HIGHLIGHT_COLORS.map((c) => {
        const n = colors.filter((x) => x === c).length;
        return n > 0 ? (
          <span key={c} style={{ flexGrow: n, background: `var(--hl-${c})` }} />
        ) : null;
      })}
    </span>
  );
}
