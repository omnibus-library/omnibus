import { expect, within } from "storybook/test";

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

/**
 * Asserts none of `elements` overlap on screen and each sits wholly inside `frame`. One not drawn (display: none,
 * so no box) is left out.
 */
export async function expectApartInside(
  elements: readonly Element[],
  frame: Element,
) {
  const boxes = elements
    .map((el) => el.getBoundingClientRect())
    .filter((box) => box.width > 0 && box.height > 0);
  const outer = frame.getBoundingClientRect();
  for (const [i, a] of boxes.entries()) {
    await expect(a.top).toBeGreaterThanOrEqual(outer.top);
    await expect(a.bottom).toBeLessThanOrEqual(outer.bottom);
    for (const b of boxes.slice(i + 1)) {
      const apart =
        a.right <= b.left ||
        b.right <= a.left ||
        a.bottom <= b.top ||
        b.bottom <= a.top;
      await expect(apart).toBe(true);
    }
  }
}

/** Whether `a` and `b` share any horizontal span on screen. */
const sideBySide = (a: DOMRect, b: DOMRect) =>
  a.left < b.right && b.left < a.right;

/**
 * The reading column's faces, match count and You label: none over another, or outside the map. The label is
 * wider than a narrow column, so any other column's faces or count under it must clear it too.
 */
export async function expectReadingColumnClear(map: HTMLElement) {
  const column = found(
    within(map)
      .getByTestId("map-marker")
      .closest<HTMLElement>('[data-testid="map-column"]'),
    "the reading column",
  );
  const label = found(
    column.querySelector<HTMLElement>(".bm-you-label"),
    "the You label",
  );
  const labels = [
    within(column).queryByTestId("map-faces"),
    within(column).queryByTestId("map-match"),
    label,
  ].filter((el): el is HTMLElement => el !== null);
  await expectApartInside(labels, map);
  const pill = label.getBoundingClientRect();
  for (const other of within(map).getAllByTestId("map-column")) {
    if (other === column || !sideBySide(other.getBoundingClientRect(), pill))
      continue;
    for (const near of [
      within(other).queryByTestId("map-faces"),
      within(other).queryByTestId("map-match"),
    ]) {
      if (near) await expectApartInside([label, near], map);
    }
  }
}

/**
 * Where the reader's line crosses the reading column's match count, the count is drawn over it on an opaque
 * backing, so the numeral stays whole. A count not drawn, or clear of the line, passes.
 */
export async function expectCountOverTheLine(map: HTMLElement) {
  const line = within(map).getByTestId("map-marker");
  const count = line
    .closest('[data-testid="map-column"]')
    ?.querySelector<HTMLElement>('[data-testid="map-match"]');
  if (!count) return;
  const a = line.getBoundingClientRect();
  const b = count.getBoundingClientRect();
  if (
    b.width === 0 ||
    !sideBySide(a, b) ||
    a.bottom <= b.top ||
    b.bottom <= a.top
  )
    return;
  const x = (Math.max(a.left, b.left) + Math.min(a.right, b.right)) / 2;
  const y = (Math.max(a.top, b.top) + Math.min(a.bottom, b.bottom)) / 2;
  // Both ignore the pointer, so hit testing would look through them to the plate; it reads paint order once they don't.
  for (const el of [line, count]) el.style.pointerEvents = "auto";
  const top = document.elementFromPoint(x, y);
  for (const el of [line, count]) el.style.pointerEvents = "";
  await expect(top !== null && count.contains(top)).toBe(true);
  await expect(getComputedStyle(count).backgroundColor).not.toMatch(
    /^(transparent|rgba\(.*,\s*0\))$/,
  );
}
