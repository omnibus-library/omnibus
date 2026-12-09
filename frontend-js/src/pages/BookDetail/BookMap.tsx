import type { Highlight } from "../../api";
import { classes } from "../../classes";
import type { BookMap as BookMapData, ReaderMark } from "./bookMap";
import { colorMix } from "./bookMap";

/** Up to this many columns every one is numbered; past it only the first and last are. */
const NUMBER_EVERY_COLUMN_UP_TO = 12;

/** The whole book as columns, each as wide as its share, marked with its highlights and the reader's place. */
export function BookMap({
  map,
  mark,
}: {
  map: BookMapData;
  mark: ReaderMark | null;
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
          <span className="bm-plate" aria-hidden="true">
            {map.marks === "dots" ? (
              column.highlights.map((h) => (
                <span
                  key={h.id}
                  className="bm-dot"
                  data-testid="map-dot"
                  data-color={h.color}
                />
              ))
            ) : (
              <Bar
                highlights={column.highlights}
                share={column.highlights.length / busiest}
              />
            )}
          </span>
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
      {colorMix(highlights).map(({ color, count }) => (
        <span
          key={color}
          className="bm-seg"
          data-color={color}
          style={{ flexGrow: count }}
        />
      ))}
    </span>
  );
}
