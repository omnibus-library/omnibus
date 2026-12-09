import { describe, expect, it } from "vitest";
import { toClub, toClubInvitation, type UserId } from "../../api";
import {
  clubWire,
  clubWorld,
  hardScience,
  invitationsWire,
  PEOPLE,
  sundayReaders,
} from "../../testing/clubHandlers";
import {
  canManage,
  countsLine,
  draftProblem,
  invitationLine,
  isMember,
  openClubLine,
  openToLabel,
  readingLine,
  standingLine,
  strip,
} from "./clubsView";

const ADA = PEOPLE.ada as UserId;
const world = clubWorld();
const sunday = toClub(clubWire(world, sundayReaders()));

describe("countsLine", () => {
  it("names clubs and invitations, leaving out no invitations", () => {
    expect(countsLine(3, 1)).toBe("3 clubs · 1 invitation");
    expect(countsLine(1, 0)).toBe("1 club");
    expect(countsLine(0, 2)).toBe("0 clubs · 2 invitations");
  });
});

describe("roles", () => {
  it("counts the owner and members as members, and the owner and admins as managers", () => {
    expect(
      (["owner", "member", "invitee", "admin", "none"] as const).map(isMember),
    ).toEqual([true, true, false, false, false]);
    expect(
      (["owner", "member", "invitee", "admin", "none"] as const).map(canManage),
    ).toEqual([true, false, false, true, false]);
  });
});

describe("readingLine", () => {
  it("names the current book, or says the club is between books", () => {
    expect(readingLine(sunday)).toBe("reading Piranesi");
    expect(readingLine({ current: null })).toBe("between books");
  });
});

describe("invitationLine", () => {
  it("says who invited you and what the club is reading", () => {
    const [invitation] = invitationsWire(
      clubWorld({ clubs: [hardScience()] }),
    ).map(toClubInvitation);
    expect(invitation && invitationLine(invitation)).toBe(
      "Theo invited you · reading The Martian",
    );
  });
});

describe("openClubLine", () => {
  it("counts the members and names the book", () => {
    expect(openClubLine(sunday)).toBe("5 members · reading Piranesi");
  });
});

describe("openToLabel", () => {
  it("puts private as invited readers and open as everyone here", () => {
    expect(openToLabel("private")).toBe("Invited readers");
    expect(openToLabel("open")).toBe("Everyone here");
  });
});

describe("strip", () => {
  it("puts a dot for each reader with a place, finished at 100, and fills to the furthest", () => {
    expect(strip(sunday)).toEqual({
      dots: [
        { userId: 1, percent: 62 },
        { userId: 2, percent: 100 },
        { userId: 3, percent: 38 },
      ],
      furthest: 100,
    });
  });

  it("is empty with nothing to fill when no one's place is known", () => {
    expect(strip({ progress: [] })).toEqual({ dots: [], furthest: 0 });
  });
});

describe("standingLine", () => {
  it("says where you are and how many finished", () => {
    expect(standingLine(sunday, ADA)).toBe("You’re at 62% · 1 of 5 finished");
  });

  it("says you finished, or that your place isn't tracked", () => {
    const finished = sunday.progress.map((p) =>
      p.userId === ADA ? { ...p, state: "finished" as const } : p,
    );
    expect(standingLine({ ...sunday, progress: finished }, ADA)).toBe(
      "You’ve finished · 2 of 5 finished",
    );
    const untracked = sunday.progress.filter((p) => p.state !== "finished");
    expect(
      standingLine({ ...sunday, progress: untracked }, PEOPLE.sam as UserId),
    ).toBe("Your place isn’t tracked");
  });

  it("says nothing between books or outside the club", () => {
    expect(standingLine({ ...sunday, current: null }, ADA)).toBeNull();
    expect(standingLine({ ...sunday, progress: [] }, ADA)).toBeNull();
  });
});

describe("draftProblem", () => {
  const draft = {
    name: "Sunday Readers",
    description: "",
    visibility: "private" as const,
  };

  it("passes a named club and refuses a blank name or an overlong field", () => {
    expect(draftProblem(draft)).toBeNull();
    expect(draftProblem({ ...draft, name: "   " })).toBe(
      "A club needs a name.",
    );
    expect(draftProblem({ ...draft, name: "x".repeat(81) })).toBe(
      "A club name is at most 80 characters.",
    );
    expect(draftProblem({ ...draft, description: "x".repeat(1001) })).toBe(
      "A description is at most 1000 characters.",
    );
  });
});
