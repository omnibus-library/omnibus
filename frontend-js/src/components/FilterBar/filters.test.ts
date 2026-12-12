import { afterEach, describe, expect, it, vi } from "vitest";
import type { FilterClause } from "../../api";
import { aShelf, userId } from "../../testing/books";
import {
  FILTER_FIELDS,
  facetValue,
  formatOptions,
  MAX_FILTER_TOTAL_VALUES,
  MAX_FILTER_VALUES,
  matching,
  namedOptions,
  noMatchLine,
  pickLimit,
  revealBelow,
  shelfLabel,
  shelfOptions,
  spokenStatusFacet,
  statusLine,
  statusOptions,
  togglePick,
  withFieldClause,
  withoutField,
  withStranded,
} from "./filters";

const tag = (...values: string[]): FilterClause => ({
  field: "tag",
  mode: "include",
  values,
});
const viewer = userId(1);

describe("withFieldClause", () => {
  it("replaces every clause on the field and leaves the rest", () => {
    const author: FilterClause = {
      field: "author",
      mode: "include",
      values: ["Ada"],
    };

    expect(withFieldClause([tag("a"), author, tag("b")], tag("c"))).toEqual([
      author,
      tag("c"),
    ]);
  });

  it("clears the field when the clause has no usable value", () => {
    expect(withFieldClause([tag("a")], tag("  ", ""))).toEqual([]);
    expect(withoutField([tag("a")], "tag")).toEqual([]);
  });
});

describe("togglePick", () => {
  it("unticks a value that differs only in case", () => {
    expect(togglePick(["Cozy", "dark"], "cozy", MAX_FILTER_VALUES)).toEqual([
      "dark",
    ]);
  });

  it("refuses a new pick past the value cap but still allows an untick", () => {
    const full = Array.from({ length: MAX_FILTER_VALUES }, (_, i) => `v${i}`);

    expect(togglePick(full, "extra", MAX_FILTER_VALUES)).toBe(full);
    expect(togglePick(full, "v0", MAX_FILTER_VALUES)).toHaveLength(
      MAX_FILTER_VALUES - 1,
    );
  });

  it("refuses a new pick past a smaller limit", () => {
    const picked = ["a", "b"];

    expect(togglePick(picked, "c", 2)).toBe(picked);
    expect(togglePick(picked, "c", 3)).toEqual(["a", "b", "c"]);
  });
});

describe("pickLimit", () => {
  const clause = (
    field: FilterClause["field"],
    count: number,
  ): FilterClause => ({
    field,
    mode: "include",
    values: Array.from({ length: count }, (_, i) => `v${i}`),
  });

  it("is the per-clause cap while the rest of the filter leaves room", () => {
    expect(pickLimit([clause("tag", 10)], "genre")).toBe(MAX_FILTER_VALUES);
  });

  it("is what the other clauses leave of the total, ignoring the field's own values", () => {
    const clauses = [
      clause("author", 64),
      clause("series", 64),
      clause("format", 30),
      clause("tag", 30),
    ];

    expect(pickLimit(clauses, "genre")).toBe(MAX_FILTER_TOTAL_VALUES - 188);
    expect(pickLimit(clauses, "tag")).toBe(MAX_FILTER_TOTAL_VALUES - 158);
  });

  it("is zero, never negative, for a filter saved past the total", () => {
    const clauses = [
      clause("author", 64),
      clause("series", 64),
      clause("format", 64),
      clause("tag", 64),
    ];

    expect(pickLimit(clauses, "genre")).toBe(0);
  });
});

describe("facetValue", () => {
  const loaded = {
    isError: false,
    data: [
      aShelf({
        id: 4,
        name: "Book club",
        owner: { id: userId(2), name: "bo", hasAvatar: false },
      }),
    ],
  };

  it.each<[FilterClause, string[]]>([
    [tag("a"), ["a"]],
    [{ ...tag("a", "b", "c"), mode: "exclude" }, ["not ", "a", " +2"]],
    [{ field: "format", mode: "include", values: ["epub"] }, ["EPUB"]],
    [{ field: "shelf", mode: "include", values: [" 4 "] }, ["Book club · bo"]],
    [{ field: "shelf", mode: "include", values: ["9"] }, ["unavailable shelf"]],
  ])("reads %j as %j", (clause, parts) => {
    expect(facetValue(clause, loaded, viewer)).toEqual(parts);
  });

  it("leaves a shelf name null while the list is pending and unavailable once it failed", () => {
    const shelf: FilterClause = {
      field: "shelf",
      mode: "include",
      values: ["4"],
    };

    expect(facetValue(shelf, { isError: false }, viewer)).toEqual([null]);
    expect(facetValue(shelf, { isError: true }, viewer)).toEqual([
      "unavailable shelf",
    ]);
  });
});

describe("shelfLabel", () => {
  it("names another reader's shelf with its owner but not your own", () => {
    expect(shelfLabel(aShelf(), viewer)).toBe("Winter reads");
    expect(
      shelfLabel(
        aShelf({ owner: { id: userId(2), name: "bo", hasAvatar: false } }),
        viewer,
      ),
    ).toBe("Winter reads · bo");
  });
});

