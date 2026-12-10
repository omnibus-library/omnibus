import { describe, expect, it } from "vitest";
import { userId } from "../../testing/books";
import { memberTint } from "./memberTint";

const hue = (id: number) => {
  const tint = memberTint({ id: userId(id) }) as Record<string, string>;
  const match = /^oklch\(0\.58 0\.1 (\d+)\)$/.exec(tint["--av"] ?? "");
  if (!match) throw new Error(`no hue in ${tint["--av"]}`);
  return Number(match[1]);
};

describe("memberTint", () => {
  it("gives the same reader the same colour every time", () => {
    expect(memberTint({ id: userId(7) })).toEqual(
      memberTint({ id: userId(7) }),
    );
  });

  it("steps each id a golden angle round the hue wheel", () => {
    expect([1, 2, 3, 4].map(hue)).toEqual([138, 275, 53, 190]);
  });

  it("keeps every hue on the wheel, however large the id", () => {
    for (const id of [99, 1234, 987654]) {
      expect(hue(id)).toBeGreaterThanOrEqual(0);
      expect(hue(id)).toBeLessThanOrEqual(360);
    }
  });

  it("sets only the avatar's colour", () => {
    expect(Object.keys(memberTint({ id: userId(4) }))).toEqual(["--av"]);
  });
});
