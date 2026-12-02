import {
  type ReactNode,
  type RefObject,
  useEffect,
  useMemo,
  useState,
} from "react";
import type { BookUuid } from "../../api";
import { type CardLook, loadFaces } from "./cardCanvas";
import { QuoteBackground } from "./QuoteBackground";
import { bookWash, type Wash } from "./quoteColor";
import {
  FONTS,
  type FontKey,
  RATIOS,
  type Ratio,
  SIZES,
  type SizeKey,
} from "./quoteStyle";

type ChipsProps = { label: string; children: ReactNode };

/** A pressed-button toggle group: the selection rides on `aria-pressed`. */
export function Chips({ label, children }: ChipsProps) {
  return (
    // biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width Atrium never resets
    <div className="rd-quote-chips" role="group" aria-label={label}>
      {children}
    </div>
  );
}

type ChipProps = {
  on: boolean;
  onClick: () => void;
  style?: { fontFamily?: string; fontWeight?: number; fontStyle?: string };
  children: ReactNode;
};

/** One toggle in a `Chips` group. */
export function Chip({ on, onClick, style, children }: ChipProps) {
  return (
    <button
      type="button"
      className={on ? "rd-chip on" : "rd-chip"}
      style={style}
      aria-pressed={on}
      onClick={onClick}
    >
      {children}
    </button>
  );
}

/** The editor's look and its setters, opening on the book's own tone, Serif, M, upright and Square. */
export function useCardLook(accent: string | null) {
  // Null is the Book pick, which follows the accent rather than freezing it.
  const [picked, setPicked] = useState<Wash | null>(null);
  const wash = useMemo(() => picked ?? bookWash(accent), [picked, accent]);
  const [ratio, setRatio] = useState<Ratio>("1:1");
  const [font, setFont] = useState<FontKey>("serif");
  const [size, setSize] = useState<SizeKey>("m");
  const [bold, setBold] = useState(false);
  const [italic, setItalic] = useState(false);
  const look: CardLook = useMemo(
    () => ({ wash, ratio, font, size, bold, italic }),
    [wash, ratio, font, size, bold, italic],
  );
  return {
    look,
    set: { setPicked, setRatio, setFont, setSize, setBold, setItalic },
  };
}

type LookState = ReturnType<typeof useCardLook>;

/** The Background, Type and Shape controls over a `useCardLook` state. */
export function CardLookControls({
  uuid,
  accent,
  state: { look, set },
}: {
  /** The book whose cover offers gradients. */
  uuid: BookUuid;
  accent: string | null;
  state: LookState;
}) {
  return (
    <>
      <QuoteBackground uuid={uuid} accent={accent} onChange={set.setPicked} />
      <div className="rd-quote-label">Type</div>
      <div className="rd-quote-type">
        <Chips label="Font">
          {FONTS.map((f) => (
            <Chip
              key={f.key}
              on={look.font === f.key}
              style={{ fontFamily: f.css }}
              onClick={() => set.setFont(f.key)}
            >
              {f.label}
            </Chip>
          ))}
        </Chips>
        <Chips label="Text size">
          {SIZES.map((s) => (
            <Chip
              key={s.key}
              on={look.size === s.key}
              onClick={() => set.setSize(s.key)}
            >
              {s.label}
            </Chip>
          ))}
        </Chips>
        <Chips label="Style">
          <Chip
            on={look.bold}
            style={{ fontWeight: 700 }}
            onClick={() => set.setBold(!look.bold)}
          >
            Bold
          </Chip>
          <Chip
            on={look.italic}
            style={{ fontStyle: "italic" }}
            onClick={() => set.setItalic(!look.italic)}
          >
            Italic
          </Chip>
        </Chips>
      </div>
      <div className="rd-quote-label">Shape</div>
      <Chips label="Shape">
        {RATIOS.map((r) => (
          <Chip
            key={r.key}
            on={look.ratio === r.key}
            onClick={() => set.setRatio(r.key)}
          >
            {r.name} {r.key}
          </Chip>
        ))}
      </Chips>
    </>
  );
}

/** The editor's title row: a kicker over the title, and the close button. */
export function CardHead({
  kicker,
  title,
  onClose,
}: {
  kicker: string;
  title: string;
  onClose: () => void;
}) {
  return (
    <div className="rd-drawer-head">
      <div>
        <div className="rd-quote-kicker">{kicker}</div>
        <h4 className="rd-drawer-title">{title}</h4>
      </div>
      <button
        type="button"
        className="rd-x"
        aria-label="Close"
        onClick={onClose}
      >
        ×
      </button>
    </div>
  );
}

/**
 * Paints `drawing` into the preview canvas with the export's own painter, so the two cannot
 * drift: at once, then again once the faces resolve. A newer drawing cancels the stale repaint.
 * `onPaint` hears each paint's result, and must be stable.
 */
export function usePaintedPreview<D extends CardLook, R>(
  preview: RefObject<HTMLCanvasElement | null>,
  drawing: D,
  paint: (canvas: HTMLCanvasElement, drawing: D) => R,
  onPaint?: (result: R) => void,
) {
  useEffect(() => {
    const canvas = preview.current;
    if (!canvas) return;
    let current = true;
    onPaint?.(paint(canvas, drawing));
    loadFaces(drawing).then(() => {
      if (current) onPaint?.(paint(canvas, drawing));
    });
    return () => {
      current = false;
    };
  }, [preview, drawing, paint, onPaint]);
}