describe("shelfOptions", () => {
  it("offers hand-picked shelves by id, never a smart one", () => {
    const options = shelfOptions(
      [aShelf(), aShelf({ id: 5, kind: "smart" })],
      viewer,
    );

    expect(options.map((o) => o.value)).toEqual(["3"]);
  });
});

describe("namedOptions", () => {
  it("merges names that differ only in case, adding counts, and drops names the filter would refuse", () => {
    const options = namedOptions([
      { name: "Cozy", count: 2 },
      { name: "cozy ", count: 4 },
      { name: "   ", count: 9 },
      { name: "x".repeat(513), count: 9 },
    ]);

    expect(options).toEqual([{ value: "Cozy", label: "Cozy", count: 6 }]);
  });

  it("keeps names apart that differ beyond ASCII case as the engine compares them", () => {
    const options = namedOptions([
      { name: "Émile", count: 2 },
      { name: "émile", count: 3 },
    ]);

    expect(options).toHaveLength(2);
  });
});

describe("formatOptions", () => {
  it("lists the six formats uppercase", () => {
    expect(formatOptions().map((o) => o.label)).toEqual([
      "EPUB",
      "PDF",
      "CBZ",
      "M4B",
      "M4A",
      "MP3",
    ]);
  });
});

describe("matching", () => {
  it("matches a search by label and caps the rows while counting every match", () => {
    const options = namedOptions(
      Array.from({ length: 5 }, (_, i) => ({ name: `Tag ${i}`, count: 1 })),
    );

    expect(matching(options, " TAG ", 2)).toMatchObject({ total: 5 });
    expect(matching(options, "tag", 2).shown).toHaveLength(2);
    expect(matching(options, "zz", 2)).toEqual({ shown: [], total: 0 });
  });
});

describe("withStranded", () => {
  it("lists a pick the source no longer offers first", () => {
    const list = { options: formatOptions(), cap: null };

    const next = withStranded(list, ["epub", "mobi"], "format");

    expect(next.options[0]).toEqual({
      value: "mobi",
      label: "MOBI",
      count: null,
    });
    expect(withStranded(list, ["epub"], "format")).toBe(list);
    expect(withStranded(list, ["9"], "shelf").options[0]?.label).toBe(
      "unavailable shelf",
    );
  });
});

describe("statusLine", () => {
  it("says when a row cap cut the matches and when a full cloud holds only its most-used", () => {
    expect(statusLine("tags", 200, 450, null)).toBe(
      "Showing 200 of 450 · search to narrow",
    );
    expect(statusLine("tags", 3, 3, null)).toBeNull();
    expect(statusLine("tags", 200, 500, 500)).toBe(
      "Showing 200 of the 500 most-used tags · search narrows within them",
    );
  });
});

describe("noMatchLine", () => {
  it("words an unmatched search, noting a capped source", () => {
    expect(noMatchLine("tags", " zz ", null)).toBe("No tags match “zz”.");
    expect(noMatchLine("tags", "zz", 500)).toBe(
      "No tags match “zz” among the 500 most-used.",
    );
  });
});

describe("revealBelow", () => {
  afterEach(() => vi.unstubAllGlobals());

  // A facet in a 600px window, with its bottom edge at `bottom`.
  const facetAt = (bottom: number, phone = false) => {
    vi.stubGlobal("innerHeight", 600);
    vi.stubGlobal("matchMedia", () => ({ matches: phone }));
    const facet = document.createElement("button");
    facet.getBoundingClientRect = () => ({ bottom }) as DOMRect;
    facet.scrollIntoView = vi.fn();
    return facet;
  };

  it("scrolls a facet up only when its menu would not fit below it on a wide window", () => {
    const low = facetAt(250);
    revealBelow(low);
    expect(low.scrollIntoView).toHaveBeenCalledWith({
      block: "start",
      behavior: "instant",
    });

    const high = facetAt(100);
    revealBelow(high);
    expect(high.scrollIntoView).not.toHaveBeenCalled();

    const phone = facetAt(250, true);
    revealBelow(phone);
    expect(phone.scrollIntoView).not.toHaveBeenCalled();
  });
});

describe("statusOptions", () => {
  it("lists the six statuses in order with their labels", () => {
    expect(statusOptions().map((o) => [o.value, o.label])).toEqual([
      ["unread", "Unread"],
      ["want_to_read", "Want to read"],
      ["reading", "Reading"],
      ["rereading", "Rereading"],
      ["finished", "Finished"],
      ["dnf", "DNF"],
    ]);
  });
});

describe("status facets", () => {
  const status = (mode: "include" | "exclude", ...values: string[]) => ({
    field: "status" as const,
    mode,
    values,
  });
  const none = { isError: false };

  it("shows a status by its label, after not for an exclusion", () => {
    expect(
      facetValue(status("include", "reading", "rereading"), none, userId(1)),
    ).toEqual(["Reading", " +1"]);
    expect(facetValue(status("exclude", "dnf"), none, userId(1))).toEqual([
      "not ",
      "DNF",
    ]);
  });

  it("spells DNF out for a screen reader", () => {
    expect(spokenStatusFacet(status("exclude", "dnf", "finished"))).toBe(
      "Status not Did not finish +1",
    );
  });

  it("puts the Status field last among the facets", () => {
    expect(FILTER_FIELDS.at(-1)).toBe("status");
  });
});
