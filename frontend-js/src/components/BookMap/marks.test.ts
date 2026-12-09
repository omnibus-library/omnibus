import { describe, expect, it } from "vitest";
import { matchOffsets, matchRanges } from "./marks";

describe("matchOffsets", () => {
  it("finds every match, ignoring case", () => {
    expect(matchOffsets("Fire, fire and bonfire", "FIRE")).toEqual([
      [0, 4],
      [6, 10],
      [18, 22],
    ]);
    expect(matchOffsets("anything", " ")).toEqual([]);
  });
});

describe("matchRanges", () => {
  it("marks passages and notes as the scope says, never inside a spoiler", () => {
    const root = document.createElement("div");
    root.innerHTML = `
      <blockquote data-mark="passage">A smaller fire.</blockquote>
      <div data-mark="note"><p>fire imagery <span class="spoiler"><span>fire</span></span></p></div>`;
    const text = (scope: Parameters<typeof matchRanges>[2]) =>
      matchRanges(root, "fire", scope).map((r) => r.startContainer.textContent);
    expect(text("both")).toEqual(["A smaller fire.", "fire imagery "]);
    expect(text("notes")).toEqual(["fire imagery "]);
    expect(text("passages")).toEqual(["A smaller fire."]);
  });
});
