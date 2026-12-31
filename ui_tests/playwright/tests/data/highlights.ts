import type { Request } from "@playwright/test";
import { uniqueSuffix } from "./unique";

export type HighlightColor = "amber" | "green" | "blue" | "rose" | "violet";

/** The body of `POST /api/highlights`. */
export type NewHighlight = {
  book_uuid: string;
  epub_cfi_range: string;
  color: HighlightColor;
  text: string;
  /** Who can see it; only its author when left out. */
  audience?: { audience: "private" | "club" | "everyone"; club_ids: number[] };
};

/** Words on the reader's page: their range, and the first and last of them. */
export type PagePassage = {
  cfi: string;
  text: string;
  from: { x: number; y: number };
  to: { x: number; y: number };
};

/** A highlight the server stored, with the id it was given. */
export type SeededHighlight = NewHighlight & { id: number };

/**
 * Chars 10 to 24 of the first `<p>` (`/4/4`, after the `<h1>`) in a one-item
 * spine. Mid-paragraph, so its marks move with the text; `overlayDrift`
 * measures the same span.
 */
export const MID_PARAGRAPH_RANGE = "epubcfi(/6/2!/4/4,/1:10,/1:24)";

/** An amber highlight whose quote no other highlight shares. */
export function buildHighlight(
  bookUuid: string,
  overrides: Partial<NewHighlight> = {},
): NewHighlight {
  return {
    book_uuid: bookUuid,
    epub_cfi_range: "epubcfi(/6/4!/4/2,/1:0,/1:40)",
    color: "amber",
    text: `E2E passage ${uniqueSuffix()}`,
    ...overrides,
  };
}

/** A one-quad range on the 0-based PDF page `index`, in PDF user space. */
export function pdfHighlightRange(index: number): string {
  return `pdf:${index}:72,500,288,500,72,488,288,488`;
}

/** What the reader sends: `text` is null when the selection has none. */
export type SentHighlight = Omit<NewHighlight, "text"> & {
  text: string | null;
};

/** The highlight the reader sent, read off its highlights/create request. */
export function sentHighlight(request: Request): SentHighlight {
  return request.postDataJSON();
}
