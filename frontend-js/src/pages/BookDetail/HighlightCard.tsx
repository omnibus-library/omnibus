import { useRef, useState } from "react";
import { flushSync } from "react-dom";
import type { BookDetail, Highlight, HighlightColor } from "../../api";
import { Button, ButtonLink } from "../../components/Button/Button";
import {
  ColorChips,
  HIGHLIGHT_COLORS,
} from "../../components/ColorChips/ColorChips";
import { CopyButton } from "../../components/CopyButton/CopyButton";
import {
  DownloadGlyph,
  MoreGlyph,
  RotateGlyph,
} from "../../components/Glyphs/Glyphs";
import { Sheet } from "../../components/Sheet/Sheet";
import { formatLongDate } from "../../format";
import { highlightLocator, readerDeepLink } from "./highlightAnchors";
import { MenuButton } from "./MenuButton";
import { RenderedMarkdown } from "./RenderedMarkdown";
import type { Chapter } from "./readout";

type CardProps = {
  book: BookDetail;
  highlight: Highlight;
  chapters: readonly Chapter[];
  /** A touch screen has no hover to bring the tools out, so one ⋯ button opens them in a sheet. */
  coarse: boolean;
  onSaveImage: (h: Highlight) => void;
  onDelete: (h: Highlight) => void;
  onRecolor: (h: Highlight, color: HighlightColor) => void;
  /** Opens the sheet of actions; `quoteCard` is what its Quote card runs once the sheet has gone. */
  onActions: (h: Highlight, quoteCard: () => void) => void;
};

const titled = (color: string) =>
  color.charAt(0).toUpperCase() + color.slice(1);

/**
 * A passage on a card that turns over to its shareable face, where "Save image…" opens the quote card editor.
 * "Open in book" is always shown; Quote card, Copy and a menu of recolour and delete come out on hover or focus.
 */
export function HighlightCard({
  book,
  highlight,
  chapters,
  coarse,
  onSaveImage,
  onDelete,
  onRecolor,
  onActions,
}: CardProps) {
  const { anchor, color, note, noteHtml, text } = highlight;
  const locator = anchor && highlightLocator(anchor, chapters);
  const date = formatLongDate(highlight.createdAt);
  const author = book.authors[0];
  const [flipped, setFlipped] = useState(false);
  const front = useRef<HTMLDivElement>(null);
  const back = useRef<HTMLDivElement>(null);
  // The hidden face is inert and cannot take focus until it is the live one, so focus
  // follows the card only after React has rendered the turn.
  const turn = (toBack: boolean) => {
    flushSync(() => setFlipped(toBack));
    (toBack ? back : front).current
      ?.querySelector<HTMLElement>("[data-flip]")
      ?.focus();
  };
  // A passage saved before the text column has none to put on a card.
  const noText = text === null;
  return (
    <li
      className={flipped ? "bp-quote is-flipped" : "bp-quote"}
      data-testid="highlight-card"
      data-color={color}
      data-highlight-id={highlight.id}
      // Not a tab stop: a jump from the map puts focus on the card it lands on.
      tabIndex={-1}
    >
      <div className="bp-quote-inner">
        <div
          ref={front}
          className="bp-quote-face bp-quote-front"
          data-testid="highlight-front"
          inert={flipped}
        >
          <blockquote>{text ?? "(highlighted passage)"}</blockquote>
          {note && (
            <div className="bp-quote-note" data-testid="highlight-note">
              <RenderedMarkdown html={noteHtml} md={note} />
            </div>
          )}
          <p className="bp-quote-meta" data-testid="highlight-meta">
            {locator ? `${locator} · ${date}` : date}
          </p>
          <div className="bp-quote-actions">
            {anchor && (
              <ButtonLink
                to={readerDeepLink(highlight.bookUuid, anchor)}
                variant="ghost"
                size="sm"
                data-testid="highlight-open"
              >
                Open in book
              </ButtonLink>
            )}
            {coarse ? (
              <Button
                variant="ghost"
                size="sm"
                className="bp-quote-more"
                data-flip
                aria-label="Highlight actions"
                aria-haspopup="dialog"
                onClick={() => onActions(highlight, () => turn(true))}
              >
                <MoreGlyph />
              </Button>
            ) : (
              <div className="bp-quote-tools">
                <Button
                  variant="ghost"
                  size="sm"
                  data-flip
                  data-testid="highlight-quote"
                  disabled={noText}
                  onClick={() => turn(true)}
                >
                  Quote card
                </Button>
                <CopyButton
                  text={text ?? ""}
                  label="Copy"
                  testId="highlight-copy"
                  disabled={noText}
                />
                <MenuButton
                  className="btn ghost sm bp-quote-more"
                  ariaLabel="Highlight actions"
                  menuLabel="Highlight actions"
                  radio
                  checkBesideIcon
                  items={[
                    ...HIGHLIGHT_COLORS.map((swatch) => ({
                      label: titled(swatch),
                      testId: `highlight-recolor-${swatch}`,
                      checked: swatch === color,
                      icon: (
                        <span className="rd-chip-dot" data-color={swatch} />
                      ),
                      onSelect: () => onRecolor(highlight, swatch),
                    })),
                    {
                      label: "Delete",
                      testId: "highlight-delete",
                      danger: true,
                      onSelect: () => onDelete(highlight),
                    },
                  ]}
                >
                  <MoreGlyph />
                </MenuButton>
              </div>
            )}
          </div>
        </div>
        <div
          ref={back}
          className="bp-quote-face bp-quote-back"
          data-testid="highlight-back"
          inert={!flipped}
        >
          <p className="bp-qc-text">{text}</p>
          <p className="bp-qc-cite">
            <strong>{book.title}</strong>
            {author && ` · ${author}`}
          </p>
          <div className="bp-qc-actions">
            <Button size="sm" onClick={() => onSaveImage(highlight)}>
              <DownloadGlyph />
              Save image…
            </Button>
            <Button size="sm" data-flip onClick={() => turn(false)}>
              <RotateGlyph />
              Flip back
            </Button>
          </div>
        </div>
      </div>
    </li>
  );
}

