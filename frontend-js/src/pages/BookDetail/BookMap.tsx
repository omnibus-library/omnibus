import { useState } from "react";
import type { Highlight } from "../../api";
import { classes } from "../../classes";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { MoreMenu } from "../../components/MoreMenu/MoreMenu";
import { plural } from "../../format";
import type { BookMap as BookMapData, ReaderMark } from "./bookMap";
import { colorMix } from "./bookMap";

/** Up to this many columns every one is numbered; past it only the first and last are. */
const NUMBER_EVERY_COLUMN_UP_TO = 12;

/**
 * The whole book as columns, each as wide as its share, marked with its highlights and the reader's place.
 * A column with highlights is a button that jumps to its chapter; on a phone they are decoration, and `JumpToChapter` jumps.
 */
export function BookMap({
  map,
  mark,
  phone,
  onJump,
}: {
  map: BookMapData;
  mark: ReaderMark | null;
  phone: boolean;
  onJump: (column: number) => void;
}) {
  const busiest = Math.max(1, ...map.columns.map((c) => c.highlights.length));
  const last = map.columns.length - 1;
  const everyNumber = map.columns.length <= NUMBER_EVERY_COLUMN_UP_TO;
  return (
    <div className="bm" data-testid="book-map" data-marks={map.marks}>
      {map.columns.map((column) => (
        <div
          key={column.index}
          className={classes(
            "bm-col",
            mark && column.index > mark.column && "is-ahead",
          )}
          style={{ flexGrow: column.weight }}
          data-testid="map-column"
        >
          <Plate
            column={column}
            marks={map.marks}
            busiest={busiest}
            onJump={phone ? undefined : () => onJump(column.index)}
          />
          {(everyNumber || column.index === 0 || column.index === last) && (
            <span
              className="bm-num"
              data-testid="map-number"
              aria-hidden="true"
            >
              {column.index + 1}
            </span>
          )}
          {mark?.column === column.index && (
            <span
              className="bm-you"
              data-testid="map-marker"
              style={{ left: `${mark.fill}%` }}
            >
              <span className="bm-you-label">You · {mark.percent}%</span>
            </span>
          )}
        </div>
      ))}
    </div>
  );
}

/** A column's marks: a dot per highlight or a bar scaled to the busiest column; a button when `onJump` is given. */
function Plate({
  column,
  marks,
  busiest,
  onJump,
}: {
  column: BookMapData["columns"][number];
  marks: BookMapData["marks"];
  busiest: number;
  onJump: (() => void) | undefined;
}) {
  const n = column.highlights.length;
  const drawn =
    marks === "dots" ? (
      column.highlights.map((h) => (
        <span
          key={h.id}
          className="bm-dot"
          data-testid="map-dot"
          data-color={h.color}
        />
      ))
    ) : (
      <Bar highlights={column.highlights} share={n / busiest} />
    );
  if (!onJump || n === 0)
    return (
      <span className="bm-plate" aria-hidden="true">
        {drawn}
      </span>
    );
  return (
    <button
      type="button"
      className="bm-plate"
      aria-label={`${column.title}, ${n} highlight${plural(n)}`}
      onClick={onJump}
    >
      {drawn}
    </button>
  );
}

/** A column's highlights as one bar, `share` of the plate high, split by colour. */
function Bar({
  highlights,
  share,
}: {
  highlights: readonly Highlight[];
  share: number;
}) {
  if (highlights.length === 0) return null;
  return (
    <span
      className="bm-bar"
      data-testid="map-bar"
      style={{ height: `${share * 100}%` }}
    >
      <ColorSegments highlights={highlights} />
    </span>
  );
}

/** One segment per colour present, each as large as its share of `highlights`. */
export function ColorSegments({
  highlights,
}: {
  highlights: readonly Highlight[];
}) {
  return colorMix(highlights).map(({ color, count }) => (
    <span
      key={color}
      className="hl-seg"
      data-testid="color-segment"
      data-color={color}
      style={{ flexGrow: count }}
    />
  ));
}

/** The phone's stand-in for the map's buttons: a menu of the chapters with highlights. */
export function JumpToChapter({
  map,
  onJump,
}: {
  map: BookMapData;
  onJump: (column: number) => void;
}) {
  const [open, setOpen] = useState(false);
  return (
    <div className="shd-more hl-jump">
      <button
        type="button"
        className="hl-pill"
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={() => setOpen(!open)}
      >
        Jump to chapter
        <ChevronDownGlyph />
      </button>
      {open && (
        <MoreMenu
          label="Jump to chapter"
          onClose={() => setOpen(false)}
          items={map.columns
            .filter((c) => c.highlights.length > 0)
            .map((c) => ({
              label: c.title,
              note: String(c.highlights.length),
              testId: `jump-chapter-${c.index}`,
              onSelect: () => onJump(c.index),
            }))}
        />
      )}
    </div>
  );
}
