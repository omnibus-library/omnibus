import { nowSecs } from "../format";
import { afterListeningSaves } from "./audio";
import { toBook } from "./books";
import type { BookUuid, UserId } from "./core";
import { fetchJson, inOrder, ok, send, utcOffsetMinutes } from "./core";
import {
  getAlignment,
  getBookmarks,
  getCrossFormatResume,
  getDeleteBookmarkUrl,
  getDeleteCrossFormatLinkUrl,
  getDeleteHighlightUrl,
  getDeleteReadUrl,
  getEbookChapters,
  getGetBookInsightsUrl,
  getGetProgressUrl,
  getGetReadStatusUrl,
  getHighlights,
  getPatchHighlightColorUrl,
  getPatchHighlightNoteUrl,
  getPostCrossFormatFollowUrl,
  getPostCrossFormatLinkUrl,
  getPostSyncPointUrl,
  getReadSessions,
  getReads,
  getRecentProgress,
  postBookmark,
  postHighlight,
  postProgress,
  putReadStatus,
  postSessions as sendSessions,
} from "./generated/omnibus";
import type {
  AlignmentViewOutput,
  BookInsights as BookInsightsWire,
  Bookmark as BookmarkWire,
  BookProgress as BookProgressWire,
  ChapterListResponse,
  CrossFormatResumeOutput as CrossFormatResume,
  Highlight as HighlightWire,
  ProgressRecord as PositionWire,
  ReadingAttempt as ReadingAttemptWire,
  ReadingStatus as ReadingStatusWire,
  ReadStatus as ReadState,
  ReadStatusRecord as ReadStatusWire,
  ResumePoint as ResumePointWire,
  SessionLogEntry as SessionLogEntryWire,
  SessionReport as SessionReportWire,
} from "./generated/schemas";
import {
  BookInsights as BookInsightsSchema,
  BookProgress as BookProgressSchema,
  ReadStatusRecord as ReadStatusRecordSchema,
} from "./generated/schemas";
import { type AudienceChoice, audienceBody } from "./sharedNotes";

/** The screen's shape of one `GET /api/progress/recent` entry. */
export function toResumePoint({
  record,
  book,
  linked,
  playback_rate,
  audio_part,
  audio_part_count,
}: ResumePointWire) {
  // A low-confidence block measured the container's marks, which read as a part.
  const chapters =
    record.resolved?.confidence === "high" ? record.resolved : null;
  return {
    // The progress row's own uuid, not the resolved book's: merged books share one.
    key: `${record.book_uuid}:${record.format}`,
    book: toBook(book),
    format: record.format,
    fileId: record.book_file_id ?? null,
    formats: book.formats ?? [],
    percent: record.progress_percent ?? null,
    positionSeconds: record.audio_position_seconds ?? null,
    totalSeconds: record.total_duration_seconds ?? null,
    playbackRate: playback_rate ?? null,
    linked: linked ?? false,
    chapter: chapters?.chapter_ordinal ?? null,
    chaptersTotal: chapters?.chapters_total ?? null,
    part: audio_part ?? null,
    partCount: audio_part_count ?? null,
  };
}

export type ResumePoint = ReturnType<typeof toResumePoint>;

/** The reader's most recent reading and listening positions, newest first; `userId` reads another reader's. */
export async function fetchRecentProgress(
  limit: number,
  userId: UserId | null = null,
): Promise<ResumePoint[]> {
  const params = { limit, user_id: userId ?? undefined };
  return ok(await getRecentProgress(params)).map(toResumePoint);
}

/** Where the reader stands in one format: a CFI or a percent, or seconds into the audio. */
function toPosition(wire: PositionWire) {
  return {
    cfi: wire.epub_cfi ?? null,
    percent: wire.progress_percent ?? null,
    // A CFI the server placed for a percent-only row, such as a Kobo's.
    derivedCfi: wire.derived_epub_cfi ?? null,
    audioSeconds: wire.audio_position_seconds ?? null,
    updatedAt: wire.client_updated_at,
  };
}

