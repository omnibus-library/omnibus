import type { Highlight } from "../../api";
import { classes } from "../../classes";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { MenuButton } from "../../components/MoreMenu/MenuButton";
import {
  type BookMap,
  chapterLabel,
  colorMix,
  numberedColumns,
  type ReaderMark,
} from "./bookMap";

/** Past this many columns the map drops its columns' minimum width, since they could no longer all fit. */
const DENSE_FROM_COLUMNS = 40;
/** The marker's label hangs off its line, rather than centring on it, this close to either end of the map. */
const MARKER_EDGE_SHARE = 14;

/** Which end of the map the reader's marker is close enough to that its label must not centre on it. */
function markerEdge(
  map: BookMap,
  mark: ReaderMark,
): "start" | "end" | undefined {
  const before = map.columns
    .slice(0, mark.column)
    .reduce((sum, c) => sum + c.weight, 0);
  const share =
    before + ((map.columns[mark.column]?.weight ?? 0) * mark.fill) / 100;
  if (share < MARKER_EDGE_SHARE) return "start";
  return share > 100 - MARKER_EDGE_SHARE ? "end" : undefined;
}

/**
 * The whole book as columns, each as wide as its share, marked with its highlights and the reader's place.
 * A column with highlights is a button that jumps to its chapter when `onJump` is given; without it they are decoration.
 * While searching, `matches` counts each column's matches: it shows the count, and dims and disables the rest.
 */
export function BookMapView({
  map,
  mark,
  onJump,
  matches,
}: {
  map: BookMap;
  mark: ReaderMark | null;
  onJump?: (column: number) => void;
  /** Column index to its match count, with no entry for a column without one; `null` when not searching. */
  matches: ReadonlyMap<number, number> | null;
}) {
  const busiest = Math.max(1, ...map.columns.map((c) => c.highlights.length));
  const numbered = numberedColumns(map.columns.map((c) => c.weight));
  return (
    // biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the map would have to reset
    <div
      className={classes(
        "bm",
        map.columns.length > DENSE_FROM_COLUMNS && "is-dense",
        matches && "is-searching",
      )}
      role="group"
      aria-label="Book map"
      data-testid="book-map"
      data-marks={map.marks}
    >
      {map.columns.map((column) => {
        const hits = matches?.get(column.index) ?? 0;
        const dim = matches !== null && hits === 0;
        return (
          <div
            key={column.index}
            className={classes(
              "bm-col",
              mark && column.index > mark.column && "is-ahead",
              dim && "is-dim",
            )}
            style={{ flexGrow: column.weight }}
            data-testid="map-column"
          >
            <Plate
              column={column}
              marks={map.marks}
              busiest={busiest}
              named={matches ? hits : column.highlights.length}
              onJump={onJump && !dim ? () => onJump(column.index) : undefined}
            />
            {hits > 0 && (
              <span
                className="bm-match"
                data-testid="map-match"
                aria-hidden="true"
              >
                {hits}
              </span>
            )}
            {numbered.has(column.index) && (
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
                data-edge={markerEdge(map, mark)}
                style={{ left: `${mark.fill}%` }}
              >
                <span className="bm-you-label">You · {mark.percent}%</span>
              </span>
            )}
          </div>
        );
      })}
    </div>
  );
}

/** A column's marks: a dot per highlight or a bar scaled to the busiest column; a button named for `named` highlights when `onJump` is given. */
function Plate({
  column,
  marks,
  busiest,
  named,
  onJump,
}: {
  column: BookMap["columns"][number];
  marks: BookMap["marks"];
  busiest: number;
  named: number;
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
      aria-label={chapterLabel(column.title, named)}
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
  map: BookMap;
  onJump: (column: number) => void;
}) {
  return (
    <MenuButton
      className="hl-pill"
      wrapClass="hl-jump"
      menuLabel="Jump to chapter"
      items={map.columns
        .filter((c) => c.highlights.length > 0)
        .map((c) => ({
          label: c.title,
          note: String(c.highlights.length),
          testId: `jump-chapter-${c.index}`,
          onSelect: () => onJump(c.index),
        }))}
    >
      Jump to chapter
      <ChevronDownGlyph />
    </MenuButton>
  );
}
