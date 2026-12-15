// What the Position sync dialog shows for a choice of audio files. Android and
// iOS build the same preview; the cases the three share are in the
// format-linking spec's scenarios.
import type { Alignment, LinkChoice } from "../../api";
import { formatHm, plural } from "../../format";
import { interpolatePairs, linkedFiles, listenedWithin } from "./readout";

/** What a marker stands for; `mapped` is drawn dashed. */
export type MarkerKind = "reading" | "mapped" | "listened";

export type LegendRow = { kind: MarkerKind; label: string; value: string };

/** How a jump will land: on matched chapters, close but estimated, or not at all while sync is paused. */
export type LinkNote = { tone: "ok" | "warn" | "estimate"; text: string };

/** One format from start to end; every place on it is a fraction of its length. */
export type Lane = {
  label: string;
  ticks: number[];
  /** Where one audio file ends and the next begins. */
  boundaries: number[];
  markers: { kind: MarkerKind; at: number }[];
};

export type LinkPreview = {
  ebook: Lane;
  audio: Lane;
  legend: LegendRow[];
  note: LinkNote;
};

/** Past this many, ticks merge into a smear. */
const MAX_TICKS = 48;

const SEQUENCE: LinkChoice = { mode: "sequence", fileId: null };

/** The choice the dialog opens on: the saved one, with the first file standing in for a narration that is gone. */
export function savedChoice({ link, audioFiles }: Alignment): LinkChoice {
  const first = audioFiles[0];
  // One file has nothing to choose, so it never confirms a mode the reader can't see.
  if (link?.mode !== "narrations" || !first || audioFiles.length < 2)
    return SEQUENCE;
  const held = audioFiles.find((f) => f.id === link.fileId) ?? first;
  return { mode: "narrations", fileId: held.id };
}

/** Whether the server worked its anchors out for `choice`: it does so for the saved link, or a sequence without one. */
function isServed({ link, audioFiles }: Alignment, choice: LinkChoice) {
  if (audioFiles.length < 2) return true;
  if (!link) return choice.mode === "sequence";
  return (
    link.mode === choice.mode &&
    (choice.mode === "sequence" || link.fileId === choice.fileId)
  );
}

function thinned(ticks: number[]): number[] {
  const step = Math.ceil(ticks.length / MAX_TICKS);
  return step > 1 ? ticks.filter((_, i) => i % step === 0) : ticks;
}

function noteFor(alignment: Alignment, served: boolean): LinkNote {
  const { link, match, audioMarks } = alignment;
  if (link?.stale)
    return {
      tone: "warn",
      text: "The audio files changed since you linked — sync is paused, and the alignment re-checks when you confirm again.",
    };
  if (!served)
    return {
      tone: "estimate",
      text: "This preview is an estimate. The chapters of the files you've chosen are matched when you confirm.",
    };
  if (match?.bySyncPoints)
    return {
      tone: "ok",
      text: "Using your sync points — the audiobook's chapters didn't line up with the book's, so they're set aside.",
    };
  if (match)
    return {
      tone: "ok",
      text: `${match.matched} of ${match.chapters} chapters matched — jumps land chapter-accurately.`,
    };
  return {
    tone: "estimate",
    text:
      audioMarks > 0
        ? "The audio's chapter marks couldn't be aligned with this ebook — the mapping is a straight percent-for-percent estimate, so jumps land close, not exact."
        : "No chapter marks in the audio — the mapping is a straight percent-for-percent estimate, so jumps land close, not exact.",
  };
}

function audioLabel(files: Alignment["audioFiles"], choice: LinkChoice) {
  const length = formatHm(files.reduce((sum, f) => sum + f.seconds, 0));
  if (choice.mode === "narrations")
    return ["Audiobook", files[0]?.name, length].filter(Boolean).join(" · ");
  return files.length > 1
    ? `Audiobook · ${files.length} files · ${length}`
    : `Audiobook · ${length}`;
}

/** Both lanes, their markers by name, and how exact a jump would be, for the choice on screen. */
export function linkPreview(
  alignment: Alignment,
  choice: LinkChoice,
): LinkPreview {
  const files = linkedFiles(alignment.audioFiles, choice);
  const total = files.reduce((sum, f) => sum + f.seconds, 0);
  const served = isServed(alignment, choice);
  const percent = alignment.reading?.percent ?? null;
  const reading = percent === null ? null : percent / 100;
  const mapped =
    reading === null || total <= 0
      ? null
      : interpolatePairs(
          served && !alignment.link?.stale ? alignment.anchorPairs : [],
          reading,
        );
  const listened = listenedWithin(alignment, files);

  const ticks: number[] = [];
  const boundaries: number[] = [];
  let start = 0;
  for (const file of total > 0 ? files : []) {
    if (start > 0) boundaries.push(start / total);
    for (const at of file.chapterStarts) ticks.push((start + at) / total);
    start += file.seconds;
  }

  const legend: LegendRow[] = [];
  const audioMarkers: Lane["markers"] = [];
  if (percent !== null)
    legend.push({
      kind: "reading",
      label: "You're reading",
      value: `${percent}%`,
    });
  if (mapped !== null) {
    audioMarkers.push({ kind: "mapped", at: mapped });
    legend.push({
      kind: "mapped",
      label: "Maps to the audio",
      value: `≈ ${formatHm(mapped * total)}`,
    });
  }
  if (listened !== null) {
    audioMarkers.push({ kind: "listened", at: listened });
    legend.push({
      kind: "listened",
      label: "Last listened",
      value: formatHm(listened * total),
    });
  }

  return {
    ebook: {
      label: alignment.chapters
        ? `Ebook · ${alignment.chapters.length} chapter${plural(alignment.chapters.length)}`
        : "Ebook · percent of text",
      ticks: thinned((alignment.chapters ?? []).map((c) => c.percent / 100)),
      boundaries: [],
      markers: reading === null ? [] : [{ kind: "reading", at: reading }],
    },
    audio: {
      label: audioLabel(files, choice),
      ticks: thinned(ticks),
      boundaries,
      markers: audioMarkers,
    },
    legend,
    note: noteFor(alignment, served),
  };
}

/** What Unlink says will happen. */
export function unlinkCopy(syncPoints: number): string {
  const apart = "Your ebook and audiobook will keep separate places again.";
  if (syncPoints <= 0) return apart;
  return syncPoints === 1
    ? `${apart} The sync point you set is discarded.`
    : `${apart} The ${syncPoints} sync points you set are discarded.`;
}
