import type { StoryContext } from "@storybook/react-vite";
import type { AnyHandler } from "msw";
import { toBookDetail } from "../api";
import {
  getGetAlignmentMockHandler200,
  getGetEbookChaptersMockHandler200,
  getGetProgressMockHandler200,
} from "../api/generated/omnibus.msw";
import type {
  AlignmentView,
  BookProgress,
  ChapterListResponse,
  EbookMetadata,
  Highlight,
} from "../api/generated/schemas";
import { HIGHLIGHT_COLORS } from "../components/ColorChips/ColorChips";
import { highlightsHandlers } from "./handlers";
import {
  aWireAlignment,
  aWireBook,
  aWireChapterList,
  aWireFile,
  aWireHighlight,
  aWirePosition,
  aWireProgress,
} from "./wire";

// Whole books for the Highlights tab's map and rows: what the server sends for each read the tab makes.

/** A book as every read the Highlights tab makes sees it. */
export type HighlightBook = {
  book: EbookMetadata;
  alignment: AlignmentView;
  chapters: ChapterListResponse;
  highlights: Highlight[];
  progress: BookProgress;
};

/** A highlight `at` steps down spine document `spine` (0-based), anchored as the reader saves one. */
export function aWireHighlightIn(
  spine: number,
  at: number,
  overrides: Partial<Highlight> = {},
): Highlight {
  return aWireHighlight({
    epub_cfi_range: `epubcfi(/6/${(spine + 1) * 2}!/4/${at},/1:0,/1:5)`,
    spine_index: spine,
    ...overrides,
  });
}

/** A highlight on 0-based `page` of a PDF. */
export function aWirePdfHighlight(
  page: number,
  overrides: Partial<Highlight> = {},
): Highlight {
  return aWireHighlight({
    epub_cfi_range: `pdf:${page}`,
    spine_index: page,
    ...overrides,
  });
}

/** `GET /api/progress/{uuid}` for an EPUB reader `percent` of the way through, inside spine document `spine`. */
export function aWireReadingIn(spine: number, percent: number): BookProgress {
  return aWireProgress(
    aWirePosition({
      format: "epub",
      epub_cfi: `epubcfi(/6/${(spine + 1) * 2}!/4/2/1:0)`,
      progress_percent: percent,
    }),
  );
}

/** The handlers for every read the tab makes, answering with `book`'s data. */
export function highlightBookHandlers({
  alignment,
  chapters,
  highlights,
  progress,
}: HighlightBook) {
  return [
    getGetAlignmentMockHandler200(alignment),
    getGetEbookChaptersMockHandler200(chapters),
    getGetProgressMockHandler200(progress),
    ...highlightsHandlers(highlights),
  ];
}

/** The story parts that draw `fixture` in the tab; `first` handlers answer ahead of its own reads. */
export function withBook(fixture: HighlightBook, ...first: AnyHandler[]) {
  return {
    args: { book: toBookDetail(fixture.book) },
    beforeEach({ msw }: StoryContext) {
      msw.use(...first, ...highlightBookHandlers(fixture));
    },
  };
}

const epubBook = (title: string) =>
  aWireBook({ title, formats: ["EPUB"], book_files: [aWireFile()] });

/**
 * A 45-chapter book with 512 highlights, read to 62%, inside chapter 28. Chapters 1 to 28 hold highlights:
 * chapter 17 the most (41), chapter 28 nine. Chapter `n` starts in spine document `n`; document 0 is the cover.
 */
const RED_RISING_COUNTS = [
  12, 18, 9, 28, 14, 11, 16, 8, 25, 13, 10, 19, 22, 12, 31, 20, 41, 17, 15, 21,
  24, 18, 19, 13, 16, 14, 37, 9,
];

/** A book of `counts.length` chapters, chapter `n` in spine document `n`, with `counts[n - 1]` highlights each. */
function aBookOfChapters({
  title,
  counts,
  chaptersInTheBook = counts.length,
  reading,
}: {
  title: string;
  counts: readonly number[];
  /** More chapters than `counts` names leaves the rest without highlights. */
  chaptersInTheBook?: number;
  reading: { chapter: number; percent: number };
}): HighlightBook {
  let id = 0;
  const highlights = counts.flatMap((count, i) =>
    Array.from({ length: count }, (_, k) => {
      id += 1;
      return aWireHighlightIn(i + 1, 2 + 2 * k, {
        id,
        color: HIGHLIGHT_COLORS[(id * 3 + i) % HIGHLIGHT_COLORS.length],
        text: `Passage ${k + 1} of chapter ${i + 1}.`,
        created_at: 1_760_000_000 + id * 3600,
      });
    }),
  );
  const titles = Array.from(
    { length: chaptersInTheBook },
    (_, i) => `Chapter ${i + 1}`,
  );
  return {
    book: epubBook(title),
    alignment: aWireAlignment({
      ebook: {
        total_chars: chaptersInTheBook * 10_000,
        chapters: titles.map((chapter, i) => ({
          title: chapter,
          percent: (i / chaptersInTheBook) * 100,
          spine_index: i + 1,
        })),
      },
    }),
    chapters: aWireChapterList({
      spine_count: chaptersInTheBook + 1,
      chapters: titles.map((chapter, i) => ({
        title: chapter,
        ordinal: i,
        spine_index: i + 1,
      })),
    }),
    highlights,
    progress: aWireReadingIn(reading.chapter, reading.percent),
  };
}

