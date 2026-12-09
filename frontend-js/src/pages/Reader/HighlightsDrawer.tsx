import { useState } from "react";
import type { Highlight, HighlightColor } from "../../api";
import { classes } from "../../classes";
import { Loading } from "../../components/Loading/Loading";
import { RenderedMarkdown } from "../BookDetail/RenderedMarkdown";
import {
  type AnnotationBridge,
  HIGHLIGHT_COLORS,
  type HighlightList,
} from "./annotations";
import { DrawerShell } from "./DrawerShell";
import {
  AudienceTag,
  PickRow,
  SelectToggle,
  ShareBar,
  type Sharing,
  useSelectMode,
} from "./ShareHighlights";

type HighlightsDrawerProps = {
  highlights: HighlightList;
  /** The viewer the rows jump into; epub.js or PDF.js. */
  bridge: AnnotationBridge;
  onRecolor: (highlight: Highlight, color: HighlightColor) => void;
  onDelete: (highlight: Highlight) => void;
  onQuote: (highlight: Highlight) => void;
  onEditNote: (highlight: Highlight) => void;
  onClose: () => void;
  /** Select mode and who sees each passage; left out where passages can't be shared. */
  sharing?: Sharing;
};

type RowProps = Omit<
  HighlightsDrawerProps,
  "highlights" | "onClose" | "sharing"
> & {
  highlight: Highlight;
  onJump: (anchor: string) => void;
  /** Names the club a passage is shared with; the row shows who sees it only when given. */
  named?: Sharing["named"];
};

/** One passage: its quote, which jumps there, the recolor swatches and the row actions. */
export function HighlightRow({
  highlight,
  bridge,
  onRecolor,
  onDelete,
  onQuote,
  onEditNote,
  onJump,
  named,
}: RowProps) {
  const { anchor, color, note, noteHtml, text } = highlight;
  return (
    <div
      className="rd-hl-row"
      data-testid="reader-highlight-row"
      style={{ borderLeftColor: `var(--hl-${color})` }}
    >
      <button
        type="button"
        className="rd-hl-quote"
        // A row with no anchor, such as a Kobo's, or one this viewer can't show has nowhere to jump; the quote still shows.
        disabled={anchor === null || !bridge.canNavigate(anchor)}
        onClick={() => anchor !== null && onJump(anchor)}
      >
        {`“${text ?? "(highlighted passage)"}”`}
      </button>
      {named && <AudienceTag choice={highlight.audience} named={named} />}
      {note !== null && (
        <div className="rd-hl-note">
          <RenderedMarkdown html={noteHtml} md={note} />
        </div>
      )}
      <div className="rd-hl-swatches" data-testid="reader-highlight-swatches">
        {HIGHLIGHT_COLORS.map((swatch) => (
          <button
            key={swatch}
            type="button"
            className={classes("rd-hl-swatch", swatch === color && "on")}
            data-color={swatch}
            data-testid={`reader-highlight-recolor-${swatch}`}
            aria-label={`Recolor ${swatch}`}
            aria-pressed={swatch === color}
            onClick={() => onRecolor(highlight, swatch)}
          />
        ))}
      </div>
      <div className="rd-hl-actions">
        <button
          type="button"
          className="rd-act sm"
          data-testid="highlight-note"
          onClick={() => onEditNote(highlight)}
        >
          {note === null ? "Add note" : "Edit note"}
        </button>
        <button
          type="button"
          className="rd-act sm"
          data-testid="highlight-quote"
          onClick={() => onQuote(highlight)}
        >
          Quote
        </button>
        {/* A highlight made before the text column was added has nothing to copy. */}
        <button
          type="button"
          className="rd-act sm"
          disabled={text === null}
          onClick={() => text !== null && bridge.copy(text)}
        >
          Copy
        </button>
        <button
          type="button"
          className="rd-act sm"
          data-testid="highlight-delete"
          onClick={() => onDelete(highlight)}
        >
          Delete
        </button>
      </div>
    </div>
  );
}

/** One filter chip per highlight color. */
export function ColorChips({
  active,
  onPick,
}: {
  active: HighlightColor | null;
  onPick: (color: HighlightColor) => void;
}) {
  return HIGHLIGHT_COLORS.map((color) => (
    <button
      key={color}
      type="button"
      className={classes("rd-chip", active === color && "on")}
      aria-label={`Filter ${color}`}
      aria-pressed={active === color}
      onClick={() => onPick(color)}
    >
      <span className="rd-chip-dot" data-color={color} />
    </button>
  ));
}

/** The highlights and notes drawer: every passage in the book, filterable by color, with its row actions. */
export function HighlightsDrawer({
  highlights,
  onClose,
  sharing,
  ...row
}: HighlightsDrawerProps) {
  const [filter, setFilter] = useState<HighlightColor | null>(null);
  const select = useSelectMode();
  const list = Array.isArray(highlights) ? highlights : null;
  const shown = (list ?? []).filter(
    (h) => filter === null || h.color === filter,
  );
  // The sharing props while select mode is on; select mode needs them.
  const picking = select.selecting ? sharing : undefined;
  return (
    <DrawerShell
      testId="reader-highlights-drawer"
      onClose={onClose}
      head={
        <h4 className="rd-drawer-title">
          {picking ? "Highlights" : "Highlights & notes"}{" "}
          {list && (
            <span className="rd-drawer-count">
              {picking
                ? `${select.picked.size} of ${list.length} selected`
                : list.length}
            </span>
          )}
        </h4>
      }
      actions={
        sharing &&
        list &&
        list.length > 0 && (
          <SelectToggle
            selecting={select.selecting}
            onStart={select.start}
            onDone={select.stop}
          />
        )
      }
    >
      <div className="rd-filter-row">
        <button
          type="button"
          className={classes("rd-chip", filter === null && "on")}
          aria-pressed={filter === null}
          onClick={() => setFilter(null)}
        >
          {list ? `All ${list.length}` : "All"}
        </button>
        <ColorChips active={filter} onPick={setFilter} />
      </div>
      <div className="rd-drawer-body">
        {highlights === "loading" ? (
          <Loading label="Loading highlights" />
        ) : highlights === "failed" ? (
          <div className="rd-drawer-empty" role="alert">
            Your highlights couldn’t be loaded.
          </div>
        ) : shown.length === 0 ? (
          <div className="rd-drawer-empty">No highlights yet.</div>
        ) : picking ? (
          shown.map((highlight) => (
            <PickRow
              key={highlight.id}
              highlight={highlight}
              checked={select.picked.has(highlight.id)}
              onToggle={() => select.toggle(highlight.id)}
              named={picking.named}
            />
          ))
        ) : (
          shown.map((highlight) => (
            <HighlightRow
              key={highlight.id}
              highlight={highlight}
              onJump={(anchor) => {
                row.bridge.navigate(anchor);
                onClose();
              }}
              named={sharing?.named}
              {...row}
            />
          ))
        )}
      </div>
      {picking && (
        <ShareBar
          sharing={picking}
          picked={select.picked}
          onShared={select.stop}
        />
      )}
    </DrawerShell>
  );
}
