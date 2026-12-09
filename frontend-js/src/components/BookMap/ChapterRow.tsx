import type { ReactNode } from "react";
import type { HighlightColor } from "../../api";
import { classes } from "../../classes";
import { ChevronDownGlyph } from "../Glyphs/Glyphs";
import { MixBar } from "./MapControls";

type ChapterRowProps = {
  /** The row's anchor, for a jump from the map. */
  anchor: string;
  /** "Ch. 3", or nothing for the unplaced group. */
  short: string | null;
  title: string;
  readingNow: boolean;
  faces?: ReactNode;
  colors: readonly HighlightColor[];
  /** What the row's count says: "9", "4 matches". */
  count: string;
  open: boolean;
  onToggle: () => void;
  testId?: string;
  /** The open row's cards; only an open row renders them. */
  children: ReactNode;
};

/** One chapter's header (its number and name, Reading now, who wrote in it, its colours and count) over its cards. */
export function ChapterRow({
  anchor,
  short,
  title,
  readingNow,
  faces,
  colors,
  count,
  open,
  onToggle,
  testId,
  children,
}: ChapterRowProps) {
  return (
    <div className="bm-row" data-chapter={anchor} data-testid={testId}>
      <button
        type="button"
        className={classes("bm-row-head", open && "is-open")}
        aria-expanded={open}
        onClick={onToggle}
      >
        <ChevronDownGlyph size={12} />
        <span className="bm-row-name">
          {(short || readingNow) && (
            <span className="bm-row-num">
              {short}
              {readingNow && <span className="bm-row-now">Reading now</span>}
            </span>
          )}
          <span className="bm-row-title">{title}</span>
        </span>
        <span className="bm-row-end">
          {faces}
          <MixBar colors={colors} />
          <span className="bm-row-count">{count}</span>
        </span>
      </button>
      {open && <div className="bm-row-body">{children}</div>}
    </div>
  );
}
