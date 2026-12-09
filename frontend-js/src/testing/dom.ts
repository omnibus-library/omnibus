import { expect } from "storybook/test";

/** The element a query found, or a throw naming what was missing, so a renamed selector fails by name rather than as a number mismatch. */
export function found<T extends Element>(
  el: T | null | undefined,
  what: string,
): T {
  if (!el) throw new Error(`${what} is missing`);
  return el;
}

/** Resolves once the window has stopped scrolling, so a smooth jump is judged where it ended. */
export async function scrollSettled() {
  let last = Number.NaN;
  let still = 0;
  for (let frames = 0; still < 5 && frames < 600; frames++) {
    await new Promise((resolve) => requestAnimationFrame(resolve));
    still = window.scrollY === last ? still + 1 : 0;
    last = window.scrollY;
  }
}

/** The passage a highlight card shows on its front. */
export const passageOf = (card: HTMLElement) =>
  found(
    card.querySelector('[data-testid="highlight-front"] blockquote'),
    "the card's passage",
  ).textContent;

/** The item at `index`, or a throw naming the miss, for a list a story knows is long enough. */
export function nth<T>(items: readonly T[], index: number): T {
  const item = items[index];
  if (item === undefined) throw new Error(`nothing at index ${index}`);
  return item;
}

/** Asserts a cover box is a 2:3 plate, to the pixel either way after rounding both sides. */
export async function expectPlate(width: number, height: number) {
  await expect(
    Math.abs(Math.round(height) - Math.round(width * 1.5)),
  ).toBeLessThanOrEqual(1);
}
