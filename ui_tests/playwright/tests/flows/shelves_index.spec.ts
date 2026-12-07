import { shelves } from "../contracts/shelves";
import { buildShelf } from "../data/shelves";
import { uniqueSuffix } from "../data/unique";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { expect, test } from "../fixtures/pageFixtures";
import { failing } from "../utils/api";
import { fetchBookUuidByTitle } from "../utils/ebooks";
import { fixturesDir, seedLibrary } from "../utils/seed";

// The admin sees every spec's shelves, so tests assert on their own by id.
test.describe("shelves index", () => {
  test.beforeAll("seed the library", async ({ request }) => {
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
  });

  test("show the shelves index layout", async ({
    shelvesIndexPage,
    ownShelf,
  }) => {
    // No account starts with a shelf, so the viewer's group needs one to lead the page.
    const shelf = await ownShelf("E2E Layout");

    await test.step("open the index", async () => {
      await shelvesIndexPage.goto();
    });

    await test.step("check the index and its controls", async () => {
      await shelvesIndexPage.assertDisplayed();
      await shelvesIndexPage.topNav.assertDisplayed();
      await expect(shelvesIndexPage.census).toBeVisible();
      await expect(shelvesIndexPage.newShelfButton).toBeVisible();
      await expect(shelvesIndexPage.filterField).toBeVisible();
      // The viewer's own shelves lead the page.
      await expect(shelvesIndexPage.firstGroupHeading).toHaveText(
        "Your shelves",
      );
      // A shelf made through the API is a favorite unless it says otherwise.
      await expect(
        shelvesIndexPage.favoriteStar(shelf.id),
      ).toHaveAccessibleName("Favorited");
    });
  });

  // The section is drawn even for a reader with no favorites.
  test("reach the index from the library's shelves row", async ({
    libraryPage,
    shelvesIndexPage,
  }) => {
    await test.step("open the library", async () => {
      await libraryPage.goto();
    });

    await test.step("follow All shelves", async () => {
      await libraryPage.shelfGallery.openAllShelves();
    });

    await test.step("check the index shows", async () => {
      await shelvesIndexPage.assertDisplayed();
      await expect(shelvesIndexPage.indexRoot).toBeVisible();
    });
  });

  test("reach a shelf from the top nav", async ({
    libraryPage,
    shelvesIndexPage,
    shelfPage,
    ownShelf,
  }) => {
    const shelf = await ownShelf("E2E Nav Shelf");
    const { topNav } = libraryPage;

    await test.step("open the library", async () => {
      await libraryPage.goto();
      await expect(topNav.navLink("Shelves")).not.toHaveClass(/\bon\b/);
    });

    await test.step("follow Shelves in the top nav", async () => {
      await topNav.open("Shelves");
    });

    await test.step("check the index shows with Shelves active", async () => {
      await shelvesIndexPage.assertDisplayed();
      await expect(topNav.navLink("Shelves")).toHaveClass(/\bon\b/);
    });

    await test.step("open the shelf's card", async () => {
      await shelvesIndexPage.openShelf(shelf.id);
    });

    await test.step("check the shelf shows with Shelves still active", async () => {
      await shelfPage.assertDisplayedFor(shelf.id);
      await expect(topNav.navLink("Shelves")).toHaveClass(/\bon\b/);
      await expect(topNav.libraryLink).not.toHaveClass(/\bon\b/);
    });
  });

  test("open a shelf from its card", async ({
    shelvesIndexPage,
    shelfPage,
    ownShelf,
  }) => {
    const shelf = await ownShelf("E2E Index Open");

    await test.step("open the index", async () => {
      await shelvesIndexPage.goto();
    });

    await test.step("open the shelf's card", async () => {
      await shelvesIndexPage.openShelf(shelf.id);
    });

    await test.step("check the shelf shows", async () => {
      await shelfPage.assertDisplayedFor(shelf.id);
      await expect(shelfPage.heading(shelf.name)).toBeVisible();
    });
  });

  test.describe("filters", () => {
    test("filter shelves by name", async ({ shelvesIndexPage, ownShelf }) => {
      const findable = await ownShelf("E2E Findable");
      const other = await ownShelf("E2E Elsewhere");

      await test.step("open the index", async () => {
        await shelvesIndexPage.goto();
      });

      // Terms match independently and case-insensitively.
      await test.step("filter by the first shelf's name", async () => {
        await shelvesIndexPage.filterBy(findable.name.toLowerCase());
      });

      await test.step("check only that shelf shows", async () => {
        await expect(shelvesIndexPage.shelfCard(findable.id)).toBeVisible();
        await expect(shelvesIndexPage.shelfCard(other.id)).toHaveCount(0);
        await expect(shelvesIndexPage.shelfCards).toHaveCount(1);
      });
    });

    test("offer a way back when nothing matches", async ({
      shelvesIndexPage,
      ownShelf,
    }) => {
      const shelf = await ownShelf("E2E Findable");

      await test.step("filter by a name no shelf has", async () => {
        await shelvesIndexPage.goto();
        await shelvesIndexPage.filterBy(`nothing is called ${shelf.name}`);
        await expect(shelvesIndexPage.emptyMessage).toContainText(
          "No shelves match",
        );
      });

      await test.step("clear the filters", async () => {
        await shelvesIndexPage.clearFilters();
      });

      await test.step("check the shelf is back", async () => {
        await expect(shelvesIndexPage.filterField).toHaveValue("");
        await expect(shelvesIndexPage.shelfCard(shelf.id)).toBeVisible();
      });
    });

    test("narrow the index to one kind of shelf", async ({
      shelvesIndexPage,
      ownShelf,
    }) => {
      const shelf = await ownShelf("E2E Kind");

      await test.step("open the index", async () => {
        await shelvesIndexPage.goto();
        await expect(shelvesIndexPage.shelfCard(shelf.id)).toBeVisible();
      });

      await test.step("narrow to smart shelves", async () => {
        await shelvesIndexPage.narrowToSmart();
      });

      await test.step("check the hand-picked shelf is hidden", async () => {
        await expect(shelvesIndexPage.smartKindButton).toHaveAttribute(
          "aria-pressed",
          "true",
        );
        await expect(shelvesIndexPage.shelfCard(shelf.id)).toHaveCount(0);
      });

      await test.step("narrow to hand-picked shelves", async () => {
        await shelvesIndexPage.narrowToHandPicked();
        await expect(shelvesIndexPage.shelfCard(shelf.id)).toBeVisible();
      });
    });
  });

  test.describe("sorting", () => {
    test("sort shelves by size", async ({
      shelvesIndexPage,
      ownShelf,
      request,
    }) => {
      // Read-only fixture books: nothing here writes to them.
      const alpha = await fetchBookUuidByTitle(request, "Alpha");
      const beta = await fetchBookUuidByTitle(request, "Beta in the Series");
      const stamp = uniqueSuffix();
      const small = await ownShelf(`E2E Sort A ${stamp}`, {
        book_uuids: [alpha],
      });
      const large = await ownShelf(`E2E Sort B ${stamp}`, {
        book_uuids: [alpha, beta],
      });

      await test.step("narrow the index to the two shelves", async () => {
        await shelvesIndexPage.goto();
        await shelvesIndexPage.filterBy(stamp);
      });

      await test.step("check they list by name", async () => {
        await expect
          .poll(() => shelvesIndexPage.shelfIds())
          .toEqual([small.id, large.id]);
      });

      await test.step("sort by size", async () => {
        await shelvesIndexPage.sortBySize();
      });

      await test.step("check the larger shelf leads", async () => {
        await expect
          .poll(() => shelvesIndexPage.shelfIds())
          .toEqual([large.id, small.id]);
        await expect(shelvesIndexPage.shelfCard(large.id)).toContainText(
          "2 books",
        );
      });
    });

    test("remember the sort choice across a reload", async ({
      shelvesIndexPage,
    }) => {
      await test.step("sort by size", async () => {
        await shelvesIndexPage.goto();
        await shelvesIndexPage.sortBySize();
      });

      await test.step("reload the index", async () => {
        await shelvesIndexPage.reload();
      });

      await test.step("check the sort is still by size", async () => {
        await expect(shelvesIndexPage.sortBySizeButton).toHaveAttribute(
          "aria-pressed",
          "true",
        );
      });
    });
  });

  test.describe("owners", () => {
    test("group another reader's shelves under their name", async ({
      shelvesIndexPage,
      readerAccount,
      ownShelf,
    }) => {
      const { id, username } = readerAccount;
      const shelf = await ownShelf(
        "E2E Owner Group",
        { visibility: "public" },
        "reader",
      );

      await test.step("open the index", async () => {
        await shelvesIndexPage.goto();
      });

      await test.step("check the reader's group names them", async () => {
        const heading = shelvesIndexPage.ownerGroupHeading(id);
        await expect(heading).toBeVisible();
        await expect(heading).toContainText(`${username}’s shelves`);
        await expect(shelvesIndexPage.ownerGroup(id)).toContainText(shelf.name);
      });
    });

    test("filter the index to one owner and widen back to everyone", async ({
      shelvesIndexPage,
      readerAccount,
      ownShelf,
    }) => {
      const { id } = readerAccount;
      // The owner chips only show once two readers hold a shelf each.
      await ownShelf("E2E Owner Filter");
      await ownShelf("E2E Owner Filter", { visibility: "public" }, "reader");

      await test.step("pick the reader", async () => {
        await shelvesIndexPage.goto();
        await shelvesIndexPage.pickOwner(id);
      });

      await test.step("check only their group shows", async () => {
        await expect(shelvesIndexPage.ownerChip(id)).toHaveAttribute(
          "aria-pressed",
          "true",
        );
        await expect(shelvesIndexPage.shelfGroups).toHaveCount(1);
        await expect(shelvesIndexPage.ownerGroup(id)).toBeVisible();
      });

      await test.step("pick the same reader again", async () => {
        await shelvesIndexPage.pickOwner(id);
      });

      await test.step("check everyone shows", async () => {
        await expect(shelvesIndexPage.everyoneChip).toHaveAttribute(
          "aria-pressed",
          "true",
        );
        await expect
          .poll(() => shelvesIndexPage.groupCount())
          .toBeGreaterThan(1);
      });
    });
  });

  test.describe("favorites", () => {
    test("favorite another reader's shelf from its card and find it on the library row", async ({
      shelvesIndexPage,
      libraryPage,
      ownShelf,
      expectMutation,
      request,
    }) => {
      const alpha = await fetchBookUuidByTitle(request, "Alpha");
      // The reader's favorite is theirs alone, so the admin starts without it.
      const shelf = await ownShelf(
        "E2E Index Star",
        { visibility: "public", book_uuids: [alpha] },
        "reader",
      );
      const star = shelvesIndexPage.favoriteStar(shelf.id);

      await test.step("open the index", async () => {
        await shelvesIndexPage.goto();
        await expect(star).toHaveAccessibleName("Favorite");
        await expect(star).toHaveAttribute("data-favorite", "false");
      });

      await test.step("star the shelf", async () => {
        await expectMutation(shelves.favorite(shelf.id), () =>
          shelvesIndexPage.toggleFavorite(shelf.id),
        );
      });

      await test.step("check the star is on, after a reload too", async () => {
        await expect(star).toHaveAccessibleName("Favorited");
        await expect(star).toHaveAttribute("data-favorite", "true");
        await shelvesIndexPage.reload();
        await expect(star).toHaveAccessibleName("Favorited");
      });

      await test.step("check the library row carries it", async () => {
        await shelvesIndexPage.topNav.openLibrary();
        await libraryPage.assertDisplayed();
        await expect(libraryPage.galleryShelfTile(shelf.id)).toBeVisible();
      });
    });

    test("unfavorite a shelf from its card and drop it from the library row", async ({
      shelvesIndexPage,
      libraryPage,
      ownShelf,
      expectMutation,
    }) => {
      const shelf = await ownShelf("E2E Index Unstar");
      const star = shelvesIndexPage.favoriteStar(shelf.id);

      await test.step("find the shelf on the library row", async () => {
        await libraryPage.goto();
        await expect(libraryPage.galleryShelfTile(shelf.id)).toBeVisible();
      });

      await test.step("unstar it on the index", async () => {
        await libraryPage.shelfGallery.openAllShelves();
        await shelvesIndexPage.assertDisplayed();
        await expect(star).toHaveAccessibleName("Favorited");
        await expectMutation(shelves.unfavorite(shelf.id), () =>
          shelvesIndexPage.toggleFavorite(shelf.id),
        );
        await expect(star).toHaveAccessibleName("Favorite");
      });

      await test.step("check the library row no longer carries it", async () => {
        await shelvesIndexPage.topNav.openLibrary();
        await expect(libraryPage.shelfGallery.allBooksTile).toBeVisible();
        await expect(libraryPage.galleryShelfTile(shelf.id)).toHaveCount(0);
        // The card stays: a shelf off the row is not gone.
        await libraryPage.shelfGallery.openAllShelves();
        await expect(shelvesIndexPage.shelfCard(shelf.id)).toBeVisible();
      });
    });

    test("put the star back and say so when favoriting fails", async ({
      shelvesIndexPage,
      ownShelf,
      expectMutation,
    }) => {
      const shelf = await ownShelf("E2E Index Star Fail", { favorite: false });
      const star = shelvesIndexPage.favoriteStar(shelf.id);

      await test.step("open the index while favoriting fails", async () => {
        await shelvesIndexPage.forceServerError(shelves.favorite());
        await shelvesIndexPage.goto();
      });

      await test.step("star the shelf", async () => {
        await expectMutation(failing(shelves.favorite(shelf.id)), () =>
          shelvesIndexPage.toggleFavorite(shelf.id),
        );
      });

      await test.step("check the star is off and the card says why", async () => {
        await expect(shelvesIndexPage.favoriteError(shelf.id)).toHaveText(
          "Couldn’t change favorite",
        );
        await expect(star).toHaveAccessibleName("Favorite");
      });
    });
  });

  test("create a shelf from the index", async ({
    shelvesIndexPage,
    shelfPage,
    createdShelfIds,
    expectMutation,
  }) => {
    const { name } = buildShelf("E2E Index Create");
    const modal = shelvesIndexPage.createShelfModal;

    await test.step("fill in the New shelf modal", async () => {
      await shelvesIndexPage.goto();
      await shelvesIndexPage.openNewShelf();
      await modal.fillHandPickedShelf(name);
    });

    await test.step("create the shelf", async () => {
      const { response } = await expectMutation(shelves.create(), () =>
        modal.create(),
      );
      const { id }: { id: number } = await response.json();
      createdShelfIds.add(id);
    });

    await test.step("check the new shelf's page shows", async () => {
      await shelfPage.assertDisplayed();
      await expect(shelfPage.heading(name)).toBeVisible();
    });
  });

  test("surface an error when the shelf list fails to load", async ({
    shelvesIndexPage,
  }) => {
    await test.step("fail the shelf list and open the index", async () => {
      await shelvesIndexPage.forceServerError(shelves.list());
      await shelvesIndexPage.gotoUnavailable();
    });

    await test.step("check the index says it failed", async () => {
      await expect(shelvesIndexPage.errorAlert).toBeVisible();
      await expect(shelvesIndexPage.indexRoot).toHaveCount(0);
    });
  });
});
