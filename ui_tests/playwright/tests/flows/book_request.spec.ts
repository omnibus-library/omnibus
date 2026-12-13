import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { bookRequests } from "../contracts/bookRequests";
import { audiobookReleasesFor, releasesFor } from "../data/bookRequests";
import type { EbookDetail, LibraryBook } from "../data/ebooks";
import { buildExternalBook } from "../data/scan";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { expect, test } from "../fixtures/pageFixtures";
import { failing } from "../utils/api";
import {
  audiobookFixturesDir,
  fixturesDir,
  seedLibrary,
  waitForWorkerIdle,
} from "../utils/seed";

// A configured download client makes the poller act on every picked request, so the tests
// that configure one must not overlap the one that stops at a pick; and every request starts
// a search, so the requests page's tests must not land on another test's mock Prowlarr.
test.describe.configure({ mode: "serial" });

test.describe("book request", () => {
  test.beforeAll("have an ebook library to add to", async ({ request }) => {
    test.setTimeout(300_000);
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
    await waitForWorkerIdle(request);
  });

  test("request an ebook from the wishlist and choose a version", async ({
    scanRequests,
    createdBookUuids,
    prowlarrFor,
    wishlistsPage,
    requestsPage,
    expectMutation,
  }) => {
    const book = buildExternalBook();
    const author = book.authors[0];
    let findings!: Awaited<ReturnType<typeof prowlarrFor>>;
    let release!: () => void;

    await test.step("wish for a book the library lacks", async () => {
      const added = await scanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      createdBookUuids.add((await added.json()).book_uuid);
    });

    await test.step("point the search at a Prowlarr that finds two versions", async () => {
      findings = await prowlarrFor(releasesFor(book));
      release = findings.holdSearches();
    });

    await test.step("request the ebook from the wishlist", async () => {
      await wishlistsPage.goto();
      await expect(wishlistsPage.requestButton(book.title)).toBeVisible();
      await expectMutation(bookRequests.start(), () =>
        wishlistsPage.requestEbook(book.title),
      );
      await requestsPage.assertDisplayed();
      await expect(requestsPage.paneTitle).toHaveText(book.title);
    });

    await test.step("see the request looking while the search runs", async () => {
      await expect(requestsPage.paneState).toHaveText("Looking");
      await expect(requestsPage.looking).toBeAttached();
      await expect(requestsPage.versions).toHaveCount(0);
    });

    await test.step("see the versions once the search finishes", async () => {
      release();
      await expect(requestsPage.paneState).toHaveText("Choose a version", {
        timeout: 10_000,
      });
      await expect(requestsPage.versions).toHaveCount(2);
      await expect(requestsPage.bestMatchBadges).toHaveCount(1);
      await expect(
        requestsPage.bestMatchOf(requestsPage.version("EPUB")),
      ).toBeVisible();
      expect(findings.searches).toEqual([`${book.title} ${author}`]);
    });

    await test.step("see where a version came from", async () => {
      const pdf = requestsPage.version("PDF");
      await expect(pdf).toContainText("E2E Library Ink");
      await expect(pdf).not.toContainText("127.0.0.1");
      const page = requestsPage.pageLinkOf(pdf);
      await expect(page).toHaveAttribute(
        "href",
        `https://e2e-library.example/details/${book.isbn13}-PDF`,
      );
      await expect(page).toHaveAttribute("target", "_blank");
    });

    await test.step("choose the best match", async () => {
      await expectMutation(bookRequests.choose(), () =>
        requestsPage.choose(requestsPage.version("EPUB")),
      );
      await expect(requestsPage.paneState).toHaveText("Version chosen");
      await expect(requestsPage.chosen).toContainText("EPUB");
      await expect(requestsPage.versions).toHaveCount(0);
    });
  });
  test("a reader who can only ask waits for an admin to pick the version", async ({
    askerScanRequests,
    createdBookUuids,
    prowlarrFor,
    askerWishlistsPage,
    askerRequestsPage,
    askerExpectMutation,
    requestsPage,
    expectMutation,
  }) => {
    const book = buildExternalBook();

    await test.step("wish for a book the library lacks", async () => {
      const added = await askerScanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      createdBookUuids.add((await added.json()).book_uuid);
      await prowlarrFor(releasesFor(book));
    });

    await test.step("request the ebook as a reader who can't pick versions", async () => {
      await askerWishlistsPage.goto();
      await askerExpectMutation(bookRequests.start(), () =>
        askerWishlistsPage.requestEbook(book.title),
      );
      await askerRequestsPage.assertDisplayed();
    });

    await test.step("see that an admin will pick a version, and no versions", async () => {
      await expect(askerRequestsPage.waitingForAdmin).toContainText(
        "An admin will pick a version",
        { timeout: 10_000 },
      );
      await expect(askerRequestsPage.versions).toHaveCount(0);
      await expect(askerRequestsPage.paneCancelButton).toBeVisible();
    });

    await test.step("find the book under Needs you as an admin", async () => {
      await requestsPage.goto();
      await expect(requestsPage.itemIn("Needs you", book.title)).toBeVisible();
      await requestsPage.select(book.title);
      await expect(requestsPage.versions).toHaveCount(2);
    });

    await test.step("choose the EPUB for the reader", async () => {
      await expectMutation(bookRequests.choose(), () =>
        requestsPage.choose(requestsPage.version("EPUB")),
      );
      await expect(requestsPage.paneState).toHaveText("Version chosen");
    });
  });

  test("cancel a request that found nothing", async ({
    askerScanRequests,
    createdBookUuids,
    prowlarrFor,
    askerWishlistsPage,
    askerRequestsPage,
    askerExpectMutation,
  }) => {
    const book = buildExternalBook();

    await test.step("wish for a book the library lacks, with no version to be found", async () => {
      const added = await askerScanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      createdBookUuids.add((await added.json()).book_uuid);
      await prowlarrFor([]);
    });

    await test.step("request the ebook as a reader who can't pick versions", async () => {
      await askerWishlistsPage.goto();
      await askerExpectMutation(bookRequests.start(), () =>
        askerWishlistsPage.requestEbook(book.title),
      );
      await askerRequestsPage.assertDisplayed();
    });

    await test.step("see that nothing was found", async () => {
      await expect(askerRequestsPage.paneState).toHaveText("Couldn’t find it", {
        timeout: 10_000,
      });
    });

    await test.step("cancel it and see Undo", async () => {
      await askerExpectMutation(bookRequests.cancel(), () =>
        askerRequestsPage.cancel(),
      );
      await expect(askerRequestsPage.paneState).toHaveText("Cancelled");
      await expect(askerRequestsPage.undoButton).toBeVisible();
    });
  });

  test("a requested ebook reaches Ready to read on the wished book", async ({
    scanRequests,
    ebooksRequests,
    libraryForImports,
    prowlarrFor,
    qbittorrentFor,
    wishlistsPage,
    requestsPage,
    expectMutation,
  }) => {
    test.setTimeout(180_000);
    const book = buildExternalBook();
    let uuid!: string;
    let client!: Awaited<ReturnType<typeof qbittorrentFor>>;
    const epub = join(fixturesDir(), "generated", "alpha.epub");

    await test.step("wish for a book the library lacks", async () => {
      const added = await scanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      uuid = (await added.json()).book_uuid;
      libraryForImports.books.add(uuid);
    });

    await test.step("find versions, and a download client that holds an EPUB", async () => {
      await prowlarrFor(releasesFor(book));
      client = await qbittorrentFor([
        { name: `Release/${book.title}.epub`, bytes: readFileSync(epub) },
      ]);
    });

    await test.step("request the ebook and choose the EPUB", async () => {
      await wishlistsPage.goto();
      await expectMutation(bookRequests.start(), () =>
        wishlistsPage.requestEbook(book.title),
      );
      await expect(requestsPage.versions).toHaveCount(2, {
        timeout: 10_000,
      });
      await expectMutation(bookRequests.choose(), () =>
        requestsPage.choose(requestsPage.version("EPUB")),
      );
    });

    await test.step("see it on its way", async () => {
      await expect(requestsPage.paneState).toHaveText("On its way", {
        timeout: 15_000,
      });
      await expect(requestsPage.percent).toHaveText("40%");
    });

    await test.step("see it ready to read once the download is done", async () => {
      client.finish();
      await expect(requestsPage.paneState).toHaveText("Ready to read", {
        timeout: 90_000,
      });
      await expect(requestsPage.paneCancelButton).toHaveCount(0);
    });

    await test.step("find the EPUB on the book that was wished for, once", async () => {
      const detail = await ebooksRequests.getEbook(uuid);
      await expect(detail).toBeOK();
      const { book_files }: EbookDetail = await detail.json();
      expect(book_files?.map((f) => f.format.toUpperCase())).toEqual(["EPUB"]);
      const listed = await ebooksRequests.getEbooks();
      const { books }: { books: LibraryBook[] } = await listed.json();
      expect(books.filter((b) => b.title === book.title)).toHaveLength(1);
    });

    await test.step("see the book still on the wishlist", async () => {
      await wishlistsPage.goto();
      await expect(wishlistsPage.row(book.title)).toBeVisible();
    });

    await test.step("leave the download where it was", async () => {
      expect(client.deleted).toEqual([]);
      expect(
        existsSync(join(client.saveDir, `Release/${book.title}.epub`)),
      ).toBe(true);
    });
  });

  test.describe("audiobook import", () => {
    // The audiobook library moves to a copy for these tests only.
    test.use({ audiobookImports: true });

    test("a requested audiobook reaches Ready to listen on the wished book", async ({
      scanRequests,
      ebooksRequests,
      libraryForImports,
      prowlarrFor,
      qbittorrentFor,
      wishlistsPage,
      requestsPage,
      expectMutation,
    }) => {
      test.setTimeout(180_000);
      const book = buildExternalBook();
      let uuid!: string;
      let client!: Awaited<ReturnType<typeof qbittorrentFor>>;
      let talesBefore!: number;
      // The title the scan gives the downloaded MP3s, from their album tag; the fixture library
      // may hold a book of it already, so the count is taken before and after.
      const TALES = "The Compiled Tales";
      const titled = async (title: string) => {
        const listed = await ebooksRequests.getEbooks();
        const { books }: { books: LibraryBook[] } = await listed.json();
        return books.filter((b) => b.title === title).length;
      };
      const tales = join(
        audiobookFixturesDir(),
        "generated",
        "grace_hopper_series",
        "the_compiled_tales",
      );

      await test.step("wish for a book the library lacks", async () => {
        const added = await scanRequests.postWishlistEntry(book);
        await expect(added).toBeOK();
        uuid = (await added.json()).book_uuid;
        libraryForImports.books.add(uuid);
        talesBefore = await titled(TALES);
      });

      await test.step("find an M4B and an MP3 version, and a download client that holds the MP3 folder", async () => {
        await prowlarrFor(audiobookReleasesFor(book));
        client = await qbittorrentFor(
          ["chapter01.mp3", "chapter02.mp3"].map((chapter) => ({
            name: `Release/${book.title}/${chapter}`,
            bytes: readFileSync(join(tales, chapter)),
          })),
        );
      });

      await test.step("request the audiobook and see both versions", async () => {
        await wishlistsPage.goto();
        await expectMutation(bookRequests.start("audiobook"), () =>
          wishlistsPage.requestAudiobook(book.title),
        );
        await expect(requestsPage.versions).toHaveCount(2, {
          timeout: 10_000,
        });
      });

      await test.step("choose the MP3 folder and see it on its way", async () => {
        await expectMutation(bookRequests.choose(), () =>
          requestsPage.choose(requestsPage.version("MP3")),
        );
        await expect(requestsPage.paneState).toHaveText("On its way", {
          timeout: 15_000,
        });
      });

      await test.step("see it ready to listen once the download is done", async () => {
        client.finish();
        await expect(requestsPage.paneState).toHaveText("Ready to listen", {
          timeout: 90_000,
        });
      });

      await test.step("find the MP3 folder on the book that was wished for, once", async () => {
        const detail = await ebooksRequests.getEbook(uuid);
        await expect(detail).toBeOK();
        const { book_files }: EbookDetail = await detail.json();
        expect(book_files?.map((f) => f.format.toUpperCase())).toEqual(["MP3"]);
        expect(await titled(book.title)).toBe(1);
        // The scan's own book for the folder was merged away, not left beside the wished one.
        expect(await titled(TALES)).toBe(talesBefore);
      });

      await test.step("leave the download where it was", async () => {
        expect(client.deleted).toEqual([]);
      });
    });
  });

  test("a release with only an executable shows Couldn't add it", async ({
    scanRequests,
    ebooksRequests,
    libraryForImports,
    prowlarrFor,
    qbittorrentFor,
    wishlistsPage,
    requestsPage,
    expectMutation,
  }) => {
    test.setTimeout(180_000);
    const book = buildExternalBook();
    let uuid!: string;

    await test.step("wish for a book, whose download is only an executable", async () => {
      const added = await scanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      uuid = (await added.json()).book_uuid;
      libraryForImports.books.add(uuid);
      await prowlarrFor(releasesFor(book));
      const client = await qbittorrentFor([
        { name: "Release/setup.exe", bytes: Buffer.from("MZ") },
      ]);
      client.finish();
    });

    await test.step("request the ebook and choose the EPUB", async () => {
      await wishlistsPage.goto();
      await expectMutation(bookRequests.start(), () =>
        wishlistsPage.requestEbook(book.title),
      );
      await expect(requestsPage.versions).toHaveCount(2, {
        timeout: 10_000,
      });
      await expectMutation(bookRequests.choose(), () =>
        requestsPage.choose(requestsPage.version("EPUB")),
      );
    });

    await test.step("see Couldn't add it, with a way to try again", async () => {
      await expect(requestsPage.paneState).toHaveText("Couldn’t add it", {
        timeout: 90_000,
      });
      await expect(requestsPage.tryAgain).toBeVisible();
      await expect(requestsPage.stuckDetail).toContainText("no ebook file");
    });

    await test.step("find no file on the book", async () => {
      const detail = await ebooksRequests.getEbook(uuid);
      await expect(detail).toBeOK();
      const { book_files }: EbookDetail = await detail.json();
      expect(book_files ?? []).toHaveLength(0);
    });
  });
});

