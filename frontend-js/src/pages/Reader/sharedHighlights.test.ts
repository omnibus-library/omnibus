import { describe, expect, it } from "vitest";
import { type SharedNote, toSharedNote } from "../../api";
import { aSharedNote } from "../../testing/clubHandlers";
import type { SharedLine } from "./epubGlue";
import {
  chosenHighlights,
  endsFurther,
  lineList,
  othersSentence,
} from "./sharedHighlights";

type Wire = NonNullable<Parameters<typeof aSharedNote>[0]>;

const by = (user_id: number, name: string) => ({
  user_id,
  name,
  has_avatar: false,
});

const shared = (id: number, over: Wire = {}): SharedNote =>
  toSharedNote(aSharedNote({ id, ...over }));

const line = (over: Partial<SharedLine> = {}): SharedLine => ({
  ids: [],
  passages: [],
  rects: [],
  at: { x: 0, y: 0 },
  own: null,
  ...over,
});

describe("endsFurther", () => {
  it("asks for the first page, then only for ones further on", () => {
    const page = "epubcfi(/6/8!/4/10/1:200)";
    expect(endsFurther(page, null)).toBe(true);
    expect(endsFurther(page, page)).toBe(false);
    expect(endsFurther("epubcfi(/6/8!/4/6/1:900)", page)).toBe(false);
    expect(endsFurther("epubcfi(/6/8!/4/12/1:0)", page)).toBe(true);
  });

  it("tells pages that end in one paragraph apart by their character", () => {
    const page = "epubcfi(/6/8!/4/10/1:200)";
    expect(endsFurther("epubcfi(/6/8!/4/10/1:201)", page)).toBe(true);
    expect(endsFurther("epubcfi(/6/8!/4/10/1:199)", page)).toBe(false);
  });

  it("puts a later document past an earlier one whatever their paths", () => {
    const deep = "epubcfi(/6/8!/4/90/3:900)";
    expect(endsFurther("epubcfi(/6/10!/4/2/1:0)", deep)).toBe(true);
    expect(endsFurther(deep, "epubcfi(/6/10!/4/2/1:0)")).toBe(false);
  });

  it("reads past the ids a CFI carries", () => {
    expect(
      endsFurther(
        "epubcfi(/6/8[ch3]!/4[body]/10[p,4]/1:20)",
        "epubcfi(/6/8!/4/10/1:19)",
      ),
    ).toBe(true);
  });

  it("never asks for a place it can't read", () => {
    expect(endsFurther("pdf-page:3", null)).toBe(false);
  });
});

describe("chosenHighlights", () => {
  const club = shared(1);
  const everyone = shared(2, { audience: "everyone", clubs: [] });

  it("marks nobody's, the clubs', or both", () => {
    const all = [club, everyone];
    expect(chosenHighlights(all, "none")).toEqual([]);
    expect(chosenHighlights(all, "clubs")).toEqual([club]);
    expect(chosenHighlights(all, "everyone")).toEqual(all);
  });
});

describe("lineList", () => {
  const maya = shared(1, { author: by(2, "Maya"), note: "Again." });
  const theo = shared(2, { author: by(3, "Theo"), note: null });
  const theoToo = shared(3, { author: by(3, "Theo"), note: null });
  const mayaBare = shared(4, { author: by(2, "Maya"), note: null });
  const held = [maya, theo, theoToo, mayaBare];

  it("lists notes under their passages, then each reader without one once", () => {
    const list = lineList(
      line({ ids: [4, 3, 2, 1], passages: [{ text: "It rained", ids: [1] }] }),
      held,
    );
    expect(list?.passages).toEqual([{ text: "It rained", notes: [maya] }]);
    // Maya's note is listed, so her other highlight adds no name.
    expect(list?.others).toEqual([theo.author]);
  });

  it("is only names when nobody wrote a note", () => {
    const list = lineList(line({ ids: [4, 2] }), held);
    expect(list?.passages).toEqual([]);
    expect(list?.others.map((p) => p.name)).toEqual(["Maya", "Theo"]);
  });

  it("is nothing once the highlights are no longer shown", () => {
    const tapped = line({ ids: [1], passages: [{ text: "x", ids: [1] }] });
    expect(lineList(tapped, [])).toBeNull();
  });
});

describe("othersSentence", () => {
  it("names up to three readers, then counts the rest", () => {
    expect(othersSentence(["Jonah"], true)).toBe("Jonah highlighted this too");
    expect(othersSentence(["Jonah", "Theo"], false)).toBe(
      "Jonah and Theo highlighted this",
    );
    expect(othersSentence(["Omar", "Priya", "Jonah"], true)).toBe(
      "Omar, Priya and Jonah highlighted this too",
    );
    expect(othersSentence(["Omar", "Priya", "Jonah", "Lena"], true)).toBe(
      "Omar, Priya, Jonah and 1 other highlighted this too",
    );
    expect(
      othersSentence(["Omar", "Priya", "Jonah", "Lena", "Ines"], true),
    ).toBe("Omar, Priya, Jonah and 2 others highlighted this too");
  });
});