export const RED_RISING_512 = aBookOfChapters({
  title: "Red Rising",
  counts: RED_RISING_COUNTS,
  chaptersInTheBook: 45,
  reading: { chapter: 28, percent: 62 },
});

/** Six chapters of twelve highlights: enough that the fourth chapter's first card is well over two windows down the All list. */
export const SIX_CHAPTERS_72 = aBookOfChapters({
  title: "Six Chapters",
  counts: Array(6).fill(12),
  reading: { chapter: 1, percent: 5 },
});

const PIRANESI_PARTS = [
  ["Part One", 0, 0],
  ["Part Two", 3, 34],
  ["Part Three", 5, 46],
  ["Part Four", 8, 61],
  ["Part Five", 10, 72],
  ["Part Six", 12, 86],
  ["Part Seven", 14, 95],
] as const;

/** Spine document, colour, passage and note of each highlight, in book order. */
const PIRANESI_LINES = [
  [
    0,
    "amber",
    "The House keeps its own hours, and I have learned to keep mine beside it.",
    "He believes this completely. I almost do.",
  ],
  [
    0,
    "blue",
    "Some statues smile as if they know the answer and are waiting for me to ask.",
    null,
  ],
  [
    1,
    "green",
    "The lower halls flood in spring, and I measure the water by how cold my hands get.",
    null,
  ],
  [
    1,
    "violet",
    "I keep a list of the visitors and read it aloud on Tuesdays.",
    "The kindest thing anyone does in the whole book.",
  ],
  [
    2,
    "amber",
    "The birds do not belong to me, but they let me give them names.",
    null,
  ],
  [
    2,
    "rose",
    "When the tides are high the whole House sounds like a held breath.",
    null,
  ],
  [
    3,
    "rose",
    "The Other speaks of knowledge the way a man speaks of a debt.",
    "Red flag, immediately.",
  ],
  [
    3,
    "amber",
    "I wrote down what he said, because writing it down is how I keep it true.",
    null,
  ],
  [
    4,
    "blue",
    "He wanted the House to give up a secret, and the House only gives weather.",
    null,
  ],
  [
    4,
    "green",
    "A journal is a conversation with someone who remembers more than you do.",
    "The index matters.",
  ],
  [
    5,
    "violet",
    "I found my own handwriting and did not recognise the hand.",
    "Here we go.",
  ],
  [5, "rose", "Sixteen is a number, a person and a warning.", null],
  [
    6,
    "amber",
    "The dates in the old journals do not match the years I believe I have lived.",
    null,
  ],
  [
    6,
    "blue",
    "The statues were patient with me while I was being foolish.",
    null,
  ],
  [
    7,
    "green",
    "Some doors you only see once you have stopped looking for the way out.",
    null,
  ],
] as const;

/** The day each highlight was made, by id, so newest first differs from book order. */
const PIRANESI_DAYS = [5, 12, 1, 9, 14, 3, 8, 15, 2, 11, 6, 13, 4, 10, 7];

/** A 7-part book with 15 highlights in parts one to three, read to 58%, inside part three. */
export const PIRANESI_15: HighlightBook = {
  book: epubBook("Piranesi"),
  alignment: aWireAlignment({
    ebook: {
      total_chars: 200_000,
      chapters: PIRANESI_PARTS.map(([title, spine_index, percent]) => ({
        title,
        percent,
        spine_index,
      })),
    },
  }),
  chapters: aWireChapterList({
    spine_count: 16,
    chapters: PIRANESI_PARTS.map(([title, spine_index], ordinal) => ({
      title,
      ordinal,
      spine_index,
    })),
  }),
  highlights: PIRANESI_LINES.map(([spine, color, text, note], i) =>
    aWireHighlightIn(spine, 2 + 2 * i, {
      id: i + 1,
      color,
      text,
      note,
      created_at: 1_760_000_000 + (PIRANESI_DAYS[i] ?? 0) * 86_400,
    }),
  ),
  progress: aWireReadingIn(5, 58),
};

/** An EPUB with three chapters and a PDF: two highlights in the EPUB and one on page 13 of the PDF. */
export const EPUB_AND_PDF: HighlightBook = {
  book: aWireBook({
    title: "Both Formats",
    formats: ["EPUB", "PDF"],
    book_files: [
      aWireFile(),
      aWireFile({ id: 12, format: "PDF", filename: "both.pdf" }),
    ],
  }),
  alignment: aWireAlignment({
    ebook: {
      total_chars: 90_000,
      chapters: [
        { title: "One", percent: 0, spine_index: 0 },
        { title: "Two", percent: 40, spine_index: 4 },
        { title: "Three", percent: 70, spine_index: 7 },
      ],
    },
  }),
  chapters: aWireChapterList({ spine_count: 10, chapters: [] }),
  highlights: [
    aWireHighlightIn(1, 2, { id: 1 }),
    aWireHighlightIn(5, 2, { id: 2, color: "blue" }),
    aWirePdfHighlight(12, { id: 3, color: "rose" }),
  ],
  progress: aWireProgress(),
};
