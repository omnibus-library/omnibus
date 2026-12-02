import type { Wash } from "./quoteColor";
import {
  collapse,
  type FontKey,
  type Ratio,
  type SizeKey,
  wrapLines,
} from "./quoteStyle";

/** What the editor's look controls pick: the background, the type and the shape. */
export type CardLook = {
  wash: Wash;
  ratio: Ratio;
  font: FontKey;
  size: SizeKey;
  bold: boolean;
  italic: boolean;
};

/** The book a card credits in its footer. */
export type CardCredit = { author: string; subtitle: string };

type Face = { primary: string; stack: string };

// The canvas mirrors of the editor's typeface tokens: the one family
// `document.fonts.load` is asked for, and the stack the canvas draws with.
const FACES = {
  serif: {
    primary: "'Cormorant Garamond'",
    stack: "'Cormorant Garamond', 'EB Garamond', Georgia, serif",
  },
  sans: {
    primary: "'Instrument Sans'",
    stack: "'Instrument Sans', ui-sans-serif, system-ui, sans-serif",
  },
  mono: {
    primary: "'Space Mono'",
    stack: "'Space Mono', ui-monospace, monospace",
  },
} satisfies Record<FontKey, Face>;

/** The sans of the author, the mark and a card's labels. */
export const SANS = FACES.sans;
// The display serif of the title.
const DISPLAY = FACES.serif;

/** The card's width in pixels; every other measure is a fraction of it. */
const CARD_WIDTH = 1080;

const HEIGHTS = {
  "1:1": 1080,
  "4:5": 1350,
  "3:4": 1440,
  "9:16": 1920,
} satisfies Record<Ratio, number>;

/** The exported card's size in pixels. */
export const cardSize = (ratio: Ratio) =>
  ({ width: CARD_WIDTH, height: HEIGHTS[ratio] }) as const;

const DEFAULT_ANGLE = 135;

/** The face's natural line height. */
export const LINE_HEIGHT = 1.2;

/** The extra a passage adds between its lines. */
export const LINE_GAP = 0.34;

/** A canvas font shorthand. */
export const fontSpec = (
  px: number,
  family: string,
  weight: number,
  italic: boolean,
) => `${italic ? "italic " : ""}${weight} ${px}px ${family}`;

/** The font the card's own text draws in, at `px`. */
export const bodyFont = (look: CardLook, px: number) =>
  fontSpec(px, FACES[look.font].stack, look.bold ? 700 : 400, look.italic);

/** Resolves every face a draw uses, so measuring wraps against the right metrics. A failure still draws. */
export async function loadFaces(look: Pick<CardLook, "font" | "bold" | "italic">) {
  const face = FACES[look.font];
  await Promise.all([
    document.fonts.load(
      fontSpec(32, face.primary, look.bold ? 700 : 400, look.italic),
    ),
    document.fonts.load(fontSpec(32, SANS.primary, 600, false)),
    document.fonts.load(fontSpec(32, DISPLAY.primary, 400, true)),
  ]).catch(() => {});
}

/** Sets canvas letter-spacing; a browser without it draws untracked. */
export function setTracking(ctx: CanvasRenderingContext2D, px: number) {
  ctx.letterSpacing = `${px}px`;
}

/** Fills the card with its background. */
export function paintWash(
  ctx: CanvasRenderingContext2D,
  w: number,
  h: number,
  wash: Wash,
) {
  // CSS's gradient line: through the centre, long enough that the corners take the end stops.
  const angle = ((wash.angle ?? DEFAULT_ANGLE) * Math.PI) / 180;
  const [dx, dy] = [Math.sin(angle), -Math.cos(angle)];
  const half = (Math.abs(w * dx) + Math.abs(h * dy)) / 2;
  const gradient = ctx.createLinearGradient(
    w / 2 - dx * half,
    h / 2 - dy * half,
    w / 2 + dx * half,
    h / 2 + dy * half,
  );
  gradient.addColorStop(0, wash.from);
  gradient.addColorStop(1, wash.to);
  ctx.fillStyle = gradient;
  ctx.fillRect(0, 0, w, h);
}

/** The context and the ink colour every line on the card is drawn in. */
export type Ink = { ctx: CanvasRenderingContext2D; color: string };

/** Draws one line of text whose line box starts at `lineTop`, at `alpha`. */
export function fillLine(
  { ctx, color }: Ink,
  value: string,
  x: number,
  lineTop: number,
  px: number,
  alpha: number,
) {
  ctx.globalAlpha = alpha;
  ctx.fillStyle = color;
  ctx.fillText(value, x, lineTop + (px * LINE_HEIGHT) / 2);
  ctx.globalAlpha = 1;
}

