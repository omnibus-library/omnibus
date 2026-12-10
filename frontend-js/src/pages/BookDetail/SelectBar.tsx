import type { AudienceChoice, HighlightColor } from "../../api";
import type { AudienceOption } from "../../components/Audience/audience";
import { Button } from "../../components/Button/Button";
import { HIGHLIGHT_COLORS } from "../../components/ColorChips/ColorChips";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { MenuButton } from "../../components/MoreMenu/MenuButton";
import { capitalize } from "../../format";
import type { HighlightFilter } from "./highlightList";

const SELECT_FILTERS = [
  ["notShared", "Not shared yet"],
  ["hasNote", "Has a note"],
] as const satisfies readonly (readonly [keyof HighlightFilter, string])[];

/**
 * Select mode's bar, held at the foot of the screen: how many are ticked, the filters only select mode has,
 * and what to do with the ticked ones. Sharing is one request; recolouring and deleting one per highlight,
 * so `failure` says how many of those the server refused.
 */
export function SelectBar({
  ticked,
  filter,
  onFilter,
  shareOptions,
  busy,
  failure,
  onShare,
  onRecolor,
  onDelete,
  onDone,
}: {
  ticked: number;
  filter: HighlightFilter;
  onFilter: (filter: HighlightFilter) => void;
  shareOptions: readonly AudienceOption[];
  busy: boolean;
  failure: string | null;
  onShare: (choice: AudienceChoice) => void;
  onRecolor: (color: HighlightColor) => void;
  onDelete: () => void;
  onDone: () => void;
}) {
  const idle = ticked === 0 || busy;
  return (
    <section
      className="hl-select"
      aria-label="Select highlights"
      data-testid="select-bar"
    >
      <p className="hl-select-count" role="status" aria-busy={busy}>
        {ticked} selected
      </p>
      {/* biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the au-sort rules never reset */}
      <div
        className="au-sort hl-select-filters"
        role="group"
        aria-label="Show only"
      >
        {SELECT_FILTERS.map(([key, label]) => (
          <button
            key={key}
            type="button"
            className="au-sort-btn"
            aria-pressed={filter[key]}
            onClick={() => onFilter({ ...filter, [key]: !filter[key] })}
          >
            {label}
          </button>
        ))}
      </div>
      {failure && (
        <p
          className="hl-select-failed"
          role="alert"
          data-testid="select-failure"
        >
          {failure}
        </p>
      )}
      <div className="hl-select-actions">
        <MenuButton
          className="hl-pill"
          wrapClass="hl-select-menu"
          menuLabel="Share with"
          disabled={idle}
          items={shareOptions.map(({ choice, label }) => ({
            label,
            testId: `share-with-${choice.audience}-${choice.clubId ?? "all"}`,
            onSelect: () => onShare(choice),
          }))}
        >
          Share with
          <ChevronDownGlyph />
        </MenuButton>
        <MenuButton
          className="hl-pill"
          wrapClass="hl-select-menu"
          menuLabel="Recolour"
          disabled={idle}
          items={HIGHLIGHT_COLORS.map((color) => ({
            label: capitalize(color),
            testId: `select-recolor-${color}`,
            icon: <span className="rd-chip-dot" data-color={color} />,
            onSelect: () => onRecolor(color),
          }))}
        >
          Recolour
          <ChevronDownGlyph />
        </MenuButton>
        <Button variant="danger" size="sm" disabled={idle} onClick={onDelete}>
          Delete
        </Button>
        <Button size="sm" onClick={onDone}>
          Done
        </Button>
      </div>
    </section>
  );
}
