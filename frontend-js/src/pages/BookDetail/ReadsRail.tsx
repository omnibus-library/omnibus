// The reading log's rail: one ribbon per read hung from a rod, newest first, each a tab that
// picks the read whose sessions show below. More reads than fit scroll sideways.
import { type KeyboardEvent, useEffect, useRef } from "react";
import type { Read } from "../../api";
import { readCaption, readName } from "./readCaptions";

// The ribbon's full drop: one pixel per percent of the book.
const FULL = 100;
// How short a stopped read's ribbon gets, so a read that stopped early still shows a cut.
const STUB = 12;
// An unknown start leaves the top of a finished ribbon as an outline.
const UNKNOWN_TOP = 26;

/** The fold every ribbon has where it hangs over the rod. */
function Fold() {
  return <rect className="rl-fold" width="28" height="7" />;
}

/** A ribbon cut to how far its read got: a swallowtail when finished, a ragged cut when stopped, an outline still to go when open. */
export function Ribbon({ read }: { read: Read }) {
  const percent = read.furthestPercent ?? 0;
  if (read.outcome === "finished") {
    const top = read.startedAt === null ? UNKNOWN_TOP : 0;
    return (
      <svg className="rl-ribbon" viewBox="0 0 28 116" aria-hidden="true">
        {top > 0 && (
          <path
            className="rl-dashed"
            d={`M.6 ${top - 0.6}V.6h26.8V${top - 0.6}`}
          />
        )}
        <path d={`M0 ${top}h28v${FULL - top}l-14-10-14 10Z`} />
        {top === 0 && <Fold />}
      </svg>
    );
  }
  if (read.outcome === "dnf") {
    const h = Math.max(STUB, Math.min(percent, FULL));
    return (
      <svg className="rl-ribbon" viewBox="0 0 28 116" aria-hidden="true">
        <path d={`M0 0h28v${h}l-4.71-4-4.69 4-4.6-4-4.7 4-4.61-4L0 ${h}Z`} />
        <path className="rl-threads" d={`M7 ${h + 3}v7m9-8v12m6.5-11v5`} />
        <Fold />
      </svg>
    );
  }
  const solid = Math.min(Math.max(percent, 0), FULL - 12);
  const rest = solid > 0 ? solid + 3 : 0;
  return (
    <svg className="rl-ribbon" viewBox="0 0 28 116" aria-hidden="true">
      {solid > 0 && <path d={`M0 0h28v${solid}H0Z`} />}
      <path
        className="rl-dashed"
        d={`M.75 ${rest}V${FULL}L14 ${FULL - 9.5}l13.25 9.5V${rest}`}
      />
      {solid > 0 && <Fold />}
    </svg>
  );
}

/**
 * The reads as tabs, newest first: arrows, Home and End move between them and pick as they go.
 * The picked one is kept in view when the rail scrolls sideways.
 */
export function ReadsRail({
  reads,
  pickedId,
  onPick,
  panelId,
}: {
  reads: Read[];
  pickedId: number;
  onPick: (id: number) => void;
  /** The id of the panel the tabs control. */
  panelId: string;
}) {
  const rail = useRef<HTMLDivElement>(null);
  const moved = useRef(false);
  // biome-ignore lint/correctness/useExhaustiveDependencies: a new pick is what scrolls, not anything read inside
  useEffect(() => {
    // Only after a pick: on open the newest read is already in view at the start.
    if (!moved.current) return;
    rail.current
      ?.querySelector<HTMLElement>('[aria-selected="true"]')
      ?.scrollIntoView({ block: "nearest", inline: "nearest" });
  }, [pickedId]);
  const pick = (id: number) => {
    moved.current = true;
    onPick(id);
  };
  const onKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    const at = reads.findIndex((r) => r.id === pickedId);
    const to: Record<string, number> = {
      ArrowRight: Math.min(at + 1, reads.length - 1),
      ArrowLeft: Math.max(at - 1, 0),
      Home: 0,
      End: reads.length - 1,
    };
    const next = reads[to[event.key] ?? -1];
    if (!next) return;
    event.preventDefault();
    pick(next.id);
    // Focus follows the pick once the new tab has its tabindex.
    requestAnimationFrame(() =>
      rail.current
        ?.querySelector<HTMLElement>(`[data-read-id="${next.id}"]`)
        ?.focus(),
    );
  };
  return (
    <div className="rl-rail" ref={rail}>
      <div
        className="rl-track"
        role="tablist"
        aria-label="Reads"
        aria-orientation="horizontal"
        tabIndex={-1}
        onKeyDown={onKeyDown}
        style={{ "--reads": reads.length }}
      >
        {reads.map((read) => {
          const picked = read.id === pickedId;
          const caption = readCaption(read);
          return (
            <button
              key={read.id}
              type="button"
              role="tab"
              className={`rl-read is-${read.outcome}${picked ? " is-picked" : ""}`}
              aria-selected={picked}
              aria-controls={panelId}
              aria-label={readName(read)}
              tabIndex={picked ? 0 : -1}
              data-read-id={read.id}
              data-testid="reading-log-read"
              onClick={() => pick(read.id)}
            >
              <Ribbon read={read} />
              <span className="rl-caption" aria-hidden="true">
                <span className="rl-title">{caption.title}</span>
                <span className="rl-outcome">{caption.outcome}</span>
                <span className="rl-date">{caption.start}</span>
                {caption.end && <span className="rl-date">{caption.end}</span>}
                <span className="rl-time">{caption.time}</span>
              </span>
            </button>
          );
        })}
      </div>
    </div>
  );
}
