import { describe, expect, it } from "vitest";
import { toAlignment } from "../../api";
import { linkPreview, savedChoice, unlinkCopy } from "./linkPreview";

type Wire = Parameters<typeof toAlignment>[0];
type WireLink = NonNullable<Wire["link"]>;

const HOUR = 3600;
const SEQUENCE = { mode: "sequence", fileId: null } as const;
const narration = (fileId: number) => ({ mode: "narrations", fileId }) as const;

const file = (id: number, hours: number, label = `file-${id}.m4b`) => ({
  book_file_id: id,
  duration_seconds: hours * HOUR,
  chapter_starts: [],
  label,
});

const link = (overrides: Partial<WireLink> = {}): WireLink => ({
  mode: "sequence",
  stale: false,
  confirmed_at: 1,
  ...overrides,
});

const TWO = [file(1, 10), file(2, 8)];
const THREE = [file(1, 2), file(2, 3), file(3, 5)];
const READING = { percent: 38, client_updated_at: 1 };
const PAIRS: [number, number][] = [
  [0.2, 0.3],
  [0.6, 0.7],
];

const aligned = (overrides: Partial<Wire> = {}) =>
  toAlignment({ audio_files: [file(1, 10)], ...overrides });

/** Where the marker of `kind` stands, in percent of the audio lane. */
const audioAt = (
  preview: ReturnType<typeof linkPreview>,
  kind: "mapped" | "listened",
) => {
  const at = preview.audio.markers.find((m) => m.kind === kind)?.at;
  return at === undefined ? null : Math.round(at * 1000) / 10;
};

