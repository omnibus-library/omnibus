import { readStatus } from "../contracts/readStatus";
import { shelves } from "../contracts/shelves";
import { statusRule } from "../data/shelves";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { expect, test } from "../fixtures/pageFixtures";
import { failing } from "../utils/api";
import { fetchBookUuidByTitle } from "../utils/ebooks";
import { fixturesDir, seedLibrary } from "../utils/seed";

// The Overview's Shelves row links every shelf holding the book, and "Add to
// shelf" files it on a hand-picked shelf or takes it off. `standalone-forest` is reserved here,
// so each test makes a shelf of its own and asserts about that shelf alone.

const TARGET = FIXTURE_BOOKS.find((b) => b.slug === "standalone-forest")!;

// Reserved for the "status is not" test, which writes its read status.
const IS_NOT_BOOK = FIXTURE_BOOKS.find((b) => b.slug === "little-women")!;

// Only read: the series test opens its Overview and writes nothing.
const SERIES_BOOK = FIXTURE_BOOKS.find((b) => b.slug === "beta")!;

// One unbroken run far wider than a picker tile: it fits only by breaking
// mid-word.
const LONG_SHELF_LABEL = "W".repeat(90);

const NO_SHELF_TEXT = "On no shelves yet";

test.describe("book detail shelves", () => {
  test.beforeAll("seed the library", async ({ request }) => {
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
  });

  test("show the book detail shelves layout", async ({
    request,
    bookDetailPage,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);

    await test.step("open the book", async () => {
      await bookDetailPage.goto(uuid);
    });

    await test.step("check the page and its nav", async () => {
      await bookDetailPage.assertDisplayed();
      await bookDetailPage.topNav.assertDisplayed();
    });

    await test.step("check the Shelves row and its button", async () => {
      await expect(bookDetailPage.shelvesRow).toBeVisible();
      await expect(bookDetailPage.addToShelfButton).toBeVisible();
    });
  });

  test("show Add to shelf on a series book beside its series", async ({
    request,
    bookDetailPage,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, SERIES_BOOK.title);

    await test.step("open the book", async () => {
      await bookDetailPage.goto(uuid);
    });

    // The series fan is the book's own shelf; filing it elsewhere is still
    // on offer beside it.
    await test.step("check the series and the button both show", async () => {
      await expect(bookDetailPage.seriesShelf).toBeVisible();
      await expect(bookDetailPage.addToShelfButton).toBeVisible();
    });
  });

  test("add a book to a hand-picked shelf", async ({
    request,
    bookDetailPage,
    ownShelf,
    expectMutation,
  }) => {
    const { shelfPicker } = bookDetailPage;
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);
    const shelf = await test.step("make an empty hand-picked shelf", () =>
      ownShelf(LONG_SHELF_LABEL));
    const tile = shelfPicker.shelf(shelf.name);
    const onPage = bookDetailPage.shelfTile(shelf.id);

    await test.step("open the picker", async () => {
      await bookDetailPage.goto(uuid);
      await bookDetailPage.openShelfPicker();
    });

    await test.step("check it offers the empty shelf", async () => {
      await expect(shelfPicker.heading("Add to shelf")).toBeVisible();
      await expect(tile).not.toBeChecked();
      await expect(tile).toContainText("0 books");
      await expect(onPage).toHaveCount(0);
      await shelfPicker.assertShelfNameFits(shelf.name);
    });

    await test.step("add the book", async () => {
      await expectMutation(shelves.addBooks(shelf.id, [uuid]), () =>
        shelfPicker.toggle(shelf.name),
      );
    });

    // A hand-picked shelf's chip carries the × that takes the book off.
    await test.step("check the shelf holds the book", async () => {
      await expect(tile).toBeChecked();
      await expect(tile).toContainText("1 book");
      await expect(onPage).toHaveCount(1);
      await expect(onPage).toHaveText(shelf.name);
      await expect(
        bookDetailPage.shelfTakeOffButton(shelf.name),
      ).toBeAttached();
      await shelfPicker.assertShelfNameFits(shelf.name);
    });
  });

  test("take a book off a hand-picked shelf", async ({
    request,
    bookDetailPage,
    ownShelf,
    expectMutation,
  }) => {
    const { shelfPicker } = bookDetailPage;
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);
    const shelf = await test.step("make a shelf holding the book", () =>
      ownShelf("E2E Book Shelf", { book_uuids: [uuid] }));
    const tile = shelfPicker.shelf(shelf.name);
    const onPage = bookDetailPage.shelfTile(shelf.id);

    await test.step("open the picker", async () => {
      await bookDetailPage.goto(uuid);
      await bookDetailPage.openShelfPicker();
    });

    await test.step("check the shelf holds the book", async () => {
      await expect(tile).toBeChecked();
      await expect(tile).toContainText("1 book");
      await expect(onPage).toHaveCount(1);
    });

    await test.step("take the book off", async () => {
      await expectMutation(shelves.removeBook(shelf.id, uuid), () =>
        shelfPicker.toggle(shelf.name),
      );
    });

    await test.step("check the shelf is empty again", async () => {
      await expect(tile).not.toBeChecked();
      await expect(tile).toContainText("0 books");
      await expect(onPage).toHaveCount(0);
    });
  });

  test("show a smart shelf holding the book on its Shelves row", async ({
    request,
    bookDetailPage,
    ownShelf,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);
    // Henri Poincare wrote no other fixture, so the rule matches this book only.
    const shelf =
      await test.step("make a smart shelf matching the author", () =>
        ownShelf("E2E Rule Shelf", {
          kind: "smart",
          match_mode: "any",
          rules: [{ field: "author", op: "is", value: TARGET.authors[0]! }],
        }));

    await test.step("open the book", async () => {
      await bookDetailPage.goto(uuid);
    });

    // Its rules hold the book, so its chip has no × to take it off.
    await test.step("check the shelf shows as a smart one", async () => {
      await expect(bookDetailPage.shelfTile(shelf.id)).toHaveText(shelf.name);
      await expect(bookDetailPage.shelfTakeOffButton(shelf.name)).toHaveCount(
        0,
      );
      await expect(bookDetailPage.shelvesRow).not.toContainText(NO_SHELF_TEXT);
    });
  });

  test("list a smart shelf as automatic in the picker", async ({
    request,
    bookDetailPage,
    ownShelf,
  }) => {
    const { shelfPicker } = bookDetailPage;
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);
    const shelf =
      await test.step("make a smart shelf matching the author", () =>
        ownShelf("E2E Rule Shelf", {
          kind: "smart",
          match_mode: "any",
          rules: [{ field: "author", op: "is", value: TARGET.authors[0]! }],
        }));

    await test.step("open the picker", async () => {
      await bookDetailPage.goto(uuid);
      await bookDetailPage.openShelfPicker();
    });

    await test.step("check the picker lists it as automatic", async () => {
      await expect(shelfPicker.hint).toHaveText(
        "Only shelves you fill by hand are listed; smart shelves add books by their rules.",
      );
      await expect(shelfPicker.automaticShelves).toContainText("Automatic");
      await expect(shelfPicker.automaticShelf(shelf.id)).toContainText(
        shelf.name,
      );
      // A rule fills it, so there is nothing to tick.
      await expect(shelfPicker.shelf(shelf.name)).toHaveCount(0);
    });
  });

  test("list a smart shelf the moment marking the book finished makes it match", async ({
    request,
    bookDetailPage,
    ownShelf,
    presetReadStatus,
    expectMutation,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);
    const shelf = await test.step("make a smart shelf of finished books", () =>
      ownShelf("E2E Rule Shelf", {
        kind: "smart",
        match_mode: "any",
        rules: [{ field: "status", op: "is", value: "finished" }],
      }));
    const onPage = bookDetailPage.shelfTile(shelf.id);

    // Read status is per-user and global, and this spec owns the book's.
    await test.step("start the book unread", async () => {
      await presetReadStatus(uuid, "unread");
    });

    await test.step("open the book and check the shelf is not listed", async () => {
      await bookDetailPage.goto(uuid);
      await expect(bookDetailPage.shelvesLoading).toHaveCount(0);
      await expect(onPage).toHaveCount(0);
    });

    await test.step("mark the book finished", async () => {
      await expectMutation(readStatus.set(), () =>
        bookDetailPage.readStatus.mark("finished"),
      );
    });

    // No reload: the page re-reads which shelves hold the book.
    await test.step("check the shelf is listed", async () => {
      await expect(onPage).toBeVisible();
      await expect(bookDetailPage.shelvesRow).not.toContainText(NO_SHELF_TEXT);
    });
  });

  test("drop the book from a status is not finished shelf once it is finished", async ({
    request,
    bookDetailPage,
    ownShelf,
    presetReadStatus,
    expectMutation,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, IS_NOT_BOOK.title);
    const shelf =
      await test.step("make a smart shelf of books not finished", () =>
        ownShelf("E2E Not Finished", {
          kind: "smart",
          match_mode: "all",
          rules: [statusRule("is_not", "finished")],
        }));
    const onPage = bookDetailPage.shelfTile(shelf.id);

    await test.step("start the book unread", async () => {
      await presetReadStatus(uuid, "unread");
    });

    await test.step("open the book and check the shelf is listed", async () => {
      await bookDetailPage.goto(uuid);
      await expect(bookDetailPage.shelvesLoading).toHaveCount(0);
      await expect(onPage).toBeVisible();
    });

    await test.step("mark the book finished", async () => {
      await expectMutation(readStatus.set(uuid, "finished"), () =>
        bookDetailPage.readStatus.mark("finished"),
      );
    });

    await test.step("check the shelf is no longer listed", async () => {
      await expect(onPage).toHaveCount(0);
    });
  });

  test("keep the shelf unchanged when the add fails", async ({
    request,
    bookDetailPage,
    ownShelf,
    expectMutation,
  }) => {
    const { shelfPicker } = bookDetailPage;
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);
    const shelf = await test.step("make an empty hand-picked shelf", () =>
      ownShelf("E2E Book Shelf"));
    const tile = shelfPicker.shelf(shelf.name);

    await test.step("open the picker", async () => {
      await bookDetailPage.goto(uuid);
      await bookDetailPage.openShelfPicker();
    });

    await test.step("add the book while the write fails", async () => {
      const contract = shelves.addBooks(shelf.id, [uuid]);
      await bookDetailPage.forceServerError(contract);
      await expectMutation(failing(contract), () =>
        shelfPicker.toggle(shelf.name),
      );
    });

    await test.step("check the picker reports it and the shelf is unchanged", async () => {
      await expect(shelfPicker.errorMessage).toContainText(shelf.name);
      await expect(shelfPicker.root).toBeVisible();
      await expect(tile).not.toBeChecked();
      await expect(bookDetailPage.shelfTile(shelf.id)).toHaveCount(0);
    });

    // The failure belongs to that visit: a reopened picker starts clean.
    await test.step("reopen the picker and check the error is gone", async () => {
      await shelfPicker.close();
      await expect(shelfPicker.root).toHaveCount(0);
      await bookDetailPage.openShelfPicker();
      await expect(shelfPicker.errorMessage).toHaveCount(0);
    });
  });

  test("keep the shelf unchanged when the remove fails", async ({
    request,
    bookDetailPage,
    ownShelf,
    expectMutation,
  }) => {
    const { shelfPicker } = bookDetailPage;
    const uuid = await fetchBookUuidByTitle(request, TARGET.title);
    const shelf = await test.step("make a shelf holding the book", () =>
      ownShelf("E2E Book Shelf", { book_uuids: [uuid] }));
    const tile = shelfPicker.shelf(shelf.name);

    await test.step("open the picker", async () => {
      await bookDetailPage.goto(uuid);
      await bookDetailPage.openShelfPicker();
      await expect(tile).toBeChecked();
    });

    await test.step("take the book off while the write fails", async () => {
      const contract = shelves.removeBook(shelf.id, uuid);
      await bookDetailPage.forceServerError(contract);
      await expectMutation(failing(contract), () =>
        shelfPicker.toggle(shelf.name),
      );
    });

    await test.step("check the picker reports it and the shelf is unchanged", async () => {
      await expect(shelfPicker.errorMessage).toContainText(shelf.name);
      await expect(tile).toBeChecked();
      await expect(bookDetailPage.shelfTile(shelf.id)).toBeVisible();
    });
  });

  test.describe("the picker overlay", () => {
    // The overlay is `position: fixed`; an ancestor with a transform would pin
    // it inside the tab panel instead of over the page.
    test("open the picker over the whole window", async ({
      request,
      bookDetailPage,
    }) => {
      const uuid = await fetchBookUuidByTitle(request, TARGET.title);

      await test.step("open the picker", async () => {
        await bookDetailPage.goto(uuid);
        await bookDetailPage.openShelfPicker();
      });

      await test.step("check it covers the window", async () => {
        await expect
          .poll(() => bookDetailPage.shelfPicker.spansWindow())
          .toBe(true);
      });
    });

    test("dismiss the picker with Escape", async ({
      request,
      bookDetailPage,
    }) => {
      const { shelfPicker } = bookDetailPage;
      const uuid = await fetchBookUuidByTitle(request, TARGET.title);

      // Escape is handled on the dialog, which takes focus after it paints.
      await test.step("open the picker and wait for its focus", async () => {
        await bookDetailPage.goto(uuid);
        await bookDetailPage.openShelfPicker();
        await expect(shelfPicker.dialog).toBeFocused();
      });

      await test.step("press Escape", async () => {
        await shelfPicker.dismissWithEscape();
      });

      await test.step("check the picker closed", async () => {
        await expect(shelfPicker.root).toHaveCount(0);
      });
    });

    test("dismiss the picker with its close button", async ({
      request,
      bookDetailPage,
    }) => {
      const { shelfPicker } = bookDetailPage;
      const uuid = await fetchBookUuidByTitle(request, TARGET.title);

      await test.step("open the picker", async () => {
        await bookDetailPage.goto(uuid);
        await bookDetailPage.openShelfPicker();
      });

      await test.step("click the close button", async () => {
        await shelfPicker.close();
      });

      await test.step("check the picker closed", async () => {
        await expect(shelfPicker.root).toHaveCount(0);
      });
    });

    test("dismiss the picker from the backdrop", async ({
      request,
      bookDetailPage,
    }) => {
      const { shelfPicker } = bookDetailPage;
      const uuid = await fetchBookUuidByTitle(request, TARGET.title);

      await test.step("open the picker", async () => {
        await bookDetailPage.goto(uuid);
        await bookDetailPage.openShelfPicker();
      });

      await test.step("click the backdrop", async () => {
        await shelfPicker.dismissByBackdrop();
      });

      await test.step("check the picker closed", async () => {
        await expect(shelfPicker.root).toHaveCount(0);
      });
    });
  });
});
