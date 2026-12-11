import { renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { matchRanges, useSearchMarks } from "./searchMarks";

const SPOILER =
  '<span class="spoiler" role="button" tabindex="0" aria-expanded="false"><span class="spoiler-text">fire</span></span>';

/** A card as the tab draws it: the front's passage and note, and the back's repeat of the passage. */
function aCard(passage: string, noteHtml = "") {
  const card = document.createElement("div");
  card.innerHTML = `
    <div class="bp-quote-front">
      <blockquote>${passage}</blockquote>
      ${noteHtml && `<div class="bp-quote-note">${noteHtml}</div>`}
    </div>
    <div class="bp-quote-back"><p class="bp-qc-text">${passage}</p></div>`;
  return card;
}

const texts = (ranges: Range[]) => ranges.map((r) => r.toString());

describe("matchRanges", () => {
  it("finds a query in a passage whatever its case", () => {
    const card = aCard("The Fire spreads");

    const ranges = matchRanges(card, "fire", "both");

    expect(texts(ranges)).toEqual(["Fire"]);
    expect(ranges[0]?.startContainer.parentElement?.tagName).toBe("BLOCKQUOTE");
  });

  it("finds a query in a note", () => {
    const card = aCard("Rain falls", "<p>fire imagery again</p>");

    const ranges = matchRanges(card, "fire", "both");

    expect(texts(ranges)).toEqual(["fire"]);
    expect(
      ranges[0]?.startContainer.parentElement?.closest(".bp-quote-note"),
    ).not.toBeNull();
  });

  it("marks every occurrence in a passage", () => {
    const card = aCard("Fire begets fire");

    expect(texts(matchRanges(card, "fire", "both"))).toEqual(["Fire", "fire"]);
  });

  it("takes no range inside a hidden spoiler", () => {
    const card = aCard("Rain falls", `<p>She ${SPOILER} later.</p>`);

    expect(matchRanges(card, "fire", "both")).toEqual([]);
  });

  it("takes no range inside a revealed spoiler", () => {
    const revealed = SPOILER.replace(
      'class="spoiler"',
      'class="spoiler revealed"',
    );
    const card = aCard("Rain falls", `<p>She ${revealed} later.</p>`);

    expect(matchRanges(card, "fire", "both")).toEqual([]);
  });

  it("still marks a match beside a spoiler", () => {
    const card = aCard("Rain falls", `<p>fire ${SPOILER}</p>`);

    expect(texts(matchRanges(card, "fire", "both"))).toEqual(["fire"]);
  });

  it("never matches a link address", () => {
    const card = aCard(
      "Rain falls",
      '<p><a href="https://fire.example">link</a></p>',
    );

    expect(matchRanges(card, "fire", "both")).toEqual([]);
  });

  it("searches only the passage in passages scope", () => {
    const card = aCard("The fire spreads", "<p>fire notes</p>");

    const ranges = matchRanges(card, "fire", "passages");

    expect(ranges).toHaveLength(1);
    expect(ranges[0]?.startContainer.parentElement?.tagName).toBe("BLOCKQUOTE");
  });

  it("searches only the note in notes scope", () => {
    const card = aCard("The fire spreads", "<p>fire notes</p>");

    const ranges = matchRanges(card, "fire", "notes");

    expect(ranges).toHaveLength(1);
    expect(
      ranges[0]?.startContainer.parentElement?.closest(".bp-quote-note"),
    ).not.toBeNull();
  });

  it("matches a query with a space across a line break in one text node", () => {
    const card = aCard("The fire\n   spreads");

    expect(texts(matchRanges(card, "fire spreads", "both"))).toEqual([
      "fire\n   spreads",
    ]);
  });

  it("takes the query as text, not as a pattern", () => {
    const card = aCard("a.b and axb and (c) and 2*3");

    expect(texts(matchRanges(card, "a.b", "both"))).toEqual(["a.b"]);
    expect(texts(matchRanges(card, "(c)", "both"))).toEqual(["(c)"]);
    expect(texts(matchRanges(card, "2*3", "both"))).toEqual(["2*3"]);
  });

  it("never reads the back face of the card", () => {
    const card = aCard("The fire spreads");

    const ranges = matchRanges(card, "fire", "both");

    expect(ranges).toHaveLength(1);
    expect(
      card
        .querySelector(".bp-quote-back")
        ?.contains(ranges[0]?.startContainer ?? null),
    ).toBe(false);
  });

  it("never marks the placeholder of a passage saved without text", () => {
    const card = document.createElement("div");
    card.innerHTML =
      '<div class="bp-quote-front"><blockquote class="bp-quote-missing">(highlighted passage)</blockquote></div>';

    expect(matchRanges(card, "passage", "both")).toEqual([]);
  });

  it("takes no range inside the spoiler of a note the server has not rendered", () => {
    const card = aCard(
      "Rain falls",
      '<div class="bp-note-raw">fire ||fire||</div>',
    );

    const ranges = matchRanges(card, "fire", "both");

    expect(ranges).toHaveLength(1);
    expect(ranges[0]?.startOffset).toBe(0);
  });

  it("marks a double bar in a note the server has rendered", () => {
    const card = aCard("Rain falls", "<p>a || fire || b</p>");

    expect(texts(matchRanges(card, "fire", "both"))).toEqual(["fire"]);
  });

  it("finds nothing for a blank query", () => {
    const card = aCard("The fire spreads");

    expect(matchRanges(card, "   ", "both")).toEqual([]);
  });
});

class FakeHighlight {
  readonly ranges: Range[];
  constructor(...ranges: Range[]) {
    this.ranges = ranges;
  }
}

/** The browser's highlight registry, as far as the hook uses it. */
function fakeRegistry() {
  const registry = new Map<string, FakeHighlight>();
  vi.stubGlobal("CSS", { highlights: registry });
  vi.stubGlobal("Highlight", FakeHighlight);
  const marked = () =>
    registry.get("hl-search")?.ranges.map((range) => range.toString());
  return { registry, marked };
}

describe("useSearchMarks", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("marks the matches while a query is set", () => {
    const { marked } = fakeRegistry();
    const root = aCard("The fire spreads");

    renderHook(() => useSearchMarks(root, "fire", "both"));

    expect(marked()).toEqual(["fire"]);
  });

  it("clears the marks when the query is emptied", () => {
    const { registry } = fakeRegistry();
    const root = aCard("The fire spreads");
    const { rerender } = renderHook(
      ({ query }) => useSearchMarks(root, query, "both"),
      { initialProps: { query: "fire" } },
    );

    rerender({ query: "  " });

    expect(registry.has("hl-search")).toBe(false);
  });

  it("clears the marks when the tab unmounts", () => {
    const { registry } = fakeRegistry();
    const root = aCard("The fire spreads");
    const { unmount } = renderHook(() => useSearchMarks(root, "fire", "both"));

    unmount();

    expect(registry.has("hl-search")).toBe(false);
  });

  it("marks a card that arrives after the query", async () => {
    const { marked } = fakeRegistry();
    const root = aCard("Rain falls");
    renderHook(() => useSearchMarks(root, "fire", "both"));

    root.querySelector("blockquote")?.append(" and fire follows");

    await vi.waitFor(() => expect(marked()).toEqual(["fire"]));
  });

  it("marks the new root once the old one is swapped out", () => {
    const { marked } = fakeRegistry();
    const { rerender } = renderHook(
      ({ root }) => useSearchMarks(root, "fire", "both"),
      { initialProps: { root: aCard("Rain falls") } },
    );

    rerender({ root: aCard("The fire spreads") });

    expect(marked()).toEqual(["fire"]);
  });

  it("stops watching a root it has been moved off", async () => {
    const { marked } = fakeRegistry();
    const old = aCard("Rain falls");
    const { rerender } = renderHook(
      ({ root }) => useSearchMarks(root, "fire", "both"),
      { initialProps: { root: old } },
    );
    rerender({ root: aCard("Rain falls") });

    old.querySelector("blockquote")?.append(" and fire follows");
    await new Promise((resolve) => setTimeout(resolve, 20));

    expect(marked()).toEqual([]);
  });

  it("does nothing where the browser has no highlight registry", () => {
    vi.stubGlobal("CSS", {});
    const root = aCard("The fire spreads");

    expect(() =>
      renderHook(() => useSearchMarks(root, "fire", "both")),
    ).not.toThrow();
  });
});