test.describe("requests page", () => {
  test("show the requests page layout", async ({ requestsPage }) => {
    await test.step("open the requests page", async () => {
      await requestsPage.goto();
    });

    await test.step("check the page and its nav", async () => {
      await requestsPage.assertDisplayed();
      await requestsPage.topNav.assertDisplayed();
      await expect(requestsPage.heading).toBeVisible();
    });
  });

  test("open the requests page from the user menu", async ({
    readerLibraryPage,
    readerRequestsPage,
  }) => {
    await test.step("open the user menu from the library", async () => {
      await readerLibraryPage.goto();
      await readerLibraryPage.topNav.openUserMenu();
    });

    await test.step("follow Requests", async () => {
      await readerLibraryPage.topNav.openRequests();
      await readerRequestsPage.assertDisplayed();
    });
  });

  test("see every reader's requests and cancel your own", async ({
    adminSession,
    scanRequests,
    bookRequestsRequests,
    createdBookUuids,
    prowlarrFor,
    requestsPage,
    readerRequestsPage,
    expectMutation,
  }) => {
    const book = buildExternalBook();
    const admin = adminSession.user;
    let release!: () => void;

    await test.step("start a request that stays looking", async () => {
      const added = await scanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      const { book_uuid } = await added.json();
      createdBookUuids.add(book_uuid);
      release = (await prowlarrFor(releasesFor(book))).holdSearches();
      await expect(await bookRequestsRequests.startRequest(book_uuid)).toBeOK();
    });

    await test.step("see it as another reader, with who asked and no Cancel", async () => {
      await readerRequestsPage.goto();
      await expect(
        readerRequestsPage.itemIn("Looking", book.title),
      ).toContainText("Ebook · looking");
      await readerRequestsPage.select(book.title);
      await expect(readerRequestsPage.paneRequester).toContainText(
        admin.display_name ?? admin.username,
      );
      await expect(readerRequestsPage.paneCancelButton).toHaveCount(0);
    });

    await test.step("cancel it as the reader who asked", async () => {
      await requestsPage.goto();
      await requestsPage.select(book.title);
      await expect(requestsPage.openGroupToggle("Cancelled")).toHaveCount(0);
      await expectMutation(bookRequests.cancel(), () => requestsPage.cancel());
      await expect(requestsPage.paneState).toHaveText("Cancelled");
      await expect(requestsPage.paneCancelButton).toHaveCount(0);
      await expect(requestsPage.itemIn("Looking", book.title)).toHaveCount(0);
      release();
    });

    await test.step("find it under Cancelled, opened to show it", async () => {
      await expect(requestsPage.itemIn("Cancelled", book.title)).toContainText(
        "Ebook · cancelled",
      );
    });
  });

  test("start a request from the requests page", async ({
    scanRequests,
    createdBookUuids,
    prowlarrFor,
    requestsPage,
    expectMutation,
  }) => {
    const book = buildExternalBook();
    let uuid = "";
    let release!: () => void;

    await test.step("have a library book with no ebook and a search that holds", async () => {
      const added = await scanRequests.postPhysicalOnly(book);
      await expect(added).toBeOK();
      uuid = (await added.json()).book_uuid;
      createdBookUuids.add(uuid);
      release = (await prowlarrFor(releasesFor(book))).holdSearches();
    });

    await test.step("search for it and request it", async () => {
      await requestsPage.goto();
      await expectMutation(bookRequests.start(), () =>
        requestsPage.requestFromSearch(book.title),
      );
    });

    await test.step("see its request selected and looking", async () => {
      await requestsPage.assertSelected(uuid);
      await expect(requestsPage.addPanel).toBeHidden();
      await expect(requestsPage.itemIn("Looking", book.title)).toBeVisible();
      await expect(requestsPage.paneState).toHaveText("Looking");
      release();
    });
  });

  test("keep the search open when starting a request fails", async ({
    scanRequests,
    createdBookUuids,
    requestsPage,
    expectMutation,
  }) => {
    const book = buildExternalBook();

    await test.step("have a library book with no ebook", async () => {
      const added = await scanRequests.postPhysicalOnly(book);
      await expect(added).toBeOK();
      createdBookUuids.add((await added.json()).book_uuid);
    });

    await test.step("try to request it while the server fails", async () => {
      await requestsPage.goto();
      await requestsPage.forceServerError(bookRequests.start());
      await expectMutation(failing(bookRequests.start()), () =>
        requestsPage.requestFromSearch(book.title),
      );
    });

    await test.step("check the failure is told and nothing was started", async () => {
      await expect(requestsPage.startFailedText).toBeVisible();
      await expect(requestsPage.addPanel).toBeVisible();
      await expect(requestsPage.item(book.title)).toHaveCount(0);
    });
  });

  test("keep a request going when its cancel fails", async ({
    scanRequests,
    bookRequestsRequests,
    createdBookUuids,
    prowlarrFor,
    requestsPage,
    expectMutation,
  }) => {
    const book = buildExternalBook();
    let release!: () => void;

    await test.step("start a request that stays looking", async () => {
      const added = await scanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      const { book_uuid } = await added.json();
      createdBookUuids.add(book_uuid);
      release = (await prowlarrFor(releasesFor(book))).holdSearches();
      await expect(await bookRequestsRequests.startRequest(book_uuid)).toBeOK();
    });

    await test.step("try to cancel it while the server fails", async () => {
      await requestsPage.goto();
      await requestsPage.select(book.title);
      await requestsPage.forceServerError(bookRequests.cancel());
      await expectMutation(failing(bookRequests.cancel()), () =>
        requestsPage.cancel(),
      );
    });

    await test.step("check it is still looking and the failure is told", async () => {
      await expect(requestsPage.cancelFailedText).toBeVisible();
      await expect(requestsPage.paneState).toHaveText("Looking");
      await expect(requestsPage.itemIn("Looking", book.title)).toBeVisible();
      release();
    });
  });

  test("keep a request on the page once its wish is removed", async ({
    scanRequests,
    physicalRequests,
    bookRequestsRequests,
    createdBookUuids,
    requestsPage,
  }) => {
    const book = buildExternalBook();

    await test.step("request a wished book, then take it off the wishlist", async () => {
      const added = await scanRequests.postWishlistEntry(book);
      await expect(added).toBeOK();
      const { book_uuid } = await added.json();
      createdBookUuids.add(book_uuid);
      await expect(await bookRequestsRequests.startRequest(book_uuid)).toBeOK();
      await expect(
        await physicalRequests.deleteWishlistEntry(book_uuid),
      ).toBeOK();
    });

    await test.step("still find the request on the requests page", async () => {
      await requestsPage.goto();
      await expect(requestsPage.item(book.title)).toHaveCount(1);
    });
  });
});
