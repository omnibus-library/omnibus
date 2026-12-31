// Book clubs as the worker's reader, who owns each club, and the second reader,
// who joins it. A note is shared from the reader's selection menu, or several
// at once from the book page's Highlights tab in select mode.

import { clubs } from "../contracts/clubs";
import { highlights } from "../contracts/highlights";
import { buildClub } from "../data/clubs";
import { buildHighlight, MID_PARAGRAPH_RANGE } from "../data/highlights";
import { koboPosition } from "../data/progress";
import { FIXTURE_BOOKS } from "../fixtures/epubs";
import { expect, test } from "../fixtures/readerFixtures";
import { failing } from "../utils/api";
import { fetchBookUuidByTitle } from "../utils/ebooks";
import { fixturesDir, seedLibrary } from "../utils/seed";

// Reserved: the reader's highlights and the second reader's place in it are
// written here, so no other spec may open it in the reader or assert either.
const CLUB_BOOK = FIXTURE_BOOKS.find((b) => b.slug === "mathematica-minor-3")!;
// The synthetic book's only paragraph.
const PASSAGE = "Synthetic test content.";

test.describe("book clubs", () => {
  // The second reader is one account per worker, so its clubs and place in
  // CLUB_BOOK must not be written by two tests at once.
  test.describe.configure({ mode: "serial" });

  test.beforeAll("seed the library", async ({ request }) => {
    await seedLibrary(request, fixturesDir(), FIXTURE_BOOKS.length);
  });

  test("show the clubs page layout", async ({ clubsPage }) => {
    await test.step("open the clubs page", async () => {
      await clubsPage.goto();
    });

    await test.step("check the page offers New club", async () => {
      await clubsPage.assertDisplayed();
      await clubsPage.topNav.assertDisplayed();
      await expect(clubsPage.newClubButton).toBeVisible();
      await expect(clubsPage.yourClubs).toBeVisible();
    });
  });

  test("create a club", async ({
    clubsPage,
    clubPage,
    expectMutation,
    createdClubIds,
  }) => {
    const { name } = buildClub("Created");

    await test.step("fill in New club", async () => {
      await clubsPage.goto();
      await clubsPage.fillNewClub(name);
    });

    await test.step("create the club", async () => {
      const { response } = await expectMutation(clubs.create(name), () =>
        clubsPage.createClub(),
      );
      const { id } = await response.json();
      createdClubIds.add(id);
    });

    await test.step("check its page opens with no book yet", async () => {
      await clubPage.assertDisplayed();
      await expect(clubPage.title).toHaveText(name);
      await expect(clubPage.byline).toHaveText("No book yet");
    });
  });

  test("keep New club open when the server refuses it", async ({
    clubsPage,
    expectMutation,
  }) => {
    const { name } = buildClub("Refused");
    const contract = clubs.create(name);

    await test.step("fill in New club", async () => {
      await clubsPage.goto();
      await clubsPage.fillNewClub(name);
      await clubsPage.forceServerError(contract);
    });

    await test.step("try to create the club", async () => {
      await expectMutation(failing(contract), () => clubsPage.createClub());
    });

    await test.step("check the dialog stays with the error", async () => {
      await expect(clubsPage.newClubDialog).toBeVisible();
      await expect(clubsPage.newClubError).toBeVisible();
      await expect(clubsPage.clubCard(name)).toHaveCount(0);
    });
  });

  test("invite a reader to a club", async ({
    clubPage,
    ownClub,
    secondReaderAccount,
    expectMutation,
  }) => {
    const club = await ownClub("Inviting");
    const { username } = secondReaderAccount;

    await test.step("search for the second reader", async () => {
      await clubPage.goto(club.id);
      await clubPage.searchReaders(username);
      await expect(clubPage.inviteReaderButton(username)).toBeVisible();
    });

    await test.step("invite them", async () => {
      await expectMutation(clubs.invite(secondReaderAccount.id), () =>
        clubPage.invite(username),
      );
    });

    await test.step("check the row says they're invited", async () => {
      await expect(clubPage.inviteReaderButton(username)).toHaveCount(0);
      await expect(clubPage.inviteDialog).toContainText("Invited");
    });
  });

  test("accept an invitation as the second reader", async ({
    ownClub,
    readerClubsRequests,
    secondReaderAccount,
    secondReaderClubsPage,
    secondReaderExpectMutation,
  }) => {
    const club = await ownClub("Accepting");

    await test.step("invite the second reader", async () => {
      await expect(
        await readerClubsRequests.postInvitation(
          club.id,
          secondReaderAccount.id,
        ),
      ).toBeOK();
    });

    await test.step("open their invitations", async () => {
      await secondReaderClubsPage.goto();
      await expect(secondReaderClubsPage.invitation(club.name)).toBeVisible();
    });

    await test.step("accept it", async () => {
      await secondReaderExpectMutation(clubs.accept(), () =>
        secondReaderClubsPage.acceptInvitation(club.name),
      );
    });

    await test.step("check the club is now one of theirs", async () => {
      await expect(secondReaderClubsPage.invitation(club.name)).toHaveCount(0);
      await expect(secondReaderClubsPage.clubCard(club.name)).toBeVisible();
    });
  });

  test("start the club's first book", async ({
    request,
    clubPage,
    ownClub,
    expectMutation,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, CLUB_BOOK.title);
    const club = await ownClub("Starting");

    await test.step("search the library for the book", async () => {
      await clubPage.goto(club.id);
      await clubPage.searchBooks(CLUB_BOOK.title);
      await expect(clubPage.startButton(CLUB_BOOK.title)).toBeVisible();
    });

    await test.step("start it", async () => {
      await expectMutation(clubs.startBook(uuid), () =>
        clubPage.start(CLUB_BOOK.title),
      );
    });

    await test.step("check the stage shows the book", async () => {
      await expect(clubPage.byline).toContainText(`Reading ${CLUB_BOOK.title}`);
    });
  });

  test("share a highlight from the reader and see it unlock for a clubmate", async ({
    request,
    clubReading,
    sweepReaderHighlights,
    epubReaderPage,
    expectMutation,
    secondReaderClubPage,
    secondReaderProgressRequests,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, CLUB_BOOK.title);
    await sweepReaderHighlights(uuid);
    const club = await clubReading(uuid);
    const { selection } = epubReaderPage;

    await test.step("place the clubmate before the passage", async () => {
      await expect(
        await secondReaderProgressRequests.postProgress(koboPosition(uuid, 1)),
      ).toBeOK();
    });

    await test.step("select a passage in the club's book", async () => {
      await epubReaderPage.goto(uuid);
      await epubReaderPage.section.selectText(PASSAGE);
    });

    await test.step("check the club is who sees it", async () => {
      await expect(selection.seenByButton).toHaveAccessibleName(
        `Seen by ${club.name}`,
      );
    });

    await test.step("highlight it for the club", async () => {
      const { request: sent } = await expectMutation(highlights.create(), () =>
        selection.highlight("green"),
      );
      expect(sent.postDataJSON()).toMatchObject({
        text: PASSAGE,
        audience: { audience: "club", club_ids: [club.id] },
      });
    });

    await test.step("check the clubmate sees it only as ahead of them", async () => {
      await secondReaderClubPage.goto(club.id);
      await secondReaderClubPage.openNotes();
      await expect(secondReaderClubPage.notesAhead).toHaveText(
        "1 highlight ahead of you",
      );
      await expect(secondReaderClubPage.note(PASSAGE)).toHaveCount(0);
    });

    await test.step("move the clubmate past the passage", async () => {
      await expect(
        await secondReaderProgressRequests.postProgress(
          koboPosition(uuid, 100),
        ),
      ).toBeOK();
    });

    await test.step("check the highlight has unlocked for them", async () => {
      await secondReaderClubPage.goto(club.id);
      await secondReaderClubPage.openNotes();
      await expect(secondReaderClubPage.note(PASSAGE)).toBeVisible();
      await expect(secondReaderClubPage.notesAhead).toHaveCount(0);
    });
  });

  test("select two highlights on the book page and share them with the club", async ({
    request,
    clubReading,
    sweepReaderHighlights,
    readerHighlightsRequests,
    bookDetailPage,
    expectMutation,
  }) => {
    const uuid = await fetchBookUuidByTitle(request, CLUB_BOOK.title);
    await sweepReaderHighlights(uuid);
    const club = await clubReading(uuid);
    const passages = [
      buildHighlight(uuid, { epub_cfi_range: MID_PARAGRAPH_RANGE }),
      buildHighlight(uuid, { epub_cfi_range: MID_PARAGRAPH_RANGE }),
    ];
    const ids: number[] = [];
    for (const passage of passages) {
      const created = await readerHighlightsRequests.postHighlight(passage);
      await expect(created, "seed the reader's highlight").toBeOK();
      ids.push((await created.json()).id);
    }
    const [first, second] = passages.map((p) =>
      bookDetailPage.savedPassageCard(p.text),
    );
    const bar = bookDetailPage.highlightsSelectBar;

    await test.step("open the book's highlights", async () => {
      await bookDetailPage.goto(uuid);
      await bookDetailPage.openTab("Highlights");
    });

    await test.step("check both are seen by the reader alone", async () => {
      await expect(first!.audienceTag).toHaveText("Only me");
      await expect(second!.audienceTag).toHaveText("Only me");
    });

    await test.step("select both", async () => {
      await bar.start();
      await first!.select();
      await second!.select();
      await expect(bar.selectedCount).toHaveText("2 selected");
    });

    await test.step("share them with the club in one request", async () => {
      const { request: sent } = await expectMutation(
        highlights.shareMany(),
        () => bar.shareWith(club.name),
      );
      expect(sent.postDataJSON()).toEqual({
        highlight_ids: expect.arrayContaining(ids),
        audience: "club",
        club_ids: [club.id],
      });
    });

    await test.step("check both now name the club", async () => {
      await bar.done();
      await expect(first!.audienceTag).toHaveText(club.name);
      await expect(second!.audienceTag).toHaveText(club.name);
    });
  });
});
