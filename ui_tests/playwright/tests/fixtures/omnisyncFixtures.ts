import { CrossFormatRequests } from "../apiRequests/CrossFormatRequests";
import { OmnisyncRequests } from "../apiRequests/OmnisyncRequests";
import { ProgressRequests } from "../apiRequests/ProgressRequests";
import { isAudioFormat } from "../data/bookDetail";
import type { LibraryBook } from "../data/ebooks";
import type {
  NarratedBook,
  OmnisyncAudioSource,
  OmnisyncBook,
  OmnisyncChoices,
  OmnisyncFile,
  OmnisyncSettings,
  OmnisyncStatus,
  QueueBook,
} from "../data/omnisync";
import { ListenPage } from "../pages/ListenPage";
import { withLock } from "../utils/lock";
import { OmnisyncStub } from "../utils/omnisyncStub";
import { cleanupSet } from "./lifecycle";
import { QUEUE_BOOK, WORD_BOOK } from "./omnisync_books";
import { test as base, expect } from "./pageFixtures";

export { expect };

type OmnisyncFixtures = {
  /**
   * Held for the whole test: the switch, the queue and the reserved books are
   * server-wide, so the Omnisync tests of every spec file run one at a time.
   */
  omnisyncLock: undefined;
  omnisyncStub: OmnisyncStub;
  omnisyncRequests: OmnisyncRequests;
  /** Omnisync off when the test starts and when it ends. */
  omnisyncOff: undefined;
  /** Omnisync on with its model installed; off again after the test. */
  omnisyncOn: undefined;
  /** `WORD_BOOK` with its second narration merged in and no map. */
  wordBook: NarratedBook;
  /** `QUEUE_BOOK` with no map. */
  queueBook: QueueBook;
  /** Generates a map through the API and waits for it to be ready. */
  mapBook: (book: OmnisyncBook, audio: OmnisyncAudioSource) => Promise<void>;
  readerCrossFormatRequests: CrossFormatRequests;
  readerProgressRequests: ProgressRequests;
  /** Books the worker's reader linked, unlinked after the test. */
  readerLinkedBookUuids: Set<string>;
  readerListenPage: ListenPage;
};

const POLL = { intervals: [200, 500, 1_000], timeout: 30_000 };

/** The uuid of the reserved book `title` once it lists an EPUB and an audio file. */
async function dualBookUuid(
  omnisync: OmnisyncRequests,
  listBooks: () => Promise<LibraryBook[]>,
  title: string,
): Promise<string> {
  let uuid: string | null = null;
  await expect
    .poll(
      async () => {
        const book = (await listBooks()).find((b) => b.title === title);
        if (
          !book?.unique_identifier ||
          !book.formats.some((f) => /^epub$/i.test(f)) ||
          !book.formats.some(isAudioFormat)
        )
          return false;
        uuid = book.unique_identifier;
        return (await omnisync.getStatus(uuid)).ok();
      },
      {
        ...POLL,
        timeout: 45_000,
        message: `${title} never surfaced with an EPUB and audio`,
      },
    )
    .toBe(true);
  if (uuid === null) throw new Error(`${title} has no uuid`);
  return uuid;
}

async function choicesOf(
  omnisync: OmnisyncRequests,
  uuid: string,
): Promise<OmnisyncChoices> {
  const read = await omnisync.getChoices(uuid);
  await expect(read, "read the generate choices").toBeOK();
  return read.json();
}

/** The book's one EPUB, and its audio file from `folder` (an audio file is named by its folder). */
function pick(
  choices: OmnisyncChoices,
  folder: string,
): { ebook: OmnisyncFile; audio: OmnisyncFile } {
  const ebook = choices.ebooks[0];
  const audio = choices.audio.find(
    (a) => "file" in a.source && a.label?.startsWith(`${folder}.`),
  );
  if (!ebook || !audio?.label || !("file" in audio.source)) {
    throw new Error(`no EPUB or no ${folder} audio among the choices`);
  }
  return {
    ebook: { id: ebook.book_file_id, label: ebook.label },
    audio: { id: audio.source.file, label: audio.label },
  };
}

async function clearMap(omnisync: OmnisyncRequests, uuid: string) {
  await expect(await omnisync.deleteMap(uuid), "remove the map").toBeOK();
}

async function setEnabled(omnisync: OmnisyncRequests, enabled: boolean) {
  const saved = await omnisync.putEnabled(enabled);
  await expect(saved, `turn Omnisync ${enabled ? "on" : "off"}`).toBeOK();
}

