import { delay, HttpResponse, type HttpResponseResolver, http } from "msw";
import type {
  Club,
  ClubBook,
  ClubPerson,
  ClubReadingState,
  ClubSummary,
  EbookMetadata,
  Highlight,
  SharedNote,
} from "../api/generated/schemas";
import {
  aWireBook,
  aWireHighlight,
  aWirePosition,
  aWireProgress,
} from "./wire";

// A stateful MSW fake of the club routes, in the shape the server sends them. A
// story builds a `ClubWorld`, and every write a story makes changes it, so the next
// read shows it, and is appended to `writes` for the play to assert on.

/** A book the fake library holds. `file: false` is one known only from a copy or a wishlist. */
export type FakeBook = {
  uuid: string;
  title: string;
  author: string;
  file?: boolean;
  cover?: boolean;
  accent?: string;
};

export type FakeProgress = {
  state: ClubReadingState;
  percent?: number;
  lastReadAt?: number;
};

export type FakeClub = {
  id: number;
  name: string;
  description: string;
  visibility: "open" | "private";
  ownerId: number;
  createdAt: number;
  members: number[];
  invitations: { userId: number; invitedBy: number; invitedAt: number }[];
  current: { uuid: string; startedAt: number } | null;
  past: { uuid: string; startedAt: number; finishedAt: number }[];
  upNext: { uuid: string; by: number }[];
  progress: Record<number, FakeProgress>;
  /** What `GET /api/clubs/{id}/notes` answers: other members' unlocked notes, and the count still ahead. */
  notes?: { notes: SharedNote[]; locked: number };
};

export type ClubWorld = {
  /** Who is signed in, and whether they are a server admin. */
  me: number;
  admin: boolean;
  people: Record<number, string>;
  books: Record<string, FakeBook>;
  clubs: FakeClub[];
  /** Every club route answers 403 `clubs_disabled`. */
  disabled: boolean;
  /** Every club route fails as a dropped connection would. */
  offline: boolean;
  /** Your own highlights, as `GET /api/highlights/book/{uuid}` lists them. */
  highlights: Highlight[];
  /** Every book's table of contents as `[title, percent, spine index]`; empty for an EPUB without one. */
  chapters: [string, number, number][];
  /** How many spine documents every book has, for an EPUB without a table of contents. */
  spineCount: number;
};

export type ClubWrite = { method: string; path: string; body?: unknown };

/** Noon on a day of 2026, in Unix seconds, so every zone reads the same date. */
export const day = (month: number, date: number, year = 2026) =>
  new Date(year, month - 1, date, 12).getTime() / 1000;

const book = (
  title: string,
  author: string,
  rest: Partial<FakeBook> = {},
): FakeBook => ({
  uuid: `uuid-${title.toLowerCase().replaceAll(/[^a-z0-9]+/g, "-")}`,
  title,
  author,
  file: true,
  cover: true,
  ...rest,
});

export const CLUB_BOOKS = {
  piranesi: book("Piranesi", "Susanna Clarke", {
    accent: "oklch(0.55 0.15 265)",
  }),
  martian: book("The Martian", "Andy Weir", { accent: "oklch(0.62 0.16 45)" }),
  babel: book("Babel", "R. F. Kuang"),
  hyperion: book("Hyperion", "Dan Simmons"),
  threeBody: book("The Three-Body Problem", "Cixin Liu"),
  dune: book("Dune", "Frank Herbert"),
  hailMary: book("Project Hail Mary", "Andy Weir"),
  wool: book("Wool", "Hugh Howey"),
  burningGod: book("The Burning God", "R. F. Kuang", { file: false }),
};

export const PEOPLE = {
  ada: 1,
  maya: 2,
  ines: 3,
  sam: 4,
  theo: 5,
  rae: 6,
  jonah: 7,
};