/** The screen's shape of `GET /api/progress/{uuid}`: a position per format, `null` if never opened. */
export function toProgress(wire: BookProgressWire | null) {
  const at = (format: PositionWire["format"]) => {
    const record = wire?.records.find((r) => r.format === format);
    return record ? toPosition(record) : null;
  };
  return { reading: at("epub"), listening: at("audio") };
}

export type Progress = ReturnType<typeof toProgress>;
export type Position = NonNullable<Progress["reading"]>;

/** The reader's saved positions in a book, one per format. */
export async function fetchProgress(uuid: BookUuid): Promise<Progress> {
  const data = await fetchJson(
    getGetProgressUrl(encodeURIComponent(uuid)),
    BookProgressSchema.nullable(),
  );
  return toProgress(data);
}

const positionWrites = new Map<string, Promise<void>>();

/** Saves where the reader stands: an anchor (`comic-page:N`, `pdf-page:N`, a CFI) and the whole-book percent, which an EPUB leaves out until its figure is exact. */
export function saveReadingPosition(
  uuid: BookUuid,
  position: { anchor: string; percent?: number },
): Promise<void> {
  // The server keeps the later of two equal-timestamp writes, so a book's writes must not overtake each other.
  return inOrder(positionWrites, uuid, async () => {
    ok(
      await postProgress({
        book_uuid: uuid,
        format: "epub",
        epub_cfi: position.anchor,
        progress_percent: position.percent,
        client_updated_at: nowSecs(),
      }),
    );
  });
}

export type SessionReport = SessionReportWire;

/** Reports reading sittings, best-effort: `keepalive` lets an unload flush finish, and a lost batch costs one heartbeat of stats. */
export async function postSessions(reports: SessionReport[]): Promise<void> {
  if (reports.length === 0) return;
  await sendSessions(reports, { keepalive: true }).catch(() => {});
}

/** The screen's shape of `GET /api/books/{uuid}/alignment`. */
export function toAlignment(wire: AlignmentViewOutput) {
  return {
    chapters:
      wire.ebook?.chapters.map((c) => ({
        title: c.title,
        percent: c.percent,
        spineIndex: c.spine_index ?? 0,
        anchorPath: c.anchor_path ?? null,
      })) ?? null,
    audioFiles: wire.audio_files.map((f) => ({
      id: f.book_file_id,
      seconds: f.duration_seconds,
      /** The file's name, without the library folders above it. */
      name: f.label.split("/").at(-1) || f.label,
      /** Where each chapter starts, in seconds from the start of the file. */
      chapterStarts: f.chapter_starts,
    })),
    anchorPairs: wire.anchor_pairs ?? [],
    /** How the mapping is anchored; `null` when it goes by proportion, or the link is stale. */
    match: wire.anchor_match
      ? {
          matched: wire.anchor_match.matched,
          chapters: wire.anchor_match.ebook_chapters,
          bySyncPoints: wire.anchor_match.confidence === "user_anchored",
        }
      : null,
    /** How many chapter marks the audio has that could have matched the ebook's. */
    audioMarks: wire.audio_chapter_marks ?? 0,
    reading: wire.reading ? { percent: wire.reading.percent ?? null } : null,
    listening: wire.listening
      ? {
          fileId: wire.listening.book_file_id ?? null,
          seconds: wire.listening.seconds,
        }
      : null,
    link: wire.link
      ? {
          stale: wire.link.stale,
          follow: wire.link.follow ?? false,
          confirmedAt: wire.link.confirmed_at,
          mode: wire.link.mode,
          fileId: wire.link.primary_book_file_id ?? null,
          syncPoints: wire.link.user_anchors ?? 0,
        }
      : null,
  };
}

export type Alignment = ReturnType<typeof toAlignment>;

/** How the ebook and audiobook line up: chapters, audio files, link and both positions. */
export async function fetchAlignment(uuid: BookUuid): Promise<Alignment> {
  return toAlignment(ok(await getAlignment(encodeURIComponent(uuid))));
}

