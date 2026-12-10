import type { CSSProperties } from "react";
import type { ClubPerson, Highlight } from "../../api";
import { classes } from "../../classes";
import { ChevronDownGlyph } from "../../components/Glyphs/Glyphs";
import { MenuButton } from "../../components/MoreMenu/MenuButton";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { count } from "../../format";
import {
  type BookMap,
  chapterLabel,
  colorMix,
  columnAuthors,
  type Noun,
  numberedColumns,
  type ReaderMark,
} from "./bookMap";
import { memberTint } from "./memberTint";

/** Past this many columns the map drops its columns' minimum width, since they could no longer all fit. */
const DENSE_FROM_COLUMNS = 40;
/** A match bar's height in px: a step per match, up to the plate. */
const matchBarHeight = (hits: number) => Math.min(86, 8 + 7 * hits);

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

/** The most avatars a column stacks before the rest become "+N". */
const MOST_FACES = 3;

/** Other readers' avatars, overlapping, at most three and then "+N", named for how many there are. */
export function AvatarStack({
  people,
  named = true,
}: {
  people: readonly ClubPerson[];
  /** False inside something that already names it, or on a map that is only decoration. */
  named?: boolean;
}) {
  if (people.length === 0) return null;
  const more = people.length - MOST_FACES;
  return (
    <span
      className="bm-faces"
      data-testid="map-faces"
      {...(named
        ? {
            role: "img",
            "aria-label": `Notes from ${count(people.length, "club member")}`,
          }
        : { "aria-hidden": true })}
    >
      {people.slice(0, MOST_FACES).map((p) => (
        <UserAvatar
          key={p.id}
          user={p}
          className="bm-av"
          photoClassName="bm-av-photo"
          style={memberTint(p)}
        />
      ))}
      {more > 0 && <span className="bm-faces-more">+{more}</span>}
    </span>
  );
}

const NO_AUTHORS: ReadonlyMap<number, ClubPerson> = new Map();

/**
 * The whole book as columns, each as wide as its share, marked with its highlights and the reader's place, and
 * with the avatars of whoever wrote the other readers' notes in it. A column with anything in it is a button
 * that jumps to its chapter when `onJump` is given; without it they are decoration. While searching, `matches`
 * counts each column's matches: it shows the count, and dims and disables the rest.
 */
export function BookMapView({
  map,
  mark,
  onJump,
  matches,
  authors = NO_AUTHORS,
  noun = "highlight",
  selecting = false,
}: {
  map: BookMap;
  mark: ReaderMark | null;
  onJump?: (column: number) => void;
  /** Column index to its match count, with no entry for a column without one; `null` when not searching. */
  matches: ReadonlyMap<number, number> | null;
  /** Other readers' notes' authors, by highlight id. */
  authors?: ReadonlyMap<number, ClubPerson>;
  noun?: Noun;
  /** In select mode a column ticks its chapter's highlights rather than jumping to it. */
  selecting?: boolean;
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
            style={
              {
                flexGrow: column.weight,
                ...(hits > 0 && { "--hit": `${matchBarHeight(hits)}px` }),
              } as CSSProperties
            }
            data-testid="map-column"
          >
            <Plate
              column={column}
              marks={map.marks}
              busiest={busiest}
              name={`${selecting ? "Select " : ""}${chapterLabel(
                column.title,
                matches ? hits : column.highlights.length,
                noun,
              )}`}
              hits={matches ? hits : null}
              onJump={onJump && !dim ? () => onJump(column.index) : undefined}
            />
            <AvatarStack
              people={columnAuthors(column, authors)}
              named={onJump !== undefined}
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
              <span className="bm-here" aria-hidden="true" />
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

/**
 * A column's marks: a dot per highlight or a bar scaled to the busiest column, or while searching a bar sized by
 * its matches; a button called `name` when `onJump` is given.
 */
function Plate({
  column,
  marks,
  busiest,
  name,
  hits,
  onJump,
}: {
  column: BookMap["columns"][number];
  marks: BookMap["marks"];
  busiest: number;
  name: string;
  /** While searching, the column's match count; `null` otherwise. */
  hits: number | null;
  onJump: (() => void) | undefined;
}) {
  const n = column.highlights.length;
  const drawn =
    hits !== null && hits > 0 ? (
      <span
        className="bm-hit"
        data-testid="map-hit"
        style={{ height: matchBarHeight(hits) }}
      />
    ) : marks === "dots" ? (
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
  // A chapter holding only other readers' notes still has somewhere to jump to.
  if (!onJump || n + column.notes.length === 0)
    return (
      <span className="bm-plate" aria-hidden="true">
        {drawn}
      </span>
    );
  return (
    <button
      type="button"
      className="bm-plate"
      aria-label={name}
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
        .filter((c) => c.highlights.length + c.notes.length > 0)
        .map((c) => ({
          label: c.title,
          note:
            c.highlights.length > 0 ? String(c.highlights.length) : undefined,
          testId: `jump-chapter-${c.index}`,
          onSelect: () => onJump(c.index),
        }))}
    >
      Jump to chapter
      <ChevronDownGlyph />
    </MenuButton>
  );
}
