import { resolve } from "node:path";
import { type APIRequestContext, expect, test } from "@playwright/test";
import type { ServerLibrary } from "../data/settings";
import { withLock } from "./lock";

/** The lock every save of the server-wide library paths holds, a test that moves them for its whole length included. */
export const LIBRARY_LOCK = "library-settings";

/** Extra time a hook or test gets to queue behind other tests that hold the library lock. */
const LIBRARY_LOCK_WAIT_MS = 180_000;

/** Runs `fn` under the library lock, with the wait for it not counted against the caller's own timeout. */
function withLibraryLock<T>(fn: () => Promise<T>): Promise<T> {
  test.setTimeout(test.info().timeout + LIBRARY_LOCK_WAIT_MS);
  return withLock(LIBRARY_LOCK, fn);
}

/**
 * Absolute path to the committed EPUB fixtures (`<repo>/test_data/epubs`).
 * The scanner recurses, so this picks up both the deterministic synthetic
 * EPUBs under `generated/` and the public-domain EPUBs under
 * `public_domain/`. Resolved from this file's `__dirname` so the spec
 * doesn't care which working directory Playwright was launched from.
 */
export function fixturesDir(): string {
  // tests/utils/ -> tests/ -> playwright/ -> ui_tests/ -> <repo>
  return resolve(__dirname, "..", "..", "..", "..", "test_data", "epubs");
}

/**
 * Absolute path to the committed audiobook fixtures
 * (`<repo>/test_data/audiobooks`). Contains both synthetic generated
 * MP3s and real public-domain LibriVox recordings. The audiobook indexer
 * walks this tree the same way the ebook scanner walks `epubs/`.
 */
export function audiobookFixturesDir(): string {
  return resolve(__dirname, "..", "..", "..", "..", "test_data", "audiobooks");
}

/**
 * Seed the running server when it does not already serve these paths with
 * `expectedCount` books, and otherwise wait for its worker to drain. Seeding
 * POSTs the fixtures path(s) to `/api/settings`, then polls `GET /api/ebooks`
 * until the indexer has surfaced `expectedCount` books. Indexing runs in a
 * `tokio::spawn` after the settings write returns, so we cannot rely on the
 * POST response alone.
 *
 * `expectedCount` is the *total* number of books `/api/ebooks` should
 * return — both ebooks and audiobooks ride on the unified landing-page
 * query (`db::library_from_db_combined`). When `audiobookLibraryPath` is
 * `null` (the default) the count is just the ebook total.
 */
export async function seedLibrary(
  request: APIRequestContext,
  ebookLibraryPath: string,
  expectedCount: number,
  audiobookLibraryPath: string | null = null,
): Promise<void> {
  // The library paths are server-wide, so the read-modify-write and the wait for the
  // rescans hold the lock a test that moves the libraries holds for its whole length.
  // Never call this from inside such a test: the lock is not re-entrant.
  await withLibraryLock(() =>
    seedLibraryUnlocked(
      request,
      ebookLibraryPath,
      expectedCount,
      audiobookLibraryPath,
    ),
  );
}

/**
 * `seedLibrary` without the test-bound lock, for `globalSetup`, which takes it itself.
 * A server already on these paths with the expected count costs two reads and the
 * wait for an idle worker.
 */
export async function seedLibraryUnlocked(
  request: APIRequestContext,
  ebookLibraryPath: string,
  expectedCount: number,
  audiobookLibraryPath: string | null = null,
): Promise<void> {
  const current = await currentLibrary(request);
  // When no explicit audiobook path is passed, preserve whatever the
  // server already has so parallel specs don't wipe each other's data.
  audiobookLibraryPath ??= current.audiobook_library_path ?? null;
  const seeded =
    current.ebook_library_path === ebookLibraryPath &&
    (current.audiobook_library_path ?? null) === audiobookLibraryPath &&
    (await bookCount(request)) >= expectedCount;
  if (!seeded) {
    await saveLibraryPaths(request, ebookLibraryPath, audiobookLibraryPath);
    await pollForBookCount(request, expectedCount);
  }
  await waitForWorkerIdle(request);
}