/** The screen's shape of `GET /api/ebooks/{uuid}/chapters`; the entries arrive in reading order (by spine document, table-of-contents order inside one), so the table-of-contents `ordinal` is dropped. */
export function toChapterList(wire: ChapterListResponse) {
  return {
    hasText: wire.has_text,
    spineCount: wire.spine_count,
    chapters: wire.chapters.map((c) => ({
      title: c.title,
      spineIndex: c.spine_index,
    })),
  };
}

export type ChapterList = ReturnType<typeof toChapterList>;

/** A book's table of contents (a PDF's outline) and how many spine documents, or pages, it has. */
export async function fetchChapterList(uuid: BookUuid): Promise<ChapterList> {
  return toChapterList(ok(await getEbookChapters(encodeURIComponent(uuid))));
}

/** Where the reader is with a book: one of the six statuses, worked out by the server from their reads. */
export type ReadStatusValue = ReadingStatusWire;

/** The three-value status older clients know, sent beside the full one. */
export function legacyStatus(status: ReadStatusValue): ReadState {
  switch (status) {
    case "unread":
    case "want_to_read":
      return "unread";
    case "reading":
    case "rereading":
    case "dnf":
      return "reading";
    case "finished":
      return "finished";
  }
}

function toReadStatus(wire: ReadStatusWire) {
  return {
    // A server that predates the six statuses sends only the legacy one.
    status: wire.reading_status ?? wire.status,
    finishedAt: wire.finished_at ?? null,
    startedAt: wire.started_at ?? null,
    stoppedAt: wire.stopped_at ?? null,
    readCount: wire.read_count ?? 0,
    hasFinishedRead: wire.has_finished_read ?? wire.status === "finished",
  };
}

export type ReadStatusRecord = ReturnType<typeof toReadStatus>;

/** The reader's read status for a book, or `null` when they never set one. */
export async function fetchReadStatus(
  uuid: BookUuid,
): Promise<ReadStatusRecord | null> {
  const data = await fetchJson(
    getGetReadStatusUrl(encodeURIComponent(uuid)),
    ReadStatusRecordSchema.nullable(),
  );
  return data && toReadStatus(data);
}

/** Chooses a status, dated now; the answer is the status the server worked out, which can differ from the choice. */
export async function saveReadStatus(
  uuid: BookUuid,
  status: ReadStatusValue,
): Promise<ReadStatusRecord> {
  return toReadStatus(
    ok(
      await putReadStatus({
        book_uuid: uuid,
        reading_status: status,
        status: legacyStatus(status),
        at: nowSecs(),
      }),
    ),
  );
}

function toRead(wire: ReadingAttemptWire) {
  return {
    id: wire.id,
    number: wire.number,
    startedAt: wire.started_at ?? null,
    endedAt: wire.ended_at ?? null,
    outcome: wire.outcome,
    furthestPercent: wire.furthest_percent ?? null,
    seconds: wire.seconds,
  };
}

/** One of the reader's reads of a book. */
export type Read = ReturnType<typeof toRead>;

/** The reader's reads of a book, newest first. */
export async function fetchReads(uuid: BookUuid): Promise<Read[]> {
  return ok(await getReads(encodeURIComponent(uuid))).map(toRead);
}

/** One sitting in a read: when it began, how long, and whether it was read, listened or both. */
export type Sitting = {
  startedAt: number;
  seconds: number;
  format: SessionLogEntryWire["format"];
};

/** Every sitting in one read, newest first. */
export async function fetchReadSessions(id: number): Promise<Sitting[]> {
  return ok(await getReadSessions(id)).map((e) => ({
    startedAt: e.started_at,
    seconds: e.seconds,
    format: e.format,
  }));
}

/** Deletes one read; the status is worked out again from the reads left. */
export async function deleteRead(id: number): Promise<void> {
  await send(getDeleteReadUrl(id), "DELETE");
}

