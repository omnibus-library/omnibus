import { resolve } from "node:path";
import { type APIRequestContext, expect, test } from "@playwright/test";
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
 * Seed the running server: POST the fixtures path(s) to `/api/settings`,
 * then poll `GET /api/ebooks` until the indexer has surfaced
 * `expectedCount` books. Indexing runs in a `tokio::spawn` after the
 * settings write returns, so we cannot rely on the POST response alone.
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
 * `seedLibrary` without the lock, for `globalSetup`, which runs before any worker
 * exists. Returns at once when the server already serves these paths with the
 * expected count and nothing is running, so the per-spec seeds cost two reads.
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
  if (
    current.ebook_library_path === ebookLibraryPath &&
    (current.audiobook_library_path ?? null) === audiobookLibraryPath &&
    (await alreadySeeded(request, expectedCount))
  ) {
    return;
  }

  await saveLibraryPaths(request, ebookLibraryPath, audiobookLibraryPath);

  await pollForBookCount(request, expectedCount);
  await waitForWorkerIdle(request);
}

type ServerLibraryPaths = {
  ebook_library_path?: string | null;
  audiobook_library_path?: string | null;
};

async function currentLibrary(
  request: APIRequestContext,
): Promise<ServerLibraryPaths> {
  const current = await request.get("/api/settings");
  return current.status() === 200
    ? ((await current.json()) as ServerLibraryPaths)
    : {};
}

/** True when the library already holds `expectedCount` books and no background task runs. */
async function alreadySeeded(
  request: APIRequestContext,
  expectedCount: number,
): Promise<boolean> {
  const books = await request.get("/api/ebooks");
  if (books.status() !== 200) return false;
  const body = (await books.json()) as { books?: unknown[] };
  if (!Array.isArray(body.books) || body.books.length < expectedCount) {
    return false;
  }
  const status = await request.get("/api/worker/status");
  return status.status() === 200 && (await status.json()).active.length === 0;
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
    if (
      (current.audiobook_library_path ?? null) === audiobookLibraryPath &&
      (await alreadySeeded(request, expectedCount))
    ) {
      return;
    }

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
    .poll(
      async () => {
        const resp = await request.get("/api/ebooks");
        if (resp.status() !== 200) return -1;
        const body = (await resp.json()) as { books?: unknown[] };
        return Array.isArray(body.books) ? body.books.length : -1;
      },
      {
        message: `expected at least ${expectedCount} books from /api/ebooks after seeding`,
        timeout: 45_000,
        intervals: [100, 200, 500, 1_000, 2_000],
      },
    )
    .toBeGreaterThanOrEqual(expectedCount);
}
