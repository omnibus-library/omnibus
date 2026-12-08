import { describe, expect, it } from "vitest";
import { aShelf, userId } from "../../testing/books";
import {
  addTargets,
  pageTarget,
  railShelves,
  selectionOffRail,
  shelfAriaLabel,
  shelfTabMeta,
} from "./shelfLens";

const ME = userId(1);
const THEM = userId(2);

describe("railShelves", () => {
  it("keeps only the readers favorites, whoever owns them", () => {
    const all = [
      aShelf({ id: 1, favorite: true }),
      aShelf({ id: 2, favorite: false }),
      aShelf({
        id: 3,
        owner: { id: THEM, name: "x", hasAvatar: false },
        visibility: "public",
        favorite: true,
      }),
    ];

    expect(railShelves(all).map((s) => s.id)).toEqual([1, 3]);
  });

  it.each(["manual", "smart"] as const)(
    "keeps an empty favorite %s shelf",
    (kind) => {
      expect(railShelves([aShelf({ kind, bookCount: 0 })]).length).toBe(1);
    },
  );

  it("leaves the row empty when nothing is a favorite", () => {
    const all = [
      aShelf({ id: 1, favorite: false }),
      aShelf({ id: 2, favorite: false }),
    ];

    expect(railShelves(all)).toEqual([]);
  });

  it("keeps the servers order and every favorite", () => {
    const all = Array.from({ length: 12 }, (_, i) => aShelf({ id: i + 1 }));

    expect(railShelves(all).map((s) => s.id)).toEqual(all.map((s) => s.id));
  });
});

describe("selectionOffRail", () => {
  const all = [
    aShelf({ id: 1, favorite: false }),
    aShelf({ id: 4, bookCount: 0 }),
  ];
  const picked = (id: number) => ({ kind: "shelf", id }) as const;

  it.each([
    ["a shelf that was unfavorited", 1],
    ["a shelf the list no longer holds", 99],
  ])("holds for %s", (_case, id) => {
    expect(selectionOffRail(picked(id), all)).toBe(true);
  });

  it.each([
    ["an empty favorite", picked(4)],
    ["All Books", { kind: "all" } as const],
  ])("does not hold for %s", (_case, selection) => {
    expect(selectionOffRail(selection, all)).toBe(false);
  });
});

describe("shelfTabMeta", () => {
  it("is the count alone on the readers own shelf", () => {
    expect(shelfTabMeta(12, null)).toBe("12");
  });

  it("names the owner after the count on someone elses shelf", () => {
    expect(shelfTabMeta(12, "bo")).toBe("12 · bo");
  });
});

describe("shelfAriaLabel", () => {
  it("names the kind the badge glyph only draws", () => {
    const smart = aShelf({
      name: "Space Operas",
      kind: "smart",
      visibility: "public",
    });

    expect(shelfAriaLabel(smart, 12, null)).toBe(
      "Smart shelf Space Operas, 12 books · Public",
    );
    expect(shelfAriaLabel(aShelf({ name: "Reread" }), 1, null)).toBe(
      "Reread, 1 book",
    );
  });

  it("speaks the owner of someone elses shelf", () => {
    expect(shelfAriaLabel(aShelf({ name: "Picks" }), 0, "bo")).toBe(
      "Picks, 0 books · by bo",
    );
  });
});

describe("addTargets", () => {
  const all = [
    aShelf({ id: 1 }),
    aShelf({ id: 2, owner: { id: THEM, name: "x", hasAvatar: false } }),
    aShelf({ id: 3, kind: "smart" }),
  ];

  it("keeps the readers own hand-picked shelves in list order", () => {
    expect(
      addTargets(all, { id: ME, isAdmin: false }).map((s) => s.id),
    ).toEqual([1]);
  });

  it("opens every hand-picked shelf to an admin, still never smart", () => {
    expect(addTargets(all, { id: ME, isAdmin: true }).map((s) => s.id)).toEqual(
      [1, 2],
    );
  });
});

describe("pageTarget", () => {
  // Entries 200 wide, 8px apart, in a row 500 wide that scrolls 1400 in all.
  const starts = Array.from({ length: 7 }, (_, i) => i * 208);

  it("lands a page forward on the last entry start within the step", () => {
    expect(pageTarget(1, 0, 500, 1900, starts)).toBe(208);
  });

  it("lands a page back on the first entry start within the step", () => {
    expect(pageTarget(-1, 624, 500, 1900, starts)).toBe(416);
  });

  it("stops at either end of the row", () => {
    expect(pageTarget(-1, 100, 500, 1900, starts)).toBe(0);
    expect(pageTarget(1, 1300, 500, 1900, starts)).toBe(1400);
  });

  it("steps the full distance past an entry wider than the step", () => {
    expect(pageTarget(1, 10, 500, 1900, [0, 1000])).toBe(310);
  });
});