/**
 * Rescan both libraries and wait for the books and the worker to settle: the one way
 * a spec forces a scan, since `seedLibrary` returns at once on a server already seeded.
 */
export async function rescanLibrary(
  request: APIRequestContext,
  expectedCount: number,
): Promise<void> {
  // Locked as `seedLibrary` is, and for the same reason.
  await withLibraryLock(async () => {
    const scanned = await request.post("/api/scan-library");
    expect(scanned.status(), "POST /api/scan-library failed").toBe(200);
    await pollForBookCount(request, expectedCount);
    await waitForWorkerIdle(request);
  });
}

async function currentLibrary(
  request: APIRequestContext,
): Promise<Partial<ServerLibrary>> {
  const current = await request.get("/api/settings");
  if (current.status() !== 200) return {};
  const body: Partial<ServerLibrary> = await current.json();
  return body;
}

/** How many books `/api/ebooks` lists, or -1 when it does not answer with a list. */
async function bookCount(request: APIRequestContext): Promise<number> {
  const resp = await request.get("/api/ebooks");
  if (resp.status() !== 200) return -1;
  const body: { books?: unknown[] } = await resp.json();
  return Array.isArray(body.books) ? body.books.length : -1;
}

/**
 * Wait until the server's background tasks have drained, including the ones a scan
 * queues behind itself. A scan the server runs next waits behind them, and the book
 * request import awaits one.
 */
export async function waitForWorkerIdle(
  request: APIRequestContext,
): Promise<void> {
  let idleReads = 0;
  await expect
    .poll(
      async () => {
        const resp = await request.get("/api/worker/status");
        const active = resp.status() === 200 ? (await resp.json()).active : [];
        idleReads =
          resp.status() === 200 && active.length === 0 ? idleReads + 1 : 0;
        return idleReads;
      },
      {
        message: "the server's background tasks never finished",
        timeout: 240_000,
        intervals: [500, 1_000, 2_000],
      },
    )
    .toBeGreaterThanOrEqual(3);
}

/**
 * Seed only the audiobook library while preserving any existing ebook
 * library path. Reads the current settings first so parallel specs that
 * share the same server don't lose their ebook data.
 */
export async function seedAudiobookLibrary(
  request: APIRequestContext,
  audiobookLibraryPath: string,
  expectedCount: number,
): Promise<void> {
  // Locked as `seedLibrary` is, and for the same reason.
  await withLibraryLock(async () => {
    const current = await currentLibrary(request);

    await saveLibraryPaths(
      request,
      current.ebook_library_path ?? null,
      audiobookLibraryPath,
    );

    await pollForBookCount(request, expectedCount);
    await waitForWorkerIdle(request);
  });
}

/** Saves both library paths, then rescans both: the save alone rescans only the ebooks. */
async function saveLibraryPaths(
  request: APIRequestContext,
  ebookLibraryPath: string | null,
  audiobookLibraryPath: string | null,
): Promise<void> {
  const saved = await request.post("/api/settings", {
    data: {
      ebook_library_path: ebookLibraryPath,
      audiobook_library_path: audiobookLibraryPath,
    },
  });
  expect(saved.status(), "POST /api/settings failed").toBe(200);
  if (audiobookLibraryPath === null) return;
  const scanned = await request.post("/api/scan-library");
  expect(scanned.status(), "POST /api/scan-library failed").toBe(200);
}

async function pollForBookCount(
  request: APIRequestContext,
  expectedCount: number,
): Promise<void> {
  // Poll until the indexer's reindex task has populated the DB. The 45s
  // budget covers cold starts on the GitHub-hosted Linux runner, where
  // indexing the full public-domain set (including an 84 MB Count of Monte
  // Cristo) measured 27–36s in practice. Healthy local runs settle in <1s.
  await expect
    .poll(() => bookCount(request), {
      message: `expected at least ${expectedCount} books from /api/ebooks after seeding`,
      timeout: 45_000,
      intervals: [100, 200, 500, 1_000, 2_000],
    })
    .toBeGreaterThanOrEqual(expectedCount);
}