/** Sunday Readers: Ada owns it, five read Piranesi, Rae is invited. */
export function sundayReaders(overrides: Partial<FakeClub> = {}): FakeClub {
  const { ada, maya, ines, sam, theo, rae } = PEOPLE;
  return {
    id: 1,
    name: "Sunday Readers",
    description: "One book a month, Sunday evenings.",
    visibility: "private",
    ownerId: ada,
    createdAt: day(1, 12, 2025),
    members: [ada, maya, ines, sam, theo],
    invitations: [{ userId: rae, invitedBy: ada, invitedAt: day(12, 3) }],
    current: { uuid: CLUB_BOOKS.piranesi.uuid, startedAt: day(11, 12) },
    past: [
      {
        uuid: CLUB_BOOKS.dune.uuid,
        startedAt: day(10, 2),
        finishedAt: day(11, 10),
      },
      {
        uuid: CLUB_BOOKS.hailMary.uuid,
        startedAt: day(9, 1),
        finishedAt: day(10, 1),
      },
      {
        uuid: CLUB_BOOKS.wool.uuid,
        startedAt: day(11, 3, 2025),
        finishedAt: day(12, 20, 2025),
      },
    ],
    upNext: [
      { uuid: CLUB_BOOKS.babel.uuid, by: ines },
      { uuid: CLUB_BOOKS.hyperion.uuid, by: theo },
      { uuid: CLUB_BOOKS.threeBody.uuid, by: ada },
    ],
    progress: {
      [maya]: { state: "finished", percent: 100, lastReadAt: day(12, 1) },
      [ada]: { state: "reading", percent: 62, lastReadAt: day(12, 8) },
      [ines]: { state: "reading", percent: 38, lastReadAt: day(12, 2) },
      [sam]: { state: "not_tracked" },
      [theo]: { state: "not_tracked" },
    },
    ...overrides,
  };
}

/** Hard Science: Theo's private club reading The Martian, which Ada is invited to. */
export function hardScience(overrides: Partial<FakeClub> = {}): FakeClub {
  const { theo, maya, jonah, ada } = PEOPLE;
  return {
    id: 2,
    name: "Hard Science",
    description: "Hard SF, a book every six weeks.",
    visibility: "private",
    ownerId: theo,
    createdAt: day(6, 1),
    members: [theo, maya, jonah],
    invitations: [{ userId: ada, invitedBy: theo, invitedAt: day(12, 4) }],
    current: { uuid: CLUB_BOOKS.martian.uuid, startedAt: day(11, 20) },
    past: [],
    upNext: [],
    progress: {},
    ...overrides,
  };
}

/** Silo Watch: an open club Ada isn't in. */
export function siloWatch(overrides: Partial<FakeClub> = {}): FakeClub {
  const { sam, jonah } = PEOPLE;
  return {
    id: 3,
    name: "Silo Watch",
    description: "Post-apocalyptic, one chapter a night.",
    visibility: "open",
    ownerId: sam,
    createdAt: day(3, 1),
    members: [sam, jonah],
    invitations: [],
    current: { uuid: CLUB_BOOKS.wool.uuid, startedAt: day(11, 1) },
    past: [],
    upNext: [],
    progress: {},
    ...overrides,
  };
}

/** A world where Ada owns Sunday Readers, is invited to Hard Science and could join Silo Watch. */
export function clubWorld(overrides: Partial<ClubWorld> = {}): ClubWorld {
  return {
    me: PEOPLE.ada,
    admin: false,
    people: {
      1: "Ada Lovelace",
      2: "Maya",
      3: "Ines",
      4: "Sam",
      5: "Theo",
      6: "Rae",
      7: "Jonah",
    },
    books: Object.fromEntries(
      Object.values(CLUB_BOOKS).map((b) => [b.uuid, b]),
    ),
    clubs: [sundayReaders(), hardScience(), siloWatch()],
    disabled: false,
    offline: false,
    highlights: [],
    // Five chapters, opening at 0, 15, 40, 70 and 85 percent.
    chapters: [0, 15, 40, 70, 85].map((percent, i) => [
      `Chapter ${i + 1}`,
      percent,
      i * 2,
    ]),
    spineCount: 10,
    ...overrides,
  };
}

/** A club you're a member of whose current book is `book`, as `GET /api/clubs` lists it: Ash & Ink unless `overrides` says otherwise. */
export function aWireClubReading(
  book: EbookMetadata,
  overrides: Partial<ClubSummary> = {},
): ClubSummary {
  return {
    id: 4,
    name: "Ash & Ink",
    description: "",
    visibility: "private",
    owner: { user_id: PEOPLE.maya, name: "Maya", has_avatar: false },
    member_count: 3,
    your_role: "member",
    created_at: day(1, 5),
    current_book: { book, started_at: day(11, 1) },
    books_read: 0,
    progress: [],
    ...overrides,
  };
}

