/**
 * The books RESERVED for the Omnisync specs (`omnisync_*.spec.ts`), and the
 * word timings the stub aligner (`tools/omnisync-stub.mjs`) gives them.
 *
 * Generating, regenerating and removing a map, the server-wide switch and the
 * one-at-a-time queue are all global state, so no other spec may read these
 * books, and every Omnisync test runs under the `omnisync` lock.
 *
 * - `WORD_BOOK` is an EPUB plus two complete narrations. Narration A
 *   auto-attaches to the EPUB (same title and author); narration B is its own
 *   book until the `omnisyncBook` fixture merges it in, which is how a book
 *   gets a second narration. Its prose is `WORD_BOOK_PARAGRAPHS`, which
 *   `tools/make_epub.ts` writes, so a spec can name a word by its paragraph.
 * - `QUEUE_BOOK` is an EPUB plus one MP3, matched first so `WORD_BOOK` waits
 *   its turn behind it.
 *
 * Every author here is absent from every other fixture, so no author-scoped
 * count elsewhere moves.
 */

export const WORD_BOOK = {
  title: "Word for Word",
  author: "Kathleen Booth",
  slug: "word-for-word",
  /** The first narration: its file's stem (what the stub's control files name) and its folder (what the server names it by). */
  narrationA: { stem: "word_for_word", folder: "kathleen_booth_solo" },
  /** The second narration, a separate book until it is merged in. */
  narrationB: {
    stem: "word_for_word_read_again",
    folder: "evelyn_berezin_solo",
  },
  narrationBTitle: "Word for Word, Read Again",
} as const;

export const QUEUE_BOOK = {
  title: "The Patient Queue",
  author: "Mary Kenneth Keller",
  slug: "the-patient-queue",
  narration: { stem: "the_patient_queue", folder: "mary_kenneth_keller_solo" },
} as const;

/** `WORD_BOOK`'s one chapter: six words a paragraph, each `<p>` in order after the `<h1>` title. */
export const WORD_BOOK_PARAGRAPHS: readonly string[] = [
  "The keeper wound the harbour clock.",
  "Gulls circled above the grey breakwater.",
  "A lantern swung beside the gate.",
  "Rain gathered over the distant hills.",
  "The ferry sounded its low horn.",
  "Children counted boats along the quay.",
  "Evening settled softly on the water.",
  "Nobody noticed the clock had stopped.",
];

// The stub's timing rule, mirrored from tools/omnisync-stub.mjs: word `i` of
// the book's narrated text (the title counts) starts at LEAD + i × STEP.
const STUB_LEAD_SECONDS = 3;
const STUB_STEP_SECONDS = 0.4;
const TITLE_WORDS = WORD_BOOK.title.split(" ").length;
const WORDS_PER_PARAGRAPH = 6;

/** When the stub's map says the first word of paragraph `index` (from 0) is spoken. */
export function paragraphStartSeconds(index: number): number {
  const word = TITLE_WORDS + index * WORDS_PER_PARAGRAPH;
  return Math.round((STUB_LEAD_SECONDS + word * STUB_STEP_SECONDS) * 100) / 100;
}

/** A CFI at the first character of paragraph `index` (from 0) of the one chapter. */
export function paragraphCfi(index: number): string {
  // /4 is <body>; its children are the <h1> (/2) and then each <p>.
  return `epubcfi(/6/2!/4/${2 * index + 4}/1:0)`;
}
