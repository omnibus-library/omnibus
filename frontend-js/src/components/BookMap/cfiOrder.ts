// Where a CFI sits inside its spine document, for book order. A copy of the private
// comparison in `pages/BookDetail/readout.ts`, kept apart so this module doesn't reach into it.

// `/4/2:5` is [4, 2]: each step's leading number, its offset dropped.
function steps(path: string): number[] | null {
  const parsed = path
    .split("/")
    .filter((s) => s !== "")
    .map((s) => /^\d+/.exec(s)?.[0]);
  return parsed.every((s) => s !== undefined) ? parsed.map(Number) : null;
}

// A CFI without its `[…]` assertions, whose text may hold `,` or `/`.
function stripAssertions(cfi: string): string {
  let depth = 0;
  let out = "";
  for (const ch of cfi) {
    if (ch === "[") depth++;
    else if (ch === "]") depth = Math.max(0, depth - 1);
    else if (depth === 0) out += ch;
  }
  return out;
}

/** The steps after the `!`, to the start of a range: `epubcfi(/6/8!/4/2[c1]/10,/1:5,/1:9)` is [4, 2, 10, 1]. */
export function cfiDocSteps(cfi: string): number[] | null {
  const inner = /^epubcfi\((.*)\)$/.exec(cfi.trim())?.[1];
  const doc =
    inner === undefined ? undefined : stripAssertions(inner).split("!")[1];
  if (doc === undefined) return null;
  const [parent, start = ""] = doc.split(",");
  return steps(`${parent}${start}`);
}

/** Negative when `a` comes first in the document, positive when `b` does, 0 when they share a start. */
export function compareDocSteps(a: number[], b: number[]): number {
  const at = a.findIndex((n, i) => i < b.length && n !== b[i]);
  if (at >= 0) return (a[at] ?? 0) - (b[at] ?? 0);
  return a.length - b.length;
}
