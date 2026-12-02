import {
  bodyFont,
  type CardCredit,
  type CardLook,
  copyPng,
  downloadPng,
  type Ink,
  fillLine,
  LINE_GAP,
  LINE_HEIGHT,
  loadFaces,
  paintCard,
  paintFooter,
  sharePng,
  toPng,
} from "./cardCanvas";
import { collapse, fitPassage, passageSize } from "./quoteStyle";

/** Everything the canvas needs to draw one card. */
export type CardDrawing = CardLook & CardCredit & { text: string };

const FILENAME = "omnibus-quote.png";

// Paints the watermark and passage as one group centred above the footer.
function paintPassage(
  ink: Ink,
  card: CardDrawing,
  w: number,
  footerTop: number,
) {
  const { ctx } = ink;
  const pad = w * 0.094;
  const passage = collapse(card.text);
  const startPx = passageSize(passage.length, card.size) * w;
  const region = footerTop - w * 0.03 - pad;

  // Sized before centring, so the watermark's bottom clears the first line.
  ctx.font = bodyFont(card, w * 0.3);
  // The bounding box is measured from the baseline in force, so fix it before measuring.
  ctx.textBaseline = "alphabetic";
  const mark = ctx.measureText("“");
  const markInk = mark.actualBoundingBoxAscent + mark.actualBoundingBoxDescent;
  const gap = w * 0.012;

  const { px, lines } = fitPassage(
    (size) => {
      ctx.font = bodyFont(card, size);
      return (t) => ctx.measureText(t).width;
    },
    passage,
    w - pad * 2,
    startPx,
    (size) =>
      Math.max(
        1,
        Math.floor(
          (region - markInk - gap + size * LINE_GAP) /
            (size * (LINE_HEIGHT + LINE_GAP)),
        ),
      ),
  );
  const advance = px * (LINE_HEIGHT + LINE_GAP);
  const group = markInk + gap + lines.length * advance - px * LINE_GAP;
  const top = pad + Math.max(0, (region - group) / 2);

  ctx.font = bodyFont(card, w * 0.3);
  ctx.globalAlpha = 0.13;
  ctx.fillStyle = ink.color;
  ctx.fillText("“", pad - w * 0.035, top + mark.actualBoundingBoxAscent);
  ctx.globalAlpha = 1;

  ctx.font = bodyFont(card, px);
  ctx.textBaseline = "middle";
  lines.forEach((line, i) => {
    fillLine(ink, line, pad, top + markInk + gap + i * advance, px, 1);
  });
}

/** Paints the card onto `canvas` at export size; false when the canvas has no 2D context. */
export function paintQuoteCard(canvas: HTMLCanvasElement, card: CardDrawing) {
  const painted = paintCard(canvas, card, (ink, width, height) => {
    const footerTop = paintFooter(ink, card, width, height);
    paintPassage(ink, card, width, footerTop);
    return true;
  });
  return painted ?? false;
}

/** Draws the card on an offscreen canvas, or returns `null` when there is no 2D context. */
export async function drawQuoteCanvas(
  card: CardDrawing,
): Promise<HTMLCanvasElement | null> {
  await loadFaces(card);
  const canvas = document.createElement("canvas");
  return paintQuoteCard(canvas, card) ? canvas : null;
}

const renderPng = async (card: CardDrawing) =>
  toPng(await drawQuoteCanvas(card));

/** Saves the card as a PNG download. */
export async function exportQuoteCard(card: CardDrawing) {
  const blob = await renderPng(card);
  if (blob) downloadPng(blob, FILENAME);
}

/** Opens the share sheet with the card as a PNG; a browser that can't share files downloads it. */
export const shareQuoteCard = (card: CardDrawing) =>
  sharePng(renderPng(card), FILENAME, card.subtitle || "Quote");

/** Copies the card to the clipboard as a PNG; where that is refused, it downloads instead. */
export const copyQuoteCardImage = (card: CardDrawing) =>
  copyPng(renderPng(card), FILENAME);
