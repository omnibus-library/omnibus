import { useState } from "react";
import {
  type AudienceChoice,
  type Highlight,
  type HighlightColor,
  ONLY_ME,
} from "../../api";
import {
  type AudienceOption,
  audienceIncludes,
  audienceShortLabel,
  optionClubs,
  toggleAudience,
} from "../../components/Audience/audience";
import { Button } from "../../components/Button/Button";
import { HIGHLIGHT_COLORS } from "../../components/ColorChips/ColorChips";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { MenuButton } from "../../components/MoreMenu/MenuButton";
import { capitalize } from "../../format";
import type { HighlightFilter } from "./highlightList";

/** What a select-mode write left behind: the ids that failed, which stay ticked. */
type Outcome = { failed: number[]; verb: string };

/** Select mode's state: whether it is on, the ticks, and what the last write left; a filter that hides a tick unticks it. */
export function useSelection(visible: readonly Highlight[], first: boolean) {
  const [selecting, setSelecting] = useState(first);
  const [ticks, setTicks] = useState<ReadonlySet<number>>(new Set());
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  // A filter that hides a ticked highlight unticks it, so nothing hidden is ever acted on.
  const shown = new Set(visible.map((h) => h.id));
  const kept = [...ticks].filter((id) => shown.has(id));
  if (kept.length !== ticks.size) setTicks(new Set(kept));
  const run = async (verb: string, write: () => Promise<number[]>) => {
    setBusy(true);
    const failed = await write();
    setBusy(false);
    setTicks(new Set(failed));
    setOutcome({ failed, verb });
  };
  return {
    selecting,
    ticks,
    busy,
    failure:
      outcome && outcome.failed.length > 0
        ? `${outcome.failed.length} couldn’t be ${outcome.verb}`
        : null,
    start: () => setSelecting(true),
    stop: () => {
      setSelecting(false);
      setTicks(new Set());
      setOutcome(null);
    },
    tick: (ids: readonly number[], on: boolean) =>
      setTicks((was) => {
        const next = new Set(was);
        for (const id of ids) {
          if (on) next.add(id);
          else next.delete(id);
        }
        return next;
      }),
    run,
  };
}

export type Selection = ReturnType<typeof useSelection>;

const SELECT_FILTERS = [
  ["notShared", "Not shared yet"],
  ["hasNote", "Has a note"],
] as const satisfies readonly (readonly [keyof HighlightFilter, string])[];

/**
 * Select mode's bar, held at the foot of the screen: how many are ticked, the filters only select mode has,
 * and what to do with the ticked ones. Share with's Only me and Everyone share at once, while its clubs tick
 * together and its last item shares with them. Sharing is one request; recolouring and deleting one per
 * highlight, so `failure` says how many of those the server refused.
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
  // The clubs ticked in Share with, waiting for its last item to share with them all at once.
  const [clubs, setClubs] = useState<AudienceChoice | null>(null);
  const share = (choice: AudienceChoice) => {
    setClubs(null);
    onShare(choice);
  };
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
          items={[
            ...shareOptions.map(({ choice, label }) =>
              choice.audience === "club"
                ? {
                    label,
                    testId: `share-with-club-${choice.clubIds.join("-")}`,
                    checked: clubs !== null && audienceIncludes(clubs, choice),
                    keepOpen: true,
                    onSelect: () => {
                      const next = toggleAudience(clubs ?? ONLY_ME, choice);
                      setClubs(next.audience === "club" ? next : null);
                    },
                  }
                : {
                    label,
                    testId: `share-with-${choice.audience}-all`,
                    onSelect: () => share(choice),
                  },
            ),
            ...(clubs
              ? [
                  {
                    label: `Share with ${audienceShortLabel(clubs, optionClubs(shareOptions))}`,
                    testId: "share-with-clubs",
                    onSelect: () => share(clubs),
                  },
                ]
              : []),
          ]}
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