/**
 * Moves the reader's place in one format to the start, dated now, for a reread. A PDF or comic
 * keeps its anchor kind at page 0; an ebook is percent 0 with no CFI. Audio starts at one
 * second: the server refuses a write under a second over a position deep in the same file,
 * as the trace of a player tearing down.
 */
export async function saveStartPosition(
  uuid: BookUuid,
  start:
    | { format: "epub"; anchor: string | null }
    | { format: "audio"; fileId: number | null },
): Promise<void> {
  const at = nowSecs();
  if (start.format === "audio") {
    const fileId = start.fileId;
    // Behind the player's saves still queued, so none of them lands over the start.
    await afterListeningSaves(uuid, async () => {
      ok(
        await postProgress({
          book_uuid: uuid,
          format: "audio",
          audio_position_seconds: AUDIO_START_SECONDS,
          ...(fileId === null ? {} : { book_file_id: fileId }),
          client_updated_at: at,
        }),
      );
    });
    return;
  }
  const page = start.anchor?.match(/^(pdf|comic)-page:/)?.[1];
  await inOrder(positionWrites, uuid, async () => {
    ok(
      await postProgress({
        book_uuid: uuid,
        format: "epub",
        ...(page ? { epub_cfi: `${page}-page:0` } : {}),
        progress_percent: 0,
        client_updated_at: at,
      }),
    );
  });
}

/** Where a reread puts the audio: the server's teardown guard refuses anything under a second. */
export const AUDIO_START_SECONDS = 1;

/** How a book's audio files fit together: one after another, or each the whole book, `fileId` being the one to sync. */
export type LinkChoice =
  | { mode: "sequence"; fileId: null }
  | { mode: "narrations"; fileId: number };

/** Links the book's formats as `choice` says, or confirms the link again. */
export async function confirmLink(
  uuid: BookUuid,
  { mode, fileId }: LinkChoice,
): Promise<void> {
  await send(getPostCrossFormatLinkUrl(encodeURIComponent(uuid)), "POST", {
    book_uuid: uuid,
    mode,
    ...(fileId === null ? {} : { primary_book_file_id: fileId }),
  });
}

/** Removes the link and its sync points; both formats keep their own place. */
export async function unlinkFormats(uuid: BookUuid): Promise<void> {
  await send(getDeleteCrossFormatLinkUrl(encodeURIComponent(uuid)), "DELETE");
}

/** Turns follow mode on or off for a linked book. */
export async function setFollow(
  uuid: BookUuid,
  enabled: boolean,
): Promise<void> {
  await send(getPostCrossFormatFollowUrl(encodeURIComponent(uuid)), "POST", {
    enabled,
  });
}

/** The screen's shape of one saved passage; the placement fields are `null` for one the server can't place. */
export function toHighlight(wire: HighlightWire) {
  const audience: AudienceChoice = {
    audience: wire.audience ?? "private",
    clubIds: (wire.clubs ?? []).map((c) => c.id),
  };
  return {
    id: wire.id,
    bookUuid: wire.book_uuid,
    color: wire.color,
    text: wire.text ?? null,
    note: wire.note ?? null,
    noteHtml: wire.note_html ?? null,
    anchor: wire.epub_cfi_range ?? null,
    createdAt: wire.created_at,
    /** Who can see it besides you, as it stands now. */
    audience,
    byAssistant: wire.by_assistant ?? false,
    spineIndex: wire.spine_index ?? null,
    chapterTitle: wire.chapter_title ?? null,
    percentThroughBook: wire.percent_through_book ?? null,
  };
}

export type Highlight = ReturnType<typeof toHighlight>;
export type HighlightColor = HighlightWire["color"];

/** The reader's saved passages in a book. */
export async function fetchHighlights(uuid: BookUuid): Promise<Highlight[]> {
  return ok(await getHighlights(encodeURIComponent(uuid))).map(toHighlight);
}

