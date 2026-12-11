import { useState } from "react";
import type { BookUuid, Highlight, HighlightColor } from "../../api";
import { classes } from "../../classes";
import { Button } from "../../components/Button/Button";
import { ColorChips } from "../../components/ColorChips/ColorChips";
import { Loading } from "../../components/Loading/Loading";
import { plural } from "../../format";
import type { AnnotationBridge, HighlightList } from "./annotations";
import { BookmarkRow, useBookmarks } from "./BookmarksDrawer";
import { DrawerShell } from "./DrawerShell";
import { HighlightRow } from "./HighlightsDrawer";
import {
  PickRow,
  SelectToggle,
  ShareBar,
  type Sharing,
  useSelectMode,
} from "./ShareHighlights";

type Filter = "all" | "bookmarks" | HighlightColor;

type AnnotationsSheetProps = {
  uuid: BookUuid;
  /** Where "+ Bookmark" saves; `null` until the reader has a place. */
  position: string | null;
  label: string;
  highlights: HighlightList;
  bridge: AnnotationBridge;
  onRecolor: (highlight: Highlight, color: HighlightColor) => void;
  onDelete: (highlight: Highlight) => void;
  onQuote: (highlight: Highlight) => void;
  onEditNote: (highlight: Highlight) => void;
  onClose: () => void;
  /** Select mode and who sees each passage; left out where passages can't be shared. */
  sharing?: Sharing;
};

/** The phone's combined sheet: every bookmark, highlight and note, filtered by kind or color. */
export function AnnotationsSheet({
  uuid,
  position,
  label,
  highlights,
  bridge,
  onClose,
  sharing,
  ...row
}: AnnotationsSheetProps) {
  const { bookmarks, failed, adding, add, remove } = useBookmarks(uuid);
  const [filter, setFilter] = useState<Filter>("all");
  const select = useSelectMode();
  // The sharing props while select mode is on: bookmarks step aside, since only passages are shared.
  const picking = select.selecting ? sharing : undefined;
  const list = Array.isArray(highlights) ? highlights : null;
  const showMarks = !picking && (filter === "all" || filter === "bookmarks");
  const showPassages = picking !== undefined || filter !== "bookmarks";
  const marks = showMarks ? (bookmarks ?? []) : [];
  // In select mode the Bookmarks filter still lists every passage, since passages are what's picked.
  const passages = showPassages
    ? (list ?? []).filter(
        (h) => filter === "all" || filter === "bookmarks" || h.color === filter,
      )
    : [];
  const jump = (anchor: string) => {
    bridge.navigate(anchor);
    onClose();
  };

  return (
    <DrawerShell
      testId="reader-annotations-drawer"
      onClose={onClose}
      head={
        <h4 className="rd-drawer-title">
          {picking ? "Highlights" : "Annotations"}{" "}
          {picking && list ? (
            <span className="rd-drawer-count">
              {`${select.picked.size} of ${list.length} selected`}
            </span>
          ) : (
            list &&
            bookmarks && (
              <span className="rd-drawer-count">
                {`${list.length} highlight${plural(list.length)}`} ·{" "}
                {`${bookmarks.length} bookmark${plural(bookmarks.length)}`}
              </span>
            )
          )}
        </h4>
      }
      actions={
        <>
          {sharing && list && list.length > 0 && (
            <SelectToggle
              selecting={select.selecting}
              onStart={select.start}
              onDone={select.stop}
            />
          )}
          {!picking && (
            <Button
              size="sm"
              data-testid="reader-annotations-add"
              disabled={position === null || bookmarks === null || adding}
              onClick={() => position !== null && add(position, label)}
            >
              + Bookmark
            </Button>
          )}
        </>
      }
    >
      <div className="rd-filter-row">
        <button
          type="button"
          className={classes("rd-chip", filter === "all" && "on")}
          aria-pressed={filter === "all"}
          onClick={() => setFilter("all")}
        >
          All
        </button>
        <button
          type="button"
          className={classes("rd-chip", filter === "bookmarks" && "on")}
          data-testid="annotations-filter-bookmarks"
          aria-pressed={filter === "bookmarks"}
          onClick={() => setFilter("bookmarks")}
        >
          Bookmarks
        </button>
        <span className="rd-filter-div" />
        <ColorChips
          active={filter === "all" || filter === "bookmarks" ? null : filter}
          onPick={setFilter}
        />
      </div>
      <div className="rd-drawer-body">
        {showMarks && failed && (
          <div className="rd-drawer-empty" role="alert">
            Your bookmarks couldn’t be loaded.
          </div>
        )}
        {showMarks && !failed && bookmarks === null && (
          <Loading label="Loading bookmarks" />
        )}
        {marks.map((bookmark) => (
          <BookmarkRow
            key={`bm-${bookmark.id}`}
            sheet
            bookmark={bookmark}
            bridge={bridge}
            onNavigate={jump}
            onDelete={remove}
          />
        ))}
        {showPassages && highlights === "failed" && (
          <div className="rd-drawer-empty" role="alert">
            Your highlights couldn’t be loaded.
          </div>
        )}
        {showPassages && highlights === "loading" && (
          <Loading label="Loading highlights" />
        )}
        {passages.map((highlight) =>
          picking ? (
            <PickRow
              key={highlight.id}
              highlight={highlight}
              checked={select.picked.has(highlight.id)}
              onToggle={() => select.toggle(highlight.id)}
              named={picking.named}
            />
          ) : (
            <HighlightRow
              key={highlight.id}
              highlight={highlight}
              bridge={bridge}
              onJump={jump}
              named={sharing?.named}
              {...row}
            />
          ),
        )}
        {(!showMarks || bookmarks) &&
          (!showPassages || list) &&
          marks.length === 0 &&
          passages.length === 0 && (
            <div className="rd-drawer-empty">
              Nothing here yet. Highlight a passage or tap + Bookmark to save
              your place.
            </div>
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