/** The fixtures for the Omnisync specs, over the suite admin's page fixtures. */
export const test = base.extend<OmnisyncFixtures>({
  // biome-ignore lint/correctness/noEmptyPattern: Playwright reads a fixture's dependencies from this pattern.
  omnisyncLock: async ({}, use, testInfo) => {
    // The wait for another file's Omnisync test counts against this one's timeout.
    testInfo.setTimeout(testInfo.timeout + 180_000);
    await withLock("omnisync", () => use(undefined));
  },

  // The specs and the server's stub meet in OMNISYNC_STUB_DIR, which
  // `just e2e-ci` and e2e.yml set for both; a dev server has no stub.
  omnisyncStub: async ({ omnisyncLock: _ }, use, testInfo) => {
    const dir = process.env.OMNISYNC_STUB_DIR;
    if (!dir) {
      if (process.env.CI) throw new Error("OMNISYNC_STUB_DIR is not set");
      testInfo.skip(true, "needs the stub aligner: run with `just e2e-ci`");
      return;
    }
    const stub = new OmnisyncStub(dir);
    stub.clear();
    await use(stub);
    stub.clear();
  },

  omnisyncRequests: async ({ request }, use) => {
    await use(new OmnisyncRequests(request));
  },

  omnisyncOff: async ({ omnisyncStub: _, omnisyncRequests }, use) => {
    await setEnabled(omnisyncRequests, false);
    await use(undefined);
    await setEnabled(omnisyncRequests, false);
  },

  omnisyncOn: async ({ omnisyncStub: _, omnisyncRequests }, use) => {
    await setEnabled(omnisyncRequests, true);
    // Turning it on installs the bundle `just e2e-ci` pre-placed in the data dir.
    await expect
      .poll(async () => {
        const read = await omnisyncRequests.getSettings();
        const settings: OmnisyncSettings = await read.json();
        if (settings.model.status === "failed") {
          throw new Error(
            `the speech model didn't install: ${settings.model.error}`,
          );
        }
        return settings.model.status;
      }, POLL)
      .toBe("installed");
    await use(undefined);
    await setEnabled(omnisyncRequests, false);
  },

  wordBook: async (
    { omnisyncStub: _, omnisyncRequests, ebooksRequests, mergeRequests },
    use,
  ) => {
    const listBooks = async (): Promise<LibraryBook[]> => {
      const listed = await ebooksRequests.getEbooks();
      return listed.ok() ? (await listed.json()).books : [];
    };
    const uuid = await dualBookUuid(
      omnisyncRequests,
      listBooks,
      WORD_BOOK.title,
    );
    // The second narration is its own book until it is merged in, once per server.
    let choices: OmnisyncChoices | null = null;
    await expect
      .poll(
        async () => {
          choices = await choicesOf(omnisyncRequests, uuid);
          const files = choices.audio.filter((a) => "file" in a.source);
          if (files.length === 2) return true;
          const second = (await listBooks()).find(
            (b) => b.title === WORD_BOOK.narrationBTitle,
          );
          if (second?.unique_identifier) {
            const merged = await mergeRequests.postMerge(
              second.unique_identifier,
              uuid,
            );
            await expect(merged, "merge in the second narration").toBeOK();
          }
          return false;
        },
        {
          ...POLL,
          timeout: 45_000,
          message: "Word for Word never got its second narration",
        },
      )
      .toBe(true);
    if (choices === null) throw new Error("no choices read");
    const a = pick(choices, WORD_BOOK.narrationA.folder);
    const b = pick(choices, WORD_BOOK.narrationB.folder);
    await clearMap(omnisyncRequests, uuid);
    await use({
      uuid,
      ebook: a.ebook,
      narrationA: a.audio,
      narrationB: b.audio,
    });
    await clearMap(omnisyncRequests, uuid);
  },

  queueBook: async (
    { omnisyncStub: _, omnisyncRequests, ebooksRequests },
    use,
  ) => {
    const uuid = await dualBookUuid(
      omnisyncRequests,
      async () => {
        const listed = await ebooksRequests.getEbooks();
        return listed.ok() ? (await listed.json()).books : [];
      },
      QUEUE_BOOK.title,
    );
    const { ebook, audio } = pick(
      await choicesOf(omnisyncRequests, uuid),
      QUEUE_BOOK.narration.folder,
    );
    await clearMap(omnisyncRequests, uuid);
    await use({ uuid, ebook, narration: audio });
    await clearMap(omnisyncRequests, uuid);
  },

  mapBook: async ({ omnisyncRequests }, use) => {
    await use(async (book, audio) => {
      const queued = await omnisyncRequests.postGenerate(
        book.uuid,
        book.ebook.id,
        audio,
      );
      await expect(queued, "queue a map").toBeOK();
      await expect
        .poll(async () => {
          const read = await omnisyncRequests.getStatus(book.uuid);
          const status: OmnisyncStatus = await read.json();
          if (status.state === "failed") {
            throw new Error(`the map failed: ${status.request?.reason}`);
          }
          return status.state;
        }, POLL)
        .toBe("ready");
    });
  },

  readerCrossFormatRequests: async ({ readerRequest }, use) => {
    await use(new CrossFormatRequests(readerRequest));
  },

  readerProgressRequests: async ({ readerRequest }, use) => {
    await use(new ProgressRequests(readerRequest));
  },

  readerLinkedBookUuids: async ({ readerCrossFormatRequests }, use) =>
    cleanupSet(
      use,
      (uuid: string) => readerCrossFormatRequests.postUnlink(uuid),
      (uuid) => `unlink ${uuid} as the reader`,
    ),

  readerListenPage: async ({ readerPage }, use) => {
    await use(new ListenPage(readerPage));
  },
});