/** Paints the rule, author, title and mark; returns the footer's top edge. */
export function paintFooter(
  ink: Ink,
  credit: CardCredit,
  w: number,
  h: number,
) {
  const { ctx } = ink;
  const pad = w * 0.094;
  const markPx = w * 0.021;
  const markTracking = w * 0.006;
  const authorPx = w * 0.026;
  const titlePx = w * 0.033;
  const ruleH = Math.max(1, w * 0.004);

  ctx.font = fontSpec(markPx, SANS.stack, 600, false);
  setTracking(ctx, markTracking);
  const markW = ctx.measureText("OMNIBUS").width;
  setTracking(ctx, 0);

  // Author and title wrap short of the mark, so they never overlap it.
  const textMax = w - pad * 2 - markW - w * 0.03;
  ctx.font = fontSpec(authorPx, SANS.stack, 600, false);
  setTracking(ctx, w * 0.0036);
  const authorName = credit.author.trim().toUpperCase();
  const author = authorName
    ? (wrapLines((t) => ctx.measureText(t).width, authorName, textMax, 1)[0] ??
      "")
    : "";
  setTracking(ctx, 0);

  ctx.font = fontSpec(titlePx, DISPLAY.stack, 400, true);
  const title = collapse(credit.subtitle);
  const titleLines = title
    ? wrapLines((t) => ctx.measureText(t).width, title, textMax, 2)
    : [];

  const authorBlock = author ? authorPx * LINE_HEIGHT : 0;
  const titleBlock = titleLines.length * titlePx * LINE_HEIGHT;
  const below =
    author || titleLines.length
      ? w * 0.042 +
        authorBlock +
        (author && titleLines.length ? w * 0.012 : 0) +
        titleBlock
      : 0;
  const top = h - pad - ruleH - below;

  ctx.textBaseline = "middle";
  ctx.globalAlpha = 0.22;
  ctx.fillStyle = ink.color;
  ctx.fillRect(pad, top, w * 0.14, ruleH);
  ctx.globalAlpha = 1;

  let y = top + ruleH + w * 0.042;
  if (author) {
    ctx.font = fontSpec(authorPx, SANS.stack, 600, false);
    setTracking(ctx, w * 0.0036);
    fillLine(ink, author, pad, y, authorPx, 0.75);
    setTracking(ctx, 0);
    y += authorBlock + w * 0.012;
  }
  ctx.font = fontSpec(titlePx, DISPLAY.stack, 400, true);
  for (const line of titleLines) {
    fillLine(ink, line, pad, y, titlePx, 0.62);
    y += titlePx * LINE_HEIGHT;
  }

  ctx.font = fontSpec(markPx, SANS.stack, 600, false);
  setTracking(ctx, markTracking);
  ctx.textAlign = "right";
  // The trailing tracking is part of the measured advance; add it back so the ink meets the padding.
  fillLine(
    ink,
    "OMNIBUS",
    w - pad + markTracking,
    h - pad - markPx * LINE_HEIGHT,
    markPx,
    0.34,
  );
  ctx.textAlign = "left";
  setTracking(ctx, 0);
  return top;
}

/**
 * Sizes `canvas` to the card, paints its background, then `body` over it, and returns what
 * `body` does; `null` when the canvas has no 2D context.
 */
export function paintCard<R>(
  canvas: HTMLCanvasElement,
  look: CardLook,
  body: (ink: Ink, width: number, height: number) => R,
): R | null {
  const { width, height } = cardSize(look.ratio);
  // A resize clears the canvas, so assign only on a change; the wash covers the rest.
  if (canvas.width !== width) canvas.width = width;
  if (canvas.height !== height) canvas.height = height;
  const ctx = canvas.getContext("2d");
  if (!ctx) return null;
  ctx.save();
  try {
    paintWash(ctx, width, height, look.wash);
    ctx.textAlign = "left";
    return body({ ctx, color: look.wash.ink }, width, height);
  } finally {
    ctx.restore();
  }
}

/** The canvas as a PNG, or `null` without one. */
export function toPng(canvas: HTMLCanvasElement | null): Promise<Blob | null> {
  return canvas
    ? new Promise((resolve) => canvas.toBlob(resolve, "image/png"))
    : Promise.resolve(null);
}

/** Saves `blob` as a download named `filename`. */
export function downloadPng(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** Opens the share sheet with the PNG; a browser that can't share files downloads it. */
export async function sharePng(
  png: Promise<Blob | null>,
  filename: string,
  title: string,
) {
  const blob = await png;
  if (!blob) return;
  const file = new File([blob], filename, { type: "image/png" });
  if (navigator.canShare?.({ files: [file] })) {
    // A dismissed sheet rejects; that is the reader's choice, not a failure.
    await navigator.share({ files: [file], title }).catch(() => {});
    return;
  }
  downloadPng(blob, filename);
}

/**
 * Copies the PNG to the clipboard; where that is refused, it downloads instead.
 * Start `png` inside the click and pass it still rendering, or Safari refuses the write.
 */
export async function copyPng(png: Promise<Blob | null>, filename: string) {
  const image = png.then((blob) => blob ?? Promise.reject(new Error("no png")));
  try {
    await navigator.clipboard.write([new ClipboardItem({ "image/png": image })]);
  } catch {
    const blob = await image.catch(() => null);
    if (blob) downloadPng(blob, filename);
  }
}