/** Another member's note as the club notes route sends it: Maya's, unlocked, in Piranesi's first chapter. */
export function aSharedNote(overrides: Partial<SharedNote> = {}): SharedNote {
  return {
    id: 501,
    book_uuid: CLUB_BOOKS.piranesi.uuid,
    author: { user_id: PEOPLE.maya, name: "Maya", has_avatar: false },
    by_assistant: false,
    audience: "club",
    clubs: [{ id: 1, name: "Sunday Readers" }],
    color: "amber",
    text: "The Beauty of the House is immeasurable; its Kindness infinite.",
    note: "This is the whole book in one sentence and we’re on page five.",
    note_html:
      "<p>This is the whole book in one sentence and we’re on page five.</p>",
    spine_index: 0,
    chapter_title: "Chapter 1",
    book_position_bp: 400,
    created_at: day(11, 14),
    ...overrides,
  };
}

/** One of your own highlights in Piranesi, shared with Sunday Readers unless `overrides` says otherwise. */
export function anOwnNote(overrides: Partial<Highlight> = {}): Highlight {
  return aWireHighlight({
    id: 801,
    book_uuid: CLUB_BOOKS.piranesi.uuid,
    color: "rose",
    text: "Perhaps even people you like and admire see the World in ways you would rather they didn’t.",
    note: null,
    epub_cfi_range: "epubcfi(/6/14!/4/2,/1:0,/1:40)",
    created_at: day(11, 24),
    audience: "club",
    clubs: [{ id: 1, name: "Sunday Readers" }],
    by_assistant: false,
    spine_index: 6,
    chapter_title: "Chapter 4",
    ...overrides,
  });
}

function wireBook(fake: FakeBook, id: number): EbookMetadata {
  return aWireBook({
    id,
    title: fake.title,
    filename: `${fake.uuid}.epub`,
    unique_identifier: fake.uuid,
    creators: [{ name: fake.author, role: null, file_as: null, id: null }],
    series: null,
    series_index: null,
    cover_url: fake.cover ? `/api/covers/${fake.uuid}` : null,
    accent: fake.accent ?? null,
    formats: fake.file ? ["EPUB"] : [],
    // The server leaves a club book's file list out; its formats say what it holds.
    book_files: undefined,
    description: undefined,
  });
}

/** The fake's answers, worked out from `world` on every request. */
function views(world: ClubWorld) {
  const ids = Object.keys(world.books);
  const bookOf = (uuid: string) => {
    const fake = world.books[uuid];
    if (!fake) throw new Error(`the club fake has no book ${uuid}`);
    return wireBook(fake, ids.indexOf(uuid) + 100);
  };
  const person = (id: number): ClubPerson => ({
    user_id: id,
    name: world.people[id] ?? `Reader ${id}`,
    has_avatar: false,
  });
  const roleOf = (club: FakeClub) =>
    club.ownerId === world.me
      ? "owner"
      : club.members.includes(world.me)
        ? "member"
        : club.invitations.some((i) => i.userId === world.me)
          ? "invitee"
          : world.admin
            ? "admin"
            : "none";
  const summary = (club: FakeClub): ClubSummary => {
    const role = roleOf(club);
    const member = role === "owner" || role === "member";
    const current: ClubBook | null = club.current
      ? { book: bookOf(club.current.uuid), started_at: club.current.startedAt }
      : null;
    return {
      id: club.id,
      name: club.name,
      description: club.description,
      visibility: club.visibility,
      owner: person(club.ownerId),
      member_count: club.members.length,
      your_role: role,
      created_at: club.createdAt,
      current_book: current,
      books_read: club.past.length,
      progress:
        member && club.current
          ? club.members.map((id) => {
              const p = club.progress[id] ?? { state: "not_tracked" };
              return {
                user_id: id,
                state: p.state,
                percent: p.percent ?? null,
                last_read_at: p.lastReadAt ?? null,
              };
            })
          : [],
    };
  };
  const full = (club: FakeClub): Club => {
    const s = summary(club);
    const insider = ["owner", "member", "admin"].includes(s.your_role);
    const members = [
      club.ownerId,
      ...club.members.filter((id) => id !== club.ownerId),
    ];
    return {
      ...s,
      members: members.map((id) => ({
        ...person(id),
        is_owner: id === club.ownerId,
        joined_at: club.createdAt,
      })),
      invitations: insider
        ? club.invitations.map((i) => ({
            ...person(i.userId),
            invited_by: i.invitedBy,
            invited_at: i.invitedAt,
          }))
        : [],
      past_books: club.past.map((p) => ({
        book: bookOf(p.uuid),
        started_at: p.startedAt,
        finished_at: p.finishedAt,
      })),
      up_next: club.upNext.map((u) => ({
        book: bookOf(u.uuid),
        suggested_by: person(u.by),
      })),
    };
  };
  return { summary, full, person, bookOf, roleOf };
}

