import type { HighlightColor, User } from "../../api";
import { classes } from "../../classes";
import { plural } from "../../format";
import { HIGHLIGHT_COLORS } from "../ColorChips/ColorChips";
import { UserAvatar } from "../UserAvatar/UserAvatar";
import { type MapColumn, type MapNote, mapMode } from "./bookMap";
import "./BookMap.css";

type Person = Pick<User, "id" | "name" | "hasAvatar">;

/** A column as the map draws it: the notes shown in it, and who else wrote them. */
export type MapColumnView = {
  column: MapColumn;
  notes: Pick<MapNote, "id" | "color">[];
  /** Other readers with notes in the column, for its avatars. */
  people: Person[];
};

/** Up to three overlapping avatars, then "+N", named for how many readers they stand for. */
export function AvatarStack({
  people,
  label = true,
}: {
  people: readonly Person[];
  /** False inside something that already names the stack. */
  label?: boolean;
}) {
  if (people.length === 0) return null;
  const more = people.length - 3;
  return (
    <span
      className="bm-faces"
      {...(label
        ? {
            role: "img",
            "aria-label": `Notes from ${people.length} club member${plural(people.length)}`,
          }
        : { "aria-hidden": true })}
    >
      {people.slice(0, 3).map((p) => (
        <UserAvatar
          key={p.id}
          user={p}
          className="bm-av"
          photoClassName="bm-av-photo"
        />
      ))}
      {more > 0 && <span className="bm-faces-more">+{more}</span>}
    </span>
  );
}

const byColour = (colors: readonly HighlightColor[]) =>
  HIGHLIGHT_COLORS.map(
    (c) => [c, colors.filter((x) => x === c).length] as const,
  ).filter(([, n]) => n > 0);

/** One column's marks: a dot per note, or a bar as tall as its share of the busiest column, split by colour. */
function Marks({
  notes,
  mode,
  busiest,
}: {
  notes: Pick<MapNote, "id" | "color">[];
  mode: "dots" | "bars";
  busiest: number;
}) {
  if (notes.length === 0) return null;
  if (mode === "dots")
    return (
      <span className="bm-dots">
        {notes.map((n) => (
          <span
            key={n.id}
            className="bm-dot"
            style={{ background: `var(--hl-${n.color})` }}
          />
        ))}
      </span>
    );
  return (
    <span
      className="bm-bar"
      style={{ height: `${(notes.length / busiest) * 100}%` }}
    >
      {byColour(notes.map((n) => n.color)).map(([c, n]) => (
        <span key={c} style={{ flexGrow: n, background: `var(--hl-${c})` }} />
      ))}
    </span>
  );
}

type BookMapProps = {
  columns: MapColumnView[];
  /** While searching, each column shows its count and the empty ones dim. */
  searching: boolean;
  /** "You · N%", in the column holding the reader's place. */
  marker: { column: number; percent: number } | null;
  /** On a phone the map only shows; "Jump to chapter" does the jumping. */
  decorative: boolean;
  /** What a column's count counts: "note", "highlight". */
  unit: string;
  onJump: (column: number) => void;
};

/** The whole book as one row of columns, each sized by its share of the book and marked with its notes. */
export function BookMap({
  columns,
  searching,
  marker,
  decorative,
  unit,
  onJump,
}: BookMapProps) {
  const counts = columns.map((c) => c.notes.length);
  const mode = mapMode(counts);
  const busiest = Math.max(1, ...counts);
  const first = columns[0]?.column;
  const last = columns.at(-1)?.column;
  return (
    <div
      className={classes("bm-map", searching && "is-searching")}
      data-testid="book-map"
      data-mode={mode}
      {...(decorative
        ? { "aria-hidden": true }
        : { role: "group", "aria-label": "Book map" })}
    >
      <div className="bm-cols">
        {columns.map(({ column, notes, people }) => {
          const n = notes.length;
          const name = searching
            ? `${column.name}, ${n} match${n === 1 ? "" : "es"}`
            : `${column.name}, ${n} ${unit}${plural(n)}`;
          const here = marker?.column === column.index;
          const span = column.end - column.start;
          const at =
            here && span > 0
              ? Math.min(Math.max((marker.percent - column.start) / span, 0), 1)
              : 0.5;
          const body = (
            <>
              {searching && n > 0 && <span className="bm-count">{n}</span>}
              <Marks notes={notes} mode={mode} busiest={busiest} />
            </>
          );
          return (
            <div
              key={column.index}
              className={classes(
                "bm-col",
                n > 0 && "has-notes",
                searching && n === 0 && "is-dim",
              )}
              style={{ flexGrow: column.weight }}
              data-testid="book-map-column"
            >
              {!searching && (
                <AvatarStack people={people} label={!decorative} />
              )}
              {decorative ? (
                <span className="bm-col-plate">{body}</span>
              ) : (
                <button
                  type="button"
                  className="bm-col-plate"
                  aria-label={name}
                  disabled={searching && n === 0}
                  onClick={() => onJump(column.index)}
                >
                  {body}
                </button>
              )}
              {here && (
                <span
                  className="bm-marker"
                  style={{ left: `${at * 100}%` }}
                  data-testid="book-map-marker"
                >
                  <span className="bm-marker-label">
                    {decorative
                      ? `${Math.round(marker.percent)}%`
                      : `You · ${Math.round(marker.percent)}%`}
                  </span>
                </span>
              )}
            </div>
          );
        })}
      </div>
      {first && last && (
        <div className="bm-axis" aria-hidden="true">
          <span>{first.short}</span>
          {last !== first && <span>{last.index + 1}</span>}
        </div>
      )}
    </div>
  );
}

/** The phone's way to a chapter: a menu of the chapters with notes. */
export function JumpToChapter({
  columns,
  onJump,
}: {
  columns: MapColumnView[];
  onJump: (column: number) => void;
}) {
  const shown = columns.filter((c) => c.notes.length > 0);
  if (shown.length === 0) return null;
  return (
    <label className="bm-jump">
      <span>Jump to chapter</span>
      <select
        value=""
        onChange={(e) => {
          if (e.target.value !== "") onJump(Number(e.target.value));
        }}
      >
        <option value="" disabled>
          Choose…
        </option>
        {shown.map(({ column, notes }) => (
          <option key={column.index} value={column.index}>
            {column.short === column.title
              ? column.title
              : `${column.short} · ${column.title}`}{" "}
            ({notes.length})
          </option>
        ))}
      </select>
    </label>
  );
}
