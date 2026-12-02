import { useMemo, useRef } from "react";
import type { BookUuid } from "../../api";
import { CopyGlyph, DownloadGlyph } from "../Glyphs/Glyphs";
import "./QuoteCard.css";
import { cardSize } from "./cardCanvas";
import {
  CardHead,
  CardLookControls,
  useCardLook,
  usePaintedPreview,
} from "./CardEditor";
import {
  copyQuoteCardImage,
  exportQuoteCard,
  paintQuoteCard,
  shareQuoteCard,
} from "./quoteCanvas";
import { collapse } from "./quoteStyle";

type QuoteCardProps = {
  text: string;
  author: string;
  /** The book's title, under the author. */
  subtitle: string;
  /** The book the passage is from, whose cover offers gradients. */
  uuid: BookUuid;
  /** The book's `oklch(L C H)` accent; null falls back to the house tone. */
  accent: string | null;
  onClose: () => void;
};

/** The quote-card editor: a live canvas preview, its look controls, and download, copy and share. */
export function QuoteCard({
  text,
  author,
  subtitle,
  uuid,
  accent,
  onClose,
}: QuoteCardProps) {
  const lookState = useCardLook(accent);
  const { look } = lookState;
  const drawing = useMemo(
    () => ({ ...look, text, author, subtitle }),
    [look, text, author, subtitle],
  );
  const preview = useRef<HTMLCanvasElement>(null);
  usePaintedPreview(preview, drawing, paintQuoteCard);
  return (
    <>
      <CardHead
        kicker="From your highlight"
        title="Make a quote card"
        onClose={onClose}
      />
      <div className="rd-drawer-body">
        <canvas
          ref={preview}
          className="rd-quote-card"
          data-testid="quote-preview"
          role="img"
          aria-label={`Quote card preview: ${collapse(text)} — ${[author, subtitle].filter(Boolean).join(", ")}`}
          {...cardSize(look.ratio)}
        >
          <p data-testid="quote-preview-body">{collapse(text)}</p>
          <p>{author}</p>
          <p>{subtitle}</p>
        </canvas>
        <div className="rd-quote-controls">
          <CardLookControls uuid={uuid} accent={accent} state={lookState} />
        </div>
      </div>
      <div className="rd-quote-actions">
        <button
          type="button"
          className="btn primary rd-desktop-only"
          data-testid="quote-download"
          onClick={() => exportQuoteCard(drawing)}
        >
          <DownloadGlyph />
          Download
        </button>
        <button
          type="button"
          className="btn"
          data-testid="quote-copy-image"
          onClick={() => copyQuoteCardImage(drawing)}
        >
          <CopyGlyph />
          Copy
        </button>
        {/* The phone's primary action; a browser that can't share files downloads. */}
        <button
          type="button"
          className="btn primary rd-phone-only"
          data-testid="quote-share"
          onClick={() => shareQuoteCard(drawing)}
        >
          Share
        </button>
      </div>
    </>
  );
}
