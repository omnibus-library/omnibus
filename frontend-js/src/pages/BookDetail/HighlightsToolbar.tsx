import { type RefObject, useState } from "react";
import { flushSync } from "react-dom";
import { ColorChips } from "../../components/ColorChips/ColorChips";
import { SearchGlyph, XGlyph } from "../../components/Glyphs/Glyphs";
import type { Noun } from "./bookMap";
import type { HighlightFilter, Scope } from "./highlightList";

const SCOPES = [
  ["both", "Passages & notes"],
  ["passages", "Passages"],
  ["notes", "Notes"],
] as const satisfies readonly (readonly [Scope, string])[];

/**
 * The search field, its scope and the colour toggle. On a phone the field waits behind a button,
 * and stays once it holds a query.
 */
export function HighlightsToolbar({
  filter,
  onFilter,
  phone,
  fieldRef: field,
  noun = "highlight",
}: {
  filter: HighlightFilter;
  onFilter: (filter: HighlightFilter) => void;
  phone: boolean;
  /** The search field, for whoever must hand it focus. */
  fieldRef: RefObject<HTMLInputElement | null>;
  noun?: Noun;
}) {
  const searchName = `Search ${noun}s`;
  const [asked, setAsked] = useState(false);
  const showField = !phone || asked || filter.query !== "";
  return (
    <>
      {!showField && (
        <button
          type="button"
          className="hl-search-btn"
          aria-label={searchName}
          onClick={() => {
            // The field has to exist before it can take focus.
            flushSync(() => setAsked(true));
            field.current?.focus();
          }}
        >
          <SearchGlyph size={18} />
        </button>
      )}
      {showField && (
        <div className="au-search hl-search">
          <SearchGlyph className="au-search-icon" />
          <input
            ref={field}
            type="search"
            placeholder="Search passages and notes"
            aria-label={searchName}
            value={filter.query}
            onChange={(e) => onFilter({ ...filter, query: e.target.value })}
          />
          {filter.query !== "" && (
            <button
              type="button"
              className="hl-clear"
              aria-label="Clear search"
              onClick={() => {
                onFilter({ ...filter, query: "" });
                field.current?.focus();
              }}
            >
              <XGlyph />
            </button>
          )}
        </div>
      )}
      {filter.query.trim() !== "" && (
        // biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the au-sort rules never reset
        <div className="au-sort hl-scope" role="group" aria-label="Search in">
          {SCOPES.map(([scope, label]) => (
            <button
              key={scope}
              type="button"
              className="au-sort-btn"
              aria-pressed={filter.scope === scope}
              onClick={() => onFilter({ ...filter, scope })}
            >
              {label}
            </button>
          ))}
        </div>
      )}
      {/* biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the au-sort rules never reset */}
      <div className="au-sort hl-colours" role="group" aria-label="Colour">
        <button
          type="button"
          className="au-sort-btn"
          aria-pressed={filter.color === null}
          onClick={() => onFilter({ ...filter, color: null })}
        >
          All
        </button>
        <ColorChips
          active={filter.color}
          onPick={(color) => onFilter({ ...filter, color })}
        />
      </div>
    </>
  );
}