/**
 * A touch screen's actions for one highlight, in a sheet over the page rather than in its card, whose
 * 3D turn would otherwise be what a fixed sheet measures itself against. Quote card and Delete go
 * through `onLeave`, which runs them once the sheet has gone, so neither fights its return of focus.
 */
export function ActionsSheet({
  highlight,
  closing,
  onDismiss,
  onClosed,
  onLeave,
  onQuoteCard,
  onDelete,
  onRecolor,
}: {
  highlight: Highlight;
  closing: boolean;
  onDismiss: () => void;
  onClosed: () => void;
  /** Closes the sheet, then runs `then` (none for a recolour, which has nothing left to do). */
  onLeave: (then?: () => void) => void;
  onQuoteCard: () => void;
  onDelete: (h: Highlight) => void;
  onRecolor: (h: Highlight, color: HighlightColor) => void;
}) {
  const noText = highlight.text === null;
  return (
    <Sheet
      label="Highlight actions"
      testId="highlight-actions-sheet"
      compact
      closing={closing}
      onDismiss={onDismiss}
      onClosed={onClosed}
    >
      <div className="hl-sheet">
        <Button
          variant="ghost"
          disabled={noText}
          onClick={() => onLeave(onQuoteCard)}
        >
          Quote card
        </Button>
        <CopyButton
          text={highlight.text ?? ""}
          label="Copy"
          testId="highlight-sheet-copy"
          disabled={noText}
        />
        {/* biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the chips never reset */}
        <div className="hl-sheet-colours" role="group" aria-label="Recolour">
          <ColorChips
            active={highlight.color}
            name={(swatch) => `Recolour ${swatch}`}
            onPick={(swatch) => {
              onRecolor(highlight, swatch);
              onLeave();
            }}
          />
        </div>
        <Button
          variant="danger"
          onClick={() => onLeave(() => onDelete(highlight))}
        >
          Delete
        </Button>
      </div>
    </Sheet>
  );
}
