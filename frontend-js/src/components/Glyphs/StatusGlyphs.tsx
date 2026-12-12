// The six reading-status stamps and the reads mark, drawn in the current text colour on a
// 16-unit grid and hidden from the accessibility tree: the control around each one names it.
import { type ReactNode, useId } from "react";
import type { ReadStatusValue } from "../../api";

type GlyphProps = { size?: number };

const line = {
  fill: "none",
  stroke: "currentColor",
  strokeLinecap: "round",
  strokeLinejoin: "round",
} as const;

// The index card every stamp but the two book ones is drawn on.
const card = { x: 2, y: 3.5, width: 12, height: 9, rx: 1.6 };

function Stamp({ size = 16, children }: GlyphProps & { children: ReactNode }) {
  return (
    <svg width={size} height={size} viewBox="0 0 16 16" aria-hidden="true">
      {children}
    </svg>
  );
}

/** A dashed card, for a book the reader hasn't started. */
export function UnreadStatusGlyph({ size }: GlyphProps) {
  return (
    <Stamp size={size}>
      <rect {...card} {...line} strokeWidth={1.3} strokeDasharray="2 1.8" />
    </Stamp>
  );
}

/** A card with a dotted line to fill in, for a book the reader means to read. */
export function WantToReadStatusGlyph({ size }: GlyphProps) {
  return (
    <Stamp size={size}>
      <rect {...card} {...line} strokeWidth={1.3} />
      <path d="M5 8h6" {...line} strokeWidth={1.2} strokeDasharray="1 2" />
    </Stamp>
  );
}

// The half-open book, its left page filled; shared by Reading and Rereading.
const LEFT_PAGE = "M8 4.4 3 2.9v8.89l5 1.81Z";
const SPINE = "M8 4.4v9.2";

/** A half-open book, for a book in progress. */
export function ReadingStatusGlyph({ size }: GlyphProps) {
  return (
    <Stamp size={size}>
      <path d={LEFT_PAGE} fill="currentColor" />
      <path
        d="M8 4.4 3 2.9v8.89l5 1.81 5-1.81V2.9Z"
        {...line}
        strokeWidth={1.3}
      />
      <path d={SPINE} {...line} strokeWidth={1.3} />
    </Stamp>
  );
}

/** The half-open book with an arrow coming round, for a book being read again. */
export function RereadingStatusGlyph({ size }: GlyphProps) {
  return (
    <Stamp size={size}>
      <path d={LEFT_PAGE} fill="currentColor" />
      <path
        d="M8 13.6 3 11.79V2.9l5 1.5 5-1.5v3.19"
        {...line}
        strokeWidth={1.3}
      />
      <path d={SPINE} {...line} strokeWidth={1.3} />
      <path
        transform="translate(10.57 8.82)"
        d="M4.65 1.57C4.82 2.05 4.84 2.58 4.7 3.07 4.56 3.56 4.26 3.99 3.86 4.3 3.45 4.61 2.96 4.78 2.45 4.79 1.94 4.81 1.44 4.65 1.02 4.36.6 4.07.29 3.65.12 3.17-.03 2.69-.04 2.16.11 1.68.26 1.19.56.76.97.46 1.38.16 1.88 0 2.39 0H2.99"
        {...line}
        strokeWidth={1}
      />
      <path d="m12.43 7.8 1.6 1.59-1.6 1.61" {...line} strokeWidth={1} />
    </Stamp>
  );
}

/** A filled card with a tick cut out of it, for a finished book. */
export function FinishedStatusGlyph({ size }: GlyphProps) {
  // Cut out rather than drawn over, so the tick shows whatever the menu or chip sits on.
  const mask = useId();
  return (
    <Stamp size={size}>
      <mask id={mask}>
        <rect width="16" height="16" fill="white" />
        <path
          d="M5.2 8.1 7.1 10l3.6-4"
          {...line}
          stroke="black"
          strokeWidth={1.5}
        />
      </mask>
      <rect {...card} fill="currentColor" mask={`url(#${mask})`} />
    </Stamp>
  );
}

/** A card struck through, for a book the reader did not finish. */
export function DnfStatusGlyph({ size }: GlyphProps) {
  return (
    <Stamp size={size}>
      <rect {...card} {...line} strokeWidth={1.3} />
      <path d="M1 11.5 15 4.5" {...line} strokeWidth={1.4} />
    </Stamp>
  );
}

const GLYPHS = {
  unread: UnreadStatusGlyph,
  want_to_read: WantToReadStatusGlyph,
  reading: ReadingStatusGlyph,
  rereading: RereadingStatusGlyph,
  finished: FinishedStatusGlyph,
  dnf: DnfStatusGlyph,
} satisfies Record<ReadStatusValue, (props: GlyphProps) => ReactNode>;

/** The stamp for a status. */
export function StatusGlyph({
  status,
  size,
}: GlyphProps & { status: ReadStatusValue }) {
  const Glyph = GLYPHS[status];
  return <Glyph size={size} />;
}

/** Three small ribbons, finished, stopped and open: the mark that leads the reads line. */
export function ReadsMarkGlyph() {
  return (
    <svg width={24} height={14} viewBox="0 0 24 14" aria-hidden="true">
      <path d="M0 0h6v14l-3-2.4L0 14Z" fill="currentColor" />
      <path
        d="M9 0h6v6l-1.5-1.31L12 6l-1.5-1.31L9 6Z"
        fill="currentColor"
        opacity={0.7}
      />
      <path d="M18 0h6v9h-6Z" fill="currentColor" opacity={0.5} />
      <path
        d="M18.5 9.5v4l2.5-2 2.5 2v-4"
        {...line}
        strokeWidth={1}
        strokeDasharray="1.6 1.4"
        opacity={0.5}
      />
    </svg>
  );
}