/** Saves a passage the reader marked; `anchor` is an EPUB range CFI or a PDF `pdf:` anchor. Only-me is left out of the body, as the server's default. */
export async function createHighlight(
  uuid: BookUuid,
  passage: {
    anchor: string;
    color: HighlightColor;
    text: string;
    audience?: AudienceChoice;
  },
): Promise<Highlight> {
  const shared =
    passage.audience && passage.audience.audience !== "private"
      ? { audience: audienceBody(passage.audience) }
      : {};
  return toHighlight(
    ok(
      await postHighlight({
        book_uuid: uuid,
        epub_cfi_range: passage.anchor,
        color: passage.color,
        text: passage.text === "" ? null : passage.text,
        ...shared,
      }),
    ),
  );
}

export async function recolorHighlight(
  id: number,
  color: HighlightColor,
): Promise<void> {
  await send(getPatchHighlightColorUrl(String(id)), "PATCH", { color });
}

/** Puts `note` on a passage; `null` removes the note. */
export async function saveHighlightNote(
  id: number,
  note: string | null,
): Promise<void> {
  await send(getPatchHighlightNoteUrl(String(id)), "PATCH", { note });
}

export async function deleteHighlight(id: number): Promise<void> {
  await send(getDeleteHighlightUrl(String(id)), "DELETE");
}

function toBookmark(wire: BookmarkWire) {
  return {
    id: wire.id,
    position: wire.position,
    title: wire.title ?? null,
    createdAt: wire.created_at,
  };
}

export type Bookmark = ReturnType<typeof toBookmark>;

/** The reader's saved places in a book. */
export async function fetchBookmarks(uuid: BookUuid): Promise<Bookmark[]> {
  return ok(await getBookmarks(encodeURIComponent(uuid))).map(toBookmark);
}

/** Saves a place; `position` is an EPUB CFI or a PDF `pdf-page:N` anchor. */
export async function createBookmark(
  uuid: BookUuid,
  bookmark: { position: string; title: string | null },
): Promise<Bookmark> {
  return toBookmark(ok(await postBookmark({ book_uuid: uuid, ...bookmark })));
}

export async function deleteBookmark(id: number): Promise<void> {
  await send(getDeleteBookmarkUrl(String(id)), "DELETE");
}

export type { CrossFormatResume };

/** Where the other format has the reader, mapped onto the ebook; `null` when the route has no answer. */
export async function fetchCrossFormatResume(
  uuid: BookUuid,
): Promise<CrossFormatResume | null> {
  const res = await getCrossFormatResume(encodeURIComponent(uuid), {
    target: "epub",
    derive: "cfi",
  }).catch(() => null);
  return res?.status === 200 ? res.data : null;
}

/** Declares the spot the reader is at as matching their place in the other format. A 409 means the formats aren't linked. */
export async function declareSyncPoint(
  uuid: BookUuid,
  at: { fraction: number; cfi: string | null },
): Promise<void> {
  await send(getPostSyncPointUrl(encodeURIComponent(uuid)), "POST", {
    book_uuid: uuid,
    format: "epub",
    ebook_fraction: Math.min(Math.max(at.fraction, 0), 1),
    epub_cfi: at.cfi,
  });
}

function toInsights(wire: BookInsightsWire) {
  return {
    startedAt: wire.started_at,
    secondsTotal: wire.seconds_total,
    sessions: wire.sessions,
    sittingSeconds: wire.sitting_seconds ?? 0,
    longestSeconds: wire.longest_seconds,
    longestStartedAt: wire.longest_started_at,
    daily: wire.daily,
    asOfDay: wire.as_of_day,
  };
}

export type Insights = ReturnType<typeof toInsights>;

/** The reader's time in a book: when they started, how long, how often; `null` before a sitting of a minute. */
export async function fetchInsights(uuid: BookUuid): Promise<Insights | null> {
  const url = getGetBookInsightsUrl(encodeURIComponent(uuid), {
    utc_offset_minutes: utcOffsetMinutes(),
  });
  const data = await fetchJson(url, BookInsightsSchema.nullable());
  return data && toInsights(data);
}