describe("linkPreview", () => {
  describe("the mapped marker", () => {
    it("goes through the anchors for the saved choice", () => {
      const book = aligned({
        audio_files: TWO,
        reading: READING,
        anchor_pairs: PAIRS,
        link: link(),
      });

      expect(audioAt(linkPreview(book, SEQUENCE), "mapped")).toBe(48);
    });

    it("goes percent for percent for an unsaved choice, and says so", () => {
      const book = aligned({
        audio_files: TWO,
        reading: READING,
        anchor_pairs: PAIRS,
        anchor_match: {
          matched: 22,
          ebook_chapters: 24,
          confidence: "chapter_anchored",
        },
        link: link(),
      });
      const preview = linkPreview(book, narration(1));

      expect(audioAt(preview, "mapped")).toBe(38);
      expect(preview.note).toEqual({
        tone: "estimate",
        text: "This preview is an estimate. The chapters of the files you've chosen are matched when you confirm.",
      });
    });

    it("counts another narration than the saved one as unsaved", () => {
      const book = aligned({
        audio_files: TWO,
        reading: READING,
        anchor_pairs: PAIRS,
        link: link({ mode: "narrations", primary_book_file_id: 1 }),
      });

      expect(audioAt(linkPreview(book, narration(1)), "mapped")).toBe(48);
      expect(audioAt(linkPreview(book, narration(2)), "mapped")).toBe(38);
    });

    it("uses the anchors of a sequence on a book without a link", () => {
      const book = aligned({
        audio_files: TWO,
        reading: READING,
        anchor_pairs: PAIRS,
      });

      expect(audioAt(linkPreview(book, SEQUENCE), "mapped")).toBe(48);
      expect(audioAt(linkPreview(book, narration(1)), "mapped")).toBe(38);
    });

    it("stands at the reading percent without anchors", () => {
      const book = aligned({ reading: READING });

      expect(audioAt(linkPreview(book, SEQUENCE), "mapped")).toBe(38);
    });

    it("runs from the last anchor to the end", () => {
      const book = aligned({
        reading: { percent: 80, client_updated_at: 1 },
        anchor_pairs: PAIRS,
      });

      expect(audioAt(linkPreview(book, SEQUENCE), "mapped")).toBe(85);
    });

    it("goes percent for percent on a stale link", () => {
      const book = aligned({
        reading: READING,
        anchor_pairs: PAIRS,
        link: link({ stale: true }),
      });
      const preview = linkPreview(book, SEQUENCE);

      expect(audioAt(preview, "mapped")).toBe(38);
      expect(preview.note.text).toBe(
        "The audio files changed since you linked — sync is paused, and the alignment re-checks when you confirm again.",
      );
    });
  });

  describe("the last-listened marker", () => {
    it("counts the files before it in a sequence", () => {
      const book = aligned({
        audio_files: THREE,
        listening: { book_file_id: 2, seconds: HOUR, client_updated_at: 1 },
      });
      const preview = linkPreview(book, SEQUENCE);

      expect(audioAt(preview, "listened")).toBe(30);
      expect(preview.audio.boundaries).toEqual([0.2, 0.5]);
      expect(preview.legend).toEqual([
        { kind: "listened", label: "Last listened", value: "3h 00m" },
      ]);
    });

    it("is not drawn on a narration the reader didn't listen to", () => {
      const book = aligned({
        audio_files: TWO,
        listening: { book_file_id: 2, seconds: HOUR, client_updated_at: 1 },
      });

      expect(audioAt(linkPreview(book, narration(1)), "listened")).toBeNull();
      expect(audioAt(linkPreview(book, narration(2)), "listened")).toBe(12.5);
    });

    it("is not drawn when the position names none of several files", () => {
      const book = aligned({
        audio_files: TWO,
        listening: { seconds: HOUR, client_updated_at: 1 },
      });

      expect(audioAt(linkPreview(book, narration(1)), "listened")).toBeNull();
    });
  });

  describe("the match note", () => {
    const note = (overrides: Partial<Wire>) =>
      linkPreview(aligned(overrides), SEQUENCE).note;

    it("counts the matched chapters", () => {
      expect(
        note({
          anchor_match: {
            matched: 22,
            ebook_chapters: 24,
            confidence: "chapter_anchored",
          },
        }),
      ).toEqual({
        tone: "ok",
        text: "22 of 24 chapters matched — jumps land chapter-accurately.",
      });
    });

    it("says the sync points are in use, never 0 of 24", () => {
      expect(
        note({
          anchor_match: {
            matched: 0,
            ebook_chapters: 24,
            confidence: "user_anchored",
          },
        }).text,
      ).toBe(
        "Using your sync points — the audiobook's chapters didn't line up with the book's, so they're set aside.",
      );
    });

    it("tells marks that don't line up from no marks at all", () => {
      expect(note({ audio_chapter_marks: 12 }).text).toMatch(
        /^The audio's chapter marks couldn't be aligned with this ebook/,
      );
      expect(note({ audio_chapter_marks: 0 }).text).toMatch(
        /^No chapter marks in the audio/,
      );
    });
  });

  describe("the labels", () => {
    it("name the count, the length and one narration by file name", () => {
      const book = aligned({
        audio_files: [
          file(1, 10, "Frank Herbert/Dune/Dune (Full Cast).m4b"),
          file(2, 8),
        ],
        ebook: {
          total_chars: 100,
          chapters: [{ title: "One", spine_index: 0, percent: 0 }],
        },
      });

      expect(linkPreview(book, SEQUENCE).ebook.label).toBe("Ebook · 1 chapter");
      expect(linkPreview(book, SEQUENCE).audio.label).toBe(
        "Audiobook · 2 files · 18h 00m",
      );
      expect(linkPreview(book, narration(1)).audio.label).toBe(
        "Audiobook · Dune (Full Cast).m4b · 10h 00m",
      );
    });

    it("fall back to the percent of an unmeasured ebook", () => {
      const { ebook, audio } = linkPreview(aligned(), SEQUENCE);

      expect(ebook.label).toBe("Ebook · percent of text");
      expect(ebook.ticks).toEqual([]);
      expect(audio.label).toBe("Audiobook · 10h 00m");
    });
  });

  it("draws no marker and lists nothing without a place in either format", () => {
    const preview = linkPreview(aligned(), SEQUENCE);

    expect(preview.ebook.markers).toEqual([]);
    expect(preview.audio.markers).toEqual([]);
    expect(preview.legend).toEqual([]);
  });

  it("offsets chapter ticks by the files before them and thins a crowded lane", () => {
    const crowded = {
      ...file(1, 1),
      chapter_starts: Array.from({ length: 200 }, (_, i) => i * 18),
    };
    const book = aligned({
      audio_files: [file(2, 1), { ...file(3, 1), chapter_starts: [0, 1800] }],
    });

    expect(linkPreview(book, SEQUENCE).audio.ticks).toEqual([0.5, 0.75]);
    expect(
      linkPreview(aligned({ audio_files: [crowded] }), SEQUENCE).audio.ticks
        .length,
    ).toBeLessThanOrEqual(48);
  });
});

describe("savedChoice", () => {
  it("is the saved one, and a sequence without a link", () => {
    expect(savedChoice(aligned({ audio_files: TWO }))).toEqual(SEQUENCE);
    expect(
      savedChoice(
        aligned({
          audio_files: TWO,
          link: link({ mode: "narrations", primary_book_file_id: 2 }),
        }),
      ),
    ).toEqual(narration(2));
  });

  it("falls back to the first file when the saved narration is gone", () => {
    expect(
      savedChoice(
        aligned({
          audio_files: TWO,
          link: link({ mode: "narrations", primary_book_file_id: 9 }),
        }),
      ),
    ).toEqual(narration(1));
  });

  it("is a sequence for one file, whatever was saved", () => {
    expect(
      savedChoice(
        aligned({
          link: link({ mode: "narrations", primary_book_file_id: 1 }),
        }),
      ),
    ).toEqual(SEQUENCE);
  });
});

describe("unlinkCopy", () => {
  it.each([
    [0, "Your ebook and audiobook will keep separate places again."],
    [
      1,
      "Your ebook and audiobook will keep separate places again. The sync point you set is discarded.",
    ],
    [
      3,
      "Your ebook and audiobook will keep separate places again. The 3 sync points you set are discarded.",
    ],
  ])("says what %i sync points lose", (count, copy) => {
    expect(unlinkCopy(count)).toBe(copy);
  });
});