const text = (body: string, status: number) =>
  new HttpResponse(body, {
    status,
    headers: { "Content-Type": "text/plain" },
  });

/** The fake: every club route, the library search the pickers use, and the current book's chapters. */
export function clubHandlers(world: ClubWorld, writes: ClubWrite[] = []) {
  const v = views(world);
  const find = (id: unknown) => world.clubs.find((c) => c.id === Number(id));
  // Answers the request, unless the world is off or offline.
  const guard =
    (answer: HttpResponseResolver): HttpResponseResolver =>
    (info) => {
      if (world.offline) return HttpResponse.error();
      if (world.disabled) return text("clubs_disabled", 403);
      return answer(info);
    };
  // Logs a write with its body, then answers it.
  const write = (
    method: "post" | "put" | "patch" | "delete",
    path: string,
    answer: (
      club: FakeClub,
      body: Record<string, unknown>,
      params: Record<string, string>,
    ) => Response | undefined,
  ) =>
    http[method](
      path,
      guard(async ({ request, params }) => {
        const raw = await request.text();
        const body = raw ? JSON.parse(raw) : undefined;
        const url = new URL(request.url);
        writes.push({
          method: method.toUpperCase(),
          path: url.pathname,
          ...(body === undefined ? {} : { body }),
        });
        const club = find(params.id);
        if (!club) return text("club not found", 404);
        return (
          answer(club, body ?? {}, params as Record<string, string>) ??
          new HttpResponse(null, { status: 204 })
        );
      }),
    );
  const inClub = (c: FakeClub) =>
    c.members.includes(world.me) || c.ownerId === world.me;
  return [
    http.get(
      "/api/clubs",
      guard(() => HttpResponse.json(world.clubs.filter(inClub).map(v.summary))),
    ),
    http.get(
      "/api/clubs/browse",
      guard(() =>
        HttpResponse.json(
          world.clubs
            .filter((c) => c.visibility === "open" && !inClub(c))
            .map(v.summary),
        ),
      ),
    ),
    http.get(
      "/api/club-invitations",
      guard(() =>
        HttpResponse.json(
          world.clubs.flatMap((c) =>
            c.invitations
              .filter((i) => i.userId === world.me)
              .map((i) => ({
                club: v.summary(c),
                invited_by: v.person(i.invitedBy),
                invited_at: i.invitedAt,
              })),
          ),
        ),
      ),
    ),
    write("post", "/api/club-invitations/:id", (club, body) => {
      club.invitations = club.invitations.filter((i) => i.userId !== world.me);
      if (body.accept) club.members.push(world.me);
      return undefined;
    }),
    http.post(
      "/api/clubs",
      guard(async ({ request }) => {
        const body = (await request.json()) as {
          name: string;
          description?: string;
          visibility?: "open" | "private";
        };
        writes.push({ method: "POST", path: "/api/clubs", body });
        if (!body.name.trim()) return text("a club needs a name", 400);
        const club: FakeClub = {
          id: Math.max(0, ...world.clubs.map((c) => c.id)) + 1,
          name: body.name.trim(),
          description: body.description ?? "",
          visibility: body.visibility ?? "private",
          ownerId: world.me,
          createdAt: day(12, 9),
          members: [world.me],
          invitations: [],
          current: null,
          past: [],
          upNext: [],
          progress: {},
        };
        world.clubs.push(club);
        return HttpResponse.json(v.full(club), { status: 201 });
      }),
    ),
    http.get(
      "/api/clubs/:id/invitable",
      guard(({ params, request }) => {
        const club = find(params.id);
        if (!club) return text("club not found", 404);
        const q = new URL(request.url).searchParams.get("q")?.toLowerCase();
        const taken = new Set([
          ...club.members,
          ...club.invitations.map((i) => i.userId),
        ]);
        return HttpResponse.json(
          Object.keys(world.people)
            .map(Number)
            .filter((id) => !taken.has(id))
            .filter((id) => !q || world.people[id]?.toLowerCase().includes(q))
            .map(v.person),
        );
      }),
    ),
    http.get(
      "/api/clubs/:id",
      guard(({ params }) => {
        const club = find(params.id);
        // A private club is hidden from anyone with no part in it.
        if (
          !club ||
          (club.visibility === "private" && v.roleOf(club) === "none")
        )
          return text("club not found", 404);
        return HttpResponse.json(v.full(club));
      }),
    ),
    write("patch", "/api/clubs/:id", (club, body) => {
      if (typeof body.name === "string") club.name = body.name.trim();
      if (typeof body.description === "string")
        club.description = body.description;
      if (body.visibility === "open" || body.visibility === "private")
        club.visibility = body.visibility;
      return HttpResponse.json(v.full(club));
    }),
    write("delete", "/api/clubs/:id", (club) => {
      world.clubs = world.clubs.filter((c) => c !== club);
      return undefined;
    }),
    write("post", "/api/clubs/:id/join", (club) => {
      club.members.push(world.me);
      return undefined;
    }),
    write("post", "/api/clubs/:id/leave", (club) => {
      if (club.ownerId === world.me) return text("you own the club", 400);
      club.members = club.members.filter((id) => id !== world.me);
      return undefined;
    }),
    write("post", "/api/clubs/:id/invitations", (club, body) => {
      club.invitations.push({
        userId: Number(body.user_id),
        invitedBy: world.me,
        invitedAt: day(12, 9),
      });
      return undefined;
    }),
    write("delete", "/api/clubs/:id/invitations/:user_id", (club, _, p) => {
      club.invitations = club.invitations.filter(
        (i) => i.userId !== Number(p.user_id),
      );
      return undefined;
    }),
    write("delete", "/api/clubs/:id/members/:user_id", (club, _, p) => {
      club.members = club.members.filter((id) => id !== Number(p.user_id));
      return undefined;
    }),
    write("put", "/api/clubs/:id/owner", (club, body) => {
      club.ownerId = Number(body.user_id);
      return undefined;
    }),
    write("post", "/api/clubs/:id/books", (club, body) => {
      if (club.current) return text("finish the current book first", 400);
      const uuid = String(body.book_uuid);
      club.current = { uuid, startedAt: day(12, 9) };
      club.upNext = club.upNext.filter((u) => u.uuid !== uuid);
      club.progress = {};
      return undefined;
    }),
    write("post", "/api/clubs/:id/books/finish", (club) => {
      if (!club.current) return text("no current book", 404);
      club.past.unshift({ ...club.current, finishedAt: day(12, 9) });
      club.current = null;
      return undefined;
    }),
    write("post", "/api/clubs/:id/suggestions", (club, body) => {
      const uuid = String(body.book_uuid);
      if (club.upNext.some((u) => u.uuid === uuid))
        return text("already on up next", 400);
      club.upNext.push({ uuid, by: world.me });
      return undefined;
    }),
    write("put", "/api/clubs/:id/suggestions/order", (club, body) => {
      const order = body.book_uuids as string[];
      club.upNext = order.flatMap(
        (uuid) => club.upNext.find((u) => u.uuid === uuid) ?? [],
      );
      return undefined;
    }),
    write("delete", "/api/clubs/:id/suggestions/:uuid", (club, _, p) => {
      club.upNext = club.upNext.filter((u) => u.uuid !== p.uuid);
      return undefined;
    }),
    http.get(
      "/api/clubs/:id/notes",
      guard(({ params }) => {
        const club = find(params.id);
        if (!club) return text("club not found", 404);
        if (!inClub(club)) return text("members only", 403);
        const { notes, locked } = club.notes ?? { notes: [], locked: 0 };
        return HttpResponse.json({ notes, locked_count: locked });
      }),
    ),
    // Your place in a club's current book, as the club's progress for you has it: the map's "You" marker.
    http.get("/api/progress/:uuid", ({ params }) => {
      const club = world.clubs.find((c) => c.current?.uuid === params.uuid);
      const mine = club?.progress[world.me];
      if (mine?.state !== "reading" || mine.percent === undefined)
        return HttpResponse.json(null);
      return HttpResponse.json(
        aWireProgress(
          aWirePosition({
            book_uuid: String(params.uuid),
            progress_percent: mine.percent,
            updated_at: mine.lastReadAt ?? 0,
          }),
        ),
      );
    }),
    http.get("/api/highlights/book/:uuid", ({ params }) =>
      HttpResponse.json(
        world.highlights.filter((h) => h.book_uuid === params.uuid),
      ),
    ),
    http.put("/api/highlights/:id/audience", async ({ params, request }) => {
      const body = (await request.json()) as {
        audience: "private" | "club" | "everyone";
        club_ids?: number[];
      };
      writes.push({
        method: "PUT",
        path: `/api/highlights/${params.id}/audience`,
        body,
      });
      world.highlights = world.highlights.map((h) =>
        h.id === Number(params.id)
          ? {
              ...h,
              audience: body.audience,
              clubs: world.clubs
                .filter((c) => body.club_ids?.includes(c.id))
                .map((c) => ({ id: c.id, name: c.name }))
                .sort((a, b) => a.name.localeCompare(b.name)),
            }
          : h,
      );
      return new HttpResponse(null, { status: 204 });
    }),
    http.get("/api/search", ({ request }) => {
      const q = new URL(request.url).searchParams.get("q")?.toLowerCase() ?? "";
      const books = Object.values(world.books)
        .filter((b) => `${b.title} ${b.author}`.toLowerCase().includes(q))
        .map((b) => v.bookOf(b.uuid));
      return HttpResponse.json(
        { books },
        { headers: { "X-Total-Count": String(books.length) } },
      );
    }),
    http.get("/api/books/:uuid/alignment", () =>
      HttpResponse.json({
        audio_files: [],
        ebook: {
          total_chars: 1000,
          chapters: world.chapters.map(([title, percent, spine_index]) => ({
            title,
            percent,
            spine_index,
          })),
        },
      }),
    ),
    http.get("/api/ebooks/:uuid/chapters", ({ params }) =>
      HttpResponse.json({
        book_uuid: String(params.uuid),
        has_text: true,
        spine_count: world.spineCount,
        chapters: [],
      }),
    ),
    http.patch("/api/highlights/:id/color", async ({ params, request }) => {
      const body = (await request.json()) as { color: Highlight["color"] };
      writes.push({
        method: "PATCH",
        path: `/api/highlights/${params.id}/color`,
        body,
      });
      world.highlights = world.highlights.map((h) =>
        h.id === Number(params.id) ? { ...h, color: body.color } : h,
      );
      return new HttpResponse(null, { status: 204 });
    }),
    http.delete("/api/highlights/:id", ({ params }) => {
      writes.push({ method: "DELETE", path: `/api/highlights/${params.id}` });
      world.highlights = world.highlights.filter(
        (h) => h.id !== Number(params.id),
      );
      return new HttpResponse(null, { status: 204 });
    }),
  ];
}

/** Holds every club read open, so a screen stays in its loading state. */
export const hangingClubs = () =>
  [
    "/api/clubs",
    "/api/clubs/browse",
    "/api/club-invitations",
    "/api/clubs/:id",
    "/api/clubs/:id/notes",
  ].map((path) =>
    http.get(path, async () => {
      await delay("infinite");
      return new HttpResponse(null);
    }),
  );

/** A club as `GET /api/clubs/{id}` sends it from `world`, for a unit test to map. */
export const clubWire = (world: ClubWorld, club: FakeClub) =>
  views(world).full(club);

/** Your invitations as `GET /api/club-invitations` sends them from `world`. */
export const invitationsWire = (world: ClubWorld) => {
  const v = views(world);
  return world.clubs.flatMap((c) =>
    c.invitations
      .filter((i) => i.userId === world.me)
      .map((i) => ({
        club: v.summary(c),
        invited_by: v.person(i.invitedBy),
        invited_at: i.invitedAt,
      })),
  );
};
