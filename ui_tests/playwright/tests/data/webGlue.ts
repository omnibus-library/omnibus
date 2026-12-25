import type { Point } from "./iosGlue";

// Types for the reader glue lanes (`tests/web_glue/`, and `tests/ios_glue/` where the two
// glues agree): others' highlights as the host hands them to the glue, and what it answers.

/** One highlight `setSharedHighlights` takes. */
export interface SharedMark {
  id: number;
  cfi: string;
  createdAt: number;
  text: string;
  hasNote: boolean;
}

/** A passage to highlight, named by its words: from the first of `from` to the last of `to`. */
export interface Quote {
  id: string;
  from: string;
  to: string;
  /** The element holding `to`, when the passage crosses paragraphs. */
  toId?: string;
}

/** A tapped dotted line, as `__omnibusOnSharedHighlightTap` carries it. */
export interface SharedLine {
  ids: number[];
  passages: { text: string; ids: number[] }[];
  rects: { x: number; y: number; width: number; height: number }[];
  own: string | null;
}

/** One dotted line as drawn: whether it is tinted, and its rows in window coordinates. */
export interface DrawnLine {
  open: boolean;
  rows: { left: number; right: number; y: number }[];
}

/** The calls both glues take, and epub.js's way from a range to its CFI. */
export interface SharedGlueWindow {
  OmnibusReader: {
    init(elementId: string, fileUrl: string, opts: object): void;
    next(): void;
    setTheme(name: string): void;
    setFontSize(px: number): void;
    addAnnotation(cfiRange: string, color: string, hasNote: boolean): void;
    removeAnnotation(cfiRange: string): void;
    setSharedHighlights(marks: SharedMark[]): void;
    clearSharedHighlights(): void;
    openSharedHighlight(id: number | null): void;
  };
  ePub: { CFI: new (range: Range, base: string) => { toString(): string } };
}

/** The page's globals a web glue spec reads and writes. */
export interface WebGlueWindow extends SharedGlueWindow {
  __omnibusOnStatus: (state: string) => void;
  __omnibusOnRelocate: (json: string) => void;
  __omnibusOnSelection: (json: string) => void;
  __omnibusOnToggleChrome: () => void;
  __omnibusOnSharedHighlightTap: (json: string) => void;
  glueStatus: string | null;
  glueTaps: (SharedLine | null)[];
  glueSelections: string[];
  glueChromeToggles: number;
  glueEndCfis: (string | null)[];
}

export type { Point };
