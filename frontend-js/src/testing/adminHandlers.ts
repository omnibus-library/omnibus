import { HttpResponse, http } from "msw";
import type { MetadataLibrary } from "../api";
import {
  getGetAdminHealthMockHandler200,
  getGetBackgroundTasksMockHandler200,
  getGetCleanupCountsMockHandler200,
  getGetCleanupQueueMockHandler200,
  getGetLibraryMockHandler200,
  getGetWorkerStatusMockHandler200,
  getPostCleanupDetectMockHandler202,
  getPostCleanupUndoMockHandler204,
} from "../api/generated/omnibus.msw";
import {
  type AdminHealthReport,
  AdminSetUserPasswordBody,
  type AdminUserRow,
  type BackgroundTaskRecord,
  CleanupDecisionRequest,
  type CleanupKindCounts,
  ClubsStatus,
  CreateUserRequest,
  type DeviceView,
  type EbookConvertStatus,
  EbookConvertUpdate,
  type HardcoverKeyStatus,
  type LibraryContents,
  type LibrarySection,
  type LogPage,
  type LogRecord,
  McpStatus,
  MetadataSource,
  type NotificationConnection,
  NotificationConnectionEnabled,
  NotificationConnectionInput,
  type NotificationEvent,
  NotificationTest,
  type PublicUrlStatus,
  PublicUrlUpdate,
  RegistrationStatus,
  type RequestsSettingsStatus,
  RequestsSettingsUpdate,
  ReviewLinksStatus,
  type SessionView,
  SetHardcoverKey,
  Settings,
  type SharedReviewListing,
  type SmtpConfigStatus,
  SmtpConfigUpdate,
  type SuggestionCard,
  type TaskProgress,
  UserPermissions,
  type WorkerStatus,
} from "../api/generated/schemas";
import { omnisyncSettingsHandlers } from "./omnisyncHandlers";
import { aWireAuthSession } from "./wire";

// MSW fakes and fixtures for the server-administration screens, typed by the
// generated schemas so a fixture that drifts from the spec fails to compile.

/** A library folder as `GET /api/library` reports it. */
export function aWireLibrarySection(
  overrides: Partial<LibrarySection> = {},
): LibrarySection {
  return {
    path: "/library/ebooks",
    total_files: 5,
    counts_by_ext: [
      ["epub", 4],
      ["pdf", 1],
    ],
    error: null,
    ...overrides,
  };
}

/** What `GET /api/library` reports for both folders. */
export function aWireLibraryContents(
  overrides: Partial<LibraryContents> = {},
): LibraryContents {
  return {
    ebooks: aWireLibrarySection(),
    audiobooks: aWireLibrarySection({
      path: "/library/audiobooks",
      total_files: 2,
      counts_by_ext: [["m4b", 2]],
    }),
    ...overrides,
  };
}

/** The library settings `GET /api/settings` sends. */
export function aWireSettings(overrides: Partial<Settings> = {}): Settings {
  return {
    ebook_library_path: "/library/ebooks",
    audiobook_library_path: "/library/audiobooks",
    scan_interval_hours: 24,
    ...overrides,
  };
}

/**
 * `GET` and `POST /api/settings`: the settings last saved, which a POST
 * replaces. The handler adds each posted body to `saved`.
 */
export function settingsHandlers(
  initial: Settings,
  { saved = [] }: { saved?: Settings[] } = {},
) {
  let current = initial;
  return [
    http.get("/api/settings", () => HttpResponse.json(current)),
    http.post("/api/settings", async ({ request }) => {
      current = Settings.parse(await request.json());
      saved.push(current);
      return HttpResponse.json(current);
    }),
  ];
}

/** A task in the worker feed: a scan that has not counted its files yet. */
export function aWireTaskProgress(
  overrides: Partial<TaskProgress> = {},
): TaskProgress {
  return {
    task_id: 1,
    kind: "scan",
    state: { state: "running", processed: 0 },
    started_at_ms: 1_700_000_000_000,
    last_update_ms: 1_700_000_001_000,
    ...overrides,
  };
}

/** The worker feed `GET /api/worker/status` sends; idle unless overridden. */
export function aWireWorkerStatus(
  overrides: Partial<WorkerStatus> = {},
): WorkerStatus {
  return { active: [], recent_complete: [], ...overrides };
}

/** One recorded run of a background task, finished 45 s after it started. */
export function aWireBackgroundTask(
  overrides: Partial<BackgroundTaskRecord> = {},
): BackgroundTaskRecord {
  return {
    id: 1,
    task_kind: "scan",
    status: "success",
    started_at: 1_700_000_000,
    finished_at: 1_700_000_045,
    error: null,
    ...overrides,
  };
}

export const JOB_ROUTES = {
  scan: "/api/scan-library",
  photos: "/api/authors/refetch-photos",
  chapters: "/api/audiobooks/backfill-chapters",
  bake: "/api/admin/rewrite-all-epubs",
} as const;

/** The four maintenance job routes, each answering as queued; adds the path of every POST to `queued`. */
export function maintenanceJobHandlers(queued: string[] = []) {
  return Object.values(JOB_ROUTES).map((path) =>
    http.post(path, () => {
      queued.push(path);
      return new HttpResponse(null, { status: 200 });
    }),
  );
}

/** The order a library holds until it is saved, lowest priority first. */
export const DEFAULT_METADATA_ORDER: MetadataSource[] = [
  "folder_structure",
  "embedded_tags",
  "opf_sidecar",
  "omnibus_overrides",
  "provider_match",
];

export type SavedOrder = { library: MetadataLibrary; order: MetadataSource[] };

/**
 * `GET` and `POST /api/settings/metadata-precedence/{library}`: each library's
 * saved order, which a POST replaces. The handler adds each posted body to `saved`.
 */
export function metadataOrderHandlers({
  saved = [],
}: {
  saved?: SavedOrder[];
} = {}) {
  const orders = {
    ebook: DEFAULT_METADATA_ORDER,
    audiobook: DEFAULT_METADATA_ORDER,
  };
  return (["ebook", "audiobook"] as const).flatMap((library) => {
    const path = `/api/settings/metadata-precedence/${library}`;
    return [
      http.get(path, () => HttpResponse.json(orders[library])),
      http.post(path, async ({ request }) => {
        const order = MetadataSource.array().parse(await request.json());
        orders[library] = order;
        saved.push({ library, order });
        return HttpResponse.json(order);
      }),
    ];
  });
}

/** The counts `GET /api/admin/cleanup/counts` sends: every kind, in the server's order. */
export function aWireCleanupCounts(): CleanupKindCounts[] {
  return [
    { kind: "author", counts: { pending: 3, accepted: 1, rejected: 0 } },
    { kind: "series", counts: { pending: 0, accepted: 0, rejected: 0 } },
    { kind: "tag", counts: { pending: 4, accepted: 2, rejected: 1 } },
    { kind: "book_title", counts: { pending: 7, accepted: 0, rejected: 2 } },
  ];
}

/** A pending cleanup suggestion as `GET /api/admin/cleanup/{kind}/queue` lists it: two tags merging. */
export function aWireSuggestion(
  overrides: Partial<SuggestionCard> = {},
): SuggestionCard {
  return {
    id: 1,
    kind: "tag",
    action: "merge",
    decision: "pending",
    primary_name: "Science Fiction",
    secondary_name: "Sci-Fi",
    source_names: ["Sci-Fi"],
    proposed_parts: [],
    book_count: 3,
    photo_url: null,
    created_at: 1_700_000_000,
    ...overrides,
  };
}

/** A decision as `cleanupDecisionHandler` received it. */
export type Decided = { id: number; request: CleanupDecisionRequest };

/**
 * `POST /api/admin/cleanup/suggestions/{id}/decision`: an accept answers the log id
 * `100 + id`, a reject answers null. The handler adds every decision to `decided`, and the answer
 * waits for `until` when a story holds it.
 */
export function cleanupDecisionHandler({
  decided = [],
  until = Promise.resolve(),
}: {
  decided?: Decided[];
  until?: Promise<void>;
} = {}) {
  return http.post(
    "/api/admin/cleanup/suggestions/:id/decision",
    async ({ params, request }) => {
      const id = Number(params.id);
      const body = CleanupDecisionRequest.parse(await request.json());
      decided.push({ id, request: body });
      await until;
      return HttpResponse.json({
        log_id: body.decision === "accepted" ? 100 + id : null,
      });
    },
  );
}

/** `POST /api/admin/cleanup/undo/{log_id}`, answering as undone; adds every log id to `undone`. */
export function cleanupUndoHandler({
  undone = [],
}: {
  undone?: number[];
} = {}) {
  return getPostCleanupUndoMockHandler204(({ params }) => {
    undone.push(Number(params.logId));
  });
}

/** An account as `GET /api/admin/users` lists it: a reader with two permissions. */
export function aWireAdminUser(
  overrides: Partial<AdminUserRow> = {},
): AdminUserRow {
  return {
    id: 7,
    username: "alice",
    is_admin: false,
    can_upload: true,
    can_edit: false,
    can_download: true,
    can_start_requests: false,
    can_choose_request_versions: false,
    kindle_email: null,
    display_name: null,
    created_at: 1_700_000_000,
    locked: false,
    ...overrides,
  };
}

/** The accounts the People section lists: the signed-in admin, a locked reader and one with no permission. */
export function aWireAdminUsers(): AdminUserRow[] {
  return [
    aWireAdminUser({
      id: 1,
      username: "ada",
      is_admin: true,
      can_edit: true,
    }),
    aWireAdminUser({ locked: true, kindle_email: "alice@kindle.example" }),
    aWireAdminUser({
      id: 9,
      username: "bob",
      can_upload: false,
      can_download: false,
      created_at: 1_704_067_200,
    }),
  ];
}

/**
 * `GET /api/auth/registration` and `POST /api/settings/registration`: sign-up
 * starts open, and a POST replaces that. The handler adds each posted value to `saved`.
 */
export function registrationHandlers({
  saved = [],
}: {
  saved?: boolean[];
} = {}) {
  let enabled = true;
  return [
    http.get("/api/auth/registration", () => HttpResponse.json({ enabled })),
    http.post("/api/settings/registration", async ({ request }) => {
      enabled = RegistrationStatus.parse(await request.json()).enabled;
      saved.push(enabled);
      return new HttpResponse(null, { status: 204 });
    }),
  ];
}

/** What `usersHandlers` records of the writes it answers, for a story to assert on. */
export type UserWrites = {
  unlocked: number[];
  impersonated: number[];
  created: CreateUserRequest[];
  permissions: { id: number; permissions: UserPermissions }[];
  passwords: { id: number; password: string }[];
  deleted: number[];
};

/**
 * The `/api/admin/users` routes over one list of accounts: a create adds a row,
 * a permission change or an unlock edits one, a delete removes one. The handler adds
 * every write to its `UserWrites` list.
 */
export function usersHandlers(
  initial: AdminUserRow[],
  {
    unlocked = [],
    impersonated = [],
    created = [],
    permissions = [],
    passwords = [],
    deleted = [],
  }: Partial<UserWrites> = {},
) {
  let rows = initial;
  const edit = (id: number, change: Partial<AdminUserRow>) => {
    rows = rows.map((row) => (row.id === id ? { ...row, ...change } : row));
  };
  const noContent = () => new HttpResponse(null, { status: 204 });
  return [
    http.get("/api/admin/users", () => HttpResponse.json(rows)),
    http.post("/api/admin/users", async ({ request }) => {
      const body = CreateUserRequest.parse(await request.json());
      created.push(body);
      const row = aWireAdminUser({
        id: Math.max(0, ...rows.map((r) => r.id)) + 1,
        username: body.username,
        ...body.permissions,
      });
      rows = [...rows, row];
      return HttpResponse.json(row, { status: 201 });
    }),
    http.patch(
      "/api/admin/users/:id/permissions",
      async ({ params, request }) => {
        const id = Number(params.id);
        const body = UserPermissions.parse(await request.json());
        permissions.push({ id, permissions: body });
        edit(id, body);
        return noContent();
      },
    ),
    http.post("/api/admin/users/:id/password", async ({ params, request }) => {
      const { password } = AdminSetUserPasswordBody.parse(await request.json());
      passwords.push({ id: Number(params.id), password });
      return noContent();
    }),
    http.post("/api/admin/users/:id/unlock", ({ params }) => {
      const id = Number(params.id);
      unlocked.push(id);
      edit(id, { locked: false });
      return noContent();
    }),
    http.post("/api/admin/users/:id/impersonate", ({ params }) => {
      impersonated.push(Number(params.id));
      return noContent();
    }),
    http.delete("/api/admin/users/:id", ({ params }) => {
      const id = Number(params.id);
      deleted.push(id);
      rows = rows.filter((row) => row.id !== id);
      return noContent();
    }),
  ];
}

/** A registered device as `GET /api/admin/users/{id}/devices` lists it. */
export function aWireDevice(overrides: Partial<DeviceView> = {}): DeviceView {
  return {
    id: 4,
    name: "Kobo Clara",
    client_kind: "kobo",
    client_version: null,
    created_at: 1_700_000_000,
    last_seen_at: 1_704_067_200,
    ...overrides,
  };
}

/** What `sessionsHandlers` records of the revokes it answers. */
export type Revoked = { sessions: number[]; devices: number[] };

/**
 * The session and device lists of whichever user is asked about, and the two
 * revokes. Revoking a device also ends the sessions tied to it, as the server does.
 */
export function sessionsHandlers(
  initial: { sessions: SessionView[]; devices: DeviceView[] },
  { revoked = { sessions: [], devices: [] } }: { revoked?: Revoked } = {},
) {
  let { sessions, devices } = initial;
  const noContent = () => new HttpResponse(null, { status: 204 });
  return [
    http.get("/api/admin/users/:id/sessions", () =>
      HttpResponse.json(sessions),
    ),
    http.get("/api/admin/users/:id/devices", () => HttpResponse.json(devices)),
    http.delete("/api/admin/sessions/:id", ({ params }) => {
      const id = Number(params.id);
      revoked.sessions.push(id);
      sessions = sessions.filter((session) => session.id !== id);
      return noContent();
    }),
    http.delete("/api/admin/devices/:id", ({ params }) => {
      const id = Number(params.id);
      revoked.devices.push(id);
      devices = devices.filter((device) => device.id !== id);
      sessions = sessions.filter((session) => session.device_id !== id);
      return noContent();
    }),
  ];
}

/** A relay saved through the API, the way `GET /api/smtp` reports it. */
export function aWireSmtpStatus(
  overrides: Partial<SmtpConfigStatus> = {},
): SmtpConfigStatus {
  return {
    configured: true,
    host: "smtp.example.com",
    port: 465,
    username: "mailer",
    from_email: "library@example.com",
    password_masked: "••••",
    security: "tls",
    source: "settings",
    ...overrides,
  };
}

/** What `GET /api/smtp` reports before any relay is set up. */
export function anUnconfiguredSmtp(): SmtpConfigStatus {
  return {
    configured: false,
    host: null,
    port: null,
    username: null,
    from_email: null,
    password_masked: null,
    security: "starttls",
    source: "none",
  };
}

/** What `smtpHandlers` records of the writes it answers: each posted update, and each clear or test in order. */
export type SmtpWrites = {
  saved: SmtpConfigUpdate[];
  actions: ("clear" | "test")[];
};

/**
 * The `/api/smtp` routes over one relay: a save replaces it, a clear empties it,
 * a test sends nothing. The handler records every write in `SmtpWrites`.
 */
export function smtpHandlers(
  initial: SmtpConfigStatus,
  { saved = [], actions = [] }: Partial<SmtpWrites> = {},
) {
  let current = initial;
  return [
    http.get("/api/smtp", () => HttpResponse.json(current)),
    http.post("/api/smtp", async ({ request }) => {
      const update = SmtpConfigUpdate.parse(await request.json());
      saved.push(update);
      current = aWireSmtpStatus({
        host: update.host,
        port: update.port,
        username: update.username,
        from_email: update.from_email,
        security: update.security ?? "starttls",
        password_masked: update.password ? "••••" : current.password_masked,
      });
      return HttpResponse.json(current);
    }),
    http.post("/api/smtp/clear", () => {
      actions.push("clear");
      current = anUnconfiguredSmtp();
      return HttpResponse.json(current);
    }),
    http.post("/api/smtp/test", () => {
      actions.push("test");
      return new HttpResponse(null, { status: 200 });
    }),
  ];
}

/** The request connections as `GET /api/admin/requests/settings` reports them once saved. */
export function aWireRequestsSettings(
  overrides: Partial<RequestsSettingsStatus> = {},
): RequestsSettingsStatus {
  return {
    prowlarr_url: "http://prowlarr:9696",
    prowlarr_api_key_masked: "abcd\u2026wxyz",
    prowlarr_api_key_source: "settings",
    download_client_kind: "qbittorrent",
    download_client_url: "http://qbittorrent:8080",
    download_client_username: "admin",
    download_client_password_masked: "\u2022\u2022\u2022\u2022",
    download_client_category: "omnibus",
    download_client_path_prefix: "/downloads",
    download_path_prefix: "/mnt/downloads",
    ...overrides,
  };
}

/** What `requestsHandlers` records of the writes it answers: each saved update, and each connection tested in order. */
export type RequestsWrites = {
  saved: RequestsSettingsUpdate[];
  tests: ("prowlarr" | "client")[];
};

/**
 * The `/api/admin/requests/settings` routes over one set of connections: a save
 * replaces them, and both tests answer success. The handler records every write
 * in `RequestsWrites`.
 */
export function requestsHandlers(
  initial: RequestsSettingsStatus,
  { saved = [], tests = [] }: Partial<RequestsWrites> = {},
) {
  let current = initial;
  const masked = "\u2022\u2022\u2022\u2022";
  return [
    http.get("/api/admin/requests/settings", () => HttpResponse.json(current)),
    http.put("/api/admin/requests/settings", async ({ request }) => {
      const update = RequestsSettingsUpdate.parse(await request.json());
      saved.push(update);
      current = aWireRequestsSettings({
        prowlarr_url: update.prowlarr_url || null,
        prowlarr_api_key_masked: update.prowlarr_api_key
          ? masked
          : current.prowlarr_api_key_masked,
        download_client_kind: update.download_client_kind,
        download_client_url: update.download_client_url || null,
        download_client_username: update.download_client_username || null,
        download_client_password_masked: update.download_client_password
          ? masked
          : current.download_client_password_masked,
        download_client_category: update.download_client_category,
        download_client_path_prefix: update.download_client_path_prefix || null,
        download_path_prefix: update.download_path_prefix || null,
      });
      return HttpResponse.json(current);
    }),
    http.post("/api/admin/requests/settings/test-indexer", () => {
      tests.push("prowlarr");
      return new HttpResponse(null, { status: 200 });
    }),
    http.post("/api/admin/requests/settings/test-client", () => {
      tests.push("client");
      return new HttpResponse(null, { status: 200 });
    }),
  ];
}

/** A server-wide key saved through the API, masked as `GET /api/hardcover-key` reports it. */
export function aWireKeyStatus(
  overrides: Partial<HardcoverKeyStatus> = {},
): HardcoverKeyStatus {
  return {
    configured: true,
    masked: "hc_l…3f9a",
    source: "settings",
    ...overrides,
  };
}

/** What a key route reports while no key is set. */
export const NO_KEY: HardcoverKeyStatus = {
  configured: false,
  masked: null,
  source: "none",
};

/**
 * `GET` and `POST` on one key route (`/api/hardcover-key` or
 * `/api/google-books-key`): a save sets the key, a null key removes it. The handler
 * adds each posted key, or null, to `saved`.
 */
export function secretKeyHandlers(
  path: "/api/hardcover-key" | "/api/google-books-key",
  initial: HardcoverKeyStatus,
  { saved = [] }: { saved?: (string | null)[] } = {},
) {
  let current = initial;
  return [
    http.get(path, () => HttpResponse.json(current)),
    http.post(path, async ({ request }) => {
      const key = SetHardcoverKey.parse(await request.json()).key ?? null;
      saved.push(key);
      current = key
        ? aWireKeyStatus({ masked: `${key.slice(0, 4)}…${key.slice(-4)}` })
        : NO_KEY;
      return HttpResponse.json(current);
    }),
  ];
}

/** `ebook-convert` found on the server's `PATH`, runnable. */
export function aWireEbookConvert(
  overrides: Partial<EbookConvertStatus> = {},
): EbookConvertStatus {
  return {
    available: true,
    path: "ebook-convert",
    source: "path",
    ...overrides,
  };
}

/**
 * `GET` and `POST /api/settings/ebook-convert`: a save pins the path, a null path
 * goes back to the `PATH` lookup. The handler adds each posted path, or null, to `saved`.
 */
export function ebookConvertHandlers(
  initial: EbookConvertStatus,
  { saved = [] }: { saved?: (string | null)[] } = {},
) {
  let current = initial;
  return [
    http.get("/api/settings/ebook-convert", () => HttpResponse.json(current)),
    http.post("/api/settings/ebook-convert", async ({ request }) => {
      const path = EbookConvertUpdate.parse(await request.json()).path ?? null;
      saved.push(path);
      current = path
        ? aWireEbookConvert({ path, source: "settings" })
        : aWireEbookConvert();
      return HttpResponse.json(current);
    }),
  ];
}

/**
 * `GET` and `POST /api/settings/mcp`: whether the endpoint is on, which a POST
 * replaces. The handler adds each posted value to `saved`.
 */
export function mcpHandlers(
  initial: boolean,
  { saved = [] }: { saved?: boolean[] } = {},
) {
  let enabled = initial;
  return [
    http.get("/api/settings/mcp", () => HttpResponse.json({ enabled })),
    http.post("/api/settings/mcp", async ({ request }) => {
      enabled = McpStatus.parse(await request.json()).enabled;
      saved.push(enabled);
      return new HttpResponse(null, { status: 204 });
    }),
  ];
}

/** One review shared by link, as `GET /api/admin/review-shares` lists it. */
export function aWireSharedReview(
  overrides: Partial<SharedReviewListing> = {},
): SharedReviewListing {
  return {
    review_id: 7,
    user_id: 3,
    username: "Grace",
    book_uuid: "ec8495e8-0ce8-4cb1-8c1d-b646b0a717e0",
    book_title: "Piranesi",
    shared_at: 1_760_400_000,
    shared_at_iso: "2025-10-14T00:00:00Z",
    url: "https://books.example.com/share/reviews/token-7",
    ...overrides,
  };
}

/**
 * The public reviews switch and the list under it: `GET`/`POST /api/settings/review-links`,
 * `GET /api/admin/review-shares` and its `DELETE`, which removes the row. Each saved switch
 * value lands in `saved`, each stopped `review_id` in `stopped`.
 */
export function reviewLinksHandlers(
  initial: { enabled?: boolean; shared?: SharedReviewListing[] } = {},
  { saved = [], stopped = [] }: { saved?: boolean[]; stopped?: number[] } = {},
) {
  let enabled = initial.enabled ?? false;
  let shared = initial.shared ?? [];
  return [
    http.get("/api/settings/review-links", () =>
      HttpResponse.json({ enabled }),
    ),
    http.post("/api/settings/review-links", async ({ request }) => {
      enabled = ReviewLinksStatus.parse(await request.json()).enabled;
      saved.push(enabled);
      return new HttpResponse(null, { status: 204 });
    }),
    // A link is listed with its address only while it would open, as on the server.
    http.get("/api/admin/review-shares", () =>
      HttpResponse.json(
        shared.map((s) => ({ ...s, url: enabled ? s.url : null })),
      ),
    ),
    http.delete("/api/admin/review-shares/:id", ({ params }) => {
      const id = Number(params.id);
      if (!shared.some((s) => s.review_id === id))
        return new HttpResponse("no shared review has that id", {
          status: 404,
        });
      stopped.push(id);
      shared = shared.filter((s) => s.review_id !== id);
      return new HttpResponse(null, { status: 204 });
    }),
  ];
}

/** The book clubs switch: `GET`/`POST /api/settings/clubs`; each saved value lands in `saved`. */
export function clubsSettingHandlers(
  initial = true,
  { saved = [] }: { saved?: boolean[] } = {},
) {
  let enabled = initial;
  return [
    http.get("/api/settings/clubs", () => HttpResponse.json({ enabled })),
    http.post("/api/settings/clubs", async ({ request }) => {
      enabled = ClubsStatus.parse(await request.json()).enabled;
      saved.push(enabled);
      return new HttpResponse(null, { status: 204 });
    }),
  ];
}

/** What `GET /api/settings/public-url` reports for a URL saved through the API. */
export function aWirePublicUrl(
  overrides: Partial<PublicUrlStatus> = {},
): PublicUrlStatus {
  return { url: "https://books.example.com", source: "settings", ...overrides };
}

/**
 * `GET` and `POST /api/settings/public-url`: a save sets the URL without its trailing
 * slash, a blank or null one clears it back to `env` (when given), and anything but an
 * http(s) address answers 422 as the server does. The handler adds each posted URL to `saved`.
 */
export function publicUrlHandlers(
  initial: PublicUrlStatus,
  {
    saved = [],
    env = null,
  }: { saved?: (string | null)[]; env?: string | null } = {},
) {
  let current = initial;
  return [
    http.get("/api/settings/public-url", () => HttpResponse.json(current)),
    http.post("/api/settings/public-url", async ({ request }) => {
      const url = PublicUrlUpdate.parse(await request.json()).url ?? null;
      saved.push(url);
      if (url === null || url.trim() === "") {
        current = env
          ? { url: env, source: "env" }
          : { url: null, source: "none" };
      } else if (!/^https?:\/\//.test(url.trim())) {
        return new HttpResponse(
          "public url must start with http:// or https://",
          { status: 422 },
        );
      } else {
        current = { url: url.trim().replace(/\/+$/, ""), source: "settings" };
      }
      return HttpResponse.json(current);
    }),
  ];
}

/** An ntfy connection saved with a token, as `GET /api/admin/notifications/connections` lists it. */
export function aWireNotificationConnection(
  overrides: Partial<NotificationConnection> = {},
  settings: Partial<NotificationConnection["settings"]> = {},
): NotificationConnection {
  return {
    id: 1,
    name: "Phone",
    enabled: true,
    events: ["request_needs_chooser"],
    last_delivery: null,
    ...overrides,
    settings: {
      kind: "ntfy",
      server_url: "https://ntfy.sh",
      topic: "omnibus-requests",
      auth: "token",
      username: null,
      token_set: true,
      password_set: false,
      priority: 3,
      tags: [],
      include_details: true,
      ...settings,
    },
  };
}

/** What `notificationHandlers` records of the writes it answers, each body exactly as sent. */
export type NotificationWrites = {
  created: unknown[];
  updated: { id: number; body: unknown }[];
  /** Each switch flip, as the method, path and body it arrived with. */
  switched: { method: string; path: string; body: unknown }[];
  deleted: number[];
  tested: unknown[];
};

/**
 * Why the server would refuse to lend `was`'s saved secret to `input`, which leaves it out:
 * it goes only to the address it was saved for, and a password only to its username too.
 */
function lentSecretRefusal(
  input: NotificationConnectionInput["settings"],
  was: NotificationConnection["settings"],
): string | null {
  const urlChanged = input.server_url.trim() !== was.server_url;
  if (input.auth === "token" && !input.token && was.token_set && urlChanged) {
    return "enter the token again: the server URL changed";
  }
  if (input.auth === "basic" && !input.password && was.password_set) {
    if (urlChanged) return "enter the password again: the server URL changed";
    if ((input.username ?? "").trim() !== (was.username ?? "")) {
      return "enter the password again: the username changed";
    }
  }
  return null;
}

/** A saved connection's settings after `input` replaces them: a secret left out is kept while the mode stays. */
function storedSettings(
  input: NotificationConnectionInput["settings"],
  was: NotificationConnection["settings"] | null,
): NotificationConnection["settings"] {
  const kept = (mode: "token" | "basic", set: boolean | undefined) =>
    was?.auth === mode && set === true;
  return {
    kind: "ntfy",
    // Kept as typed, trailing slash and all, as the server keeps it.
    server_url: input.server_url.trim(),
    topic: input.topic.trim(),
    auth: input.auth,
    username: input.auth === "basic" ? (input.username ?? null) : null,
    token_set:
      input.auth === "token" &&
      (input.token ? true : kept("token", was?.token_set)),
    password_set:
      input.auth === "basic" &&
      (input.password ? true : kept("basic", was?.password_set)),
    priority: input.priority ?? 3,
    tags: input.tags ?? [],
    include_details: input.include_details ?? true,
  };
}

/**
 * The `/api/admin/notifications` routes over a list of connections: a create adds one (on
 * unless `enabled` says otherwise), a save replaces one but keeps its on/off value when
 * `enabled` is left out (404 once it is gone), a PATCH turns one on or off and changes nothing
 * else (422 for any body but `{enabled}`), a delete removes one and a test answers 204.
 * A save or test that leaves a secret out where the server wouldn't lend it answers 422.
 * Secrets are never sent back, only whether one is set. The handler records every write.
 */
export function notificationHandlers(
  initial: NotificationConnection[],
  {
    available = ["request_needs_chooser"],
    writes = {},
  }: {
    available?: NotificationEvent[];
    writes?: Partial<NotificationWrites>;
  } = {},
) {
  let connections = initial;
  const gone = () =>
    new HttpResponse("notification connection not found", { status: 404 });
  const idOf = (params: Record<string, unknown>) => Number(params.id);
  return [
    http.get("/api/admin/notifications/connections", () =>
      HttpResponse.json({
        connections: [...connections].sort((a, b) =>
          a.name.localeCompare(b.name),
        ),
        available_events: available,
      }),
    ),
    http.post("/api/admin/notifications/connections", async ({ request }) => {
      const body = await request.json();
      writes.created?.push(body);
      const input = NotificationConnectionInput.parse(body);
      const created: NotificationConnection = {
        id: Math.max(0, ...connections.map((c) => c.id)) + 1,
        name: input.name.trim(),
        enabled: input.enabled ?? true,
        events: input.events,
        last_delivery: null,
        settings: storedSettings(input.settings, null),
      };
      connections = [...connections, created];
      return HttpResponse.json(created, { status: 201 });
    }),
    http.put(
      "/api/admin/notifications/connections/:id",
      async ({ request, params }) => {
        const id = idOf(params);
        const body = await request.json();
        writes.updated?.push({ id, body });
        const was = connections.find((c) => c.id === id);
        if (!was) return gone();
        const input = NotificationConnectionInput.parse(body);
        const refusal = lentSecretRefusal(input.settings, was.settings);
        if (refusal) return new HttpResponse(refusal, { status: 422 });
        const saved: NotificationConnection = {
          ...was,
          name: input.name.trim(),
          enabled: input.enabled ?? was.enabled,
          events: input.events,
          settings: storedSettings(input.settings, was.settings),
        };
        connections = connections.map((c) => (c.id === id ? saved : c));
        return HttpResponse.json(saved);
      },
    ),
    http.patch(
      "/api/admin/notifications/connections/:id",
      async ({ request, params }) => {
        const id = idOf(params);
        const body = await request.json();
        writes.switched?.push({
          method: request.method,
          path: new URL(request.url).pathname,
          body,
        });
        // Strict, as the server denies any key but `enabled`.
        const parsed = NotificationConnectionEnabled.strict().safeParse(body);
        if (!parsed.success) {
          return new HttpResponse(parsed.error.message, { status: 422 });
        }
        const { enabled } = parsed.data;
        const was = connections.find((c) => c.id === id);
        if (!was) return gone();
        const switched = { ...was, enabled };
        connections = connections.map((c) => (c.id === id ? switched : c));
        return HttpResponse.json(switched);
      },
    ),
    http.delete("/api/admin/notifications/connections/:id", ({ params }) => {
      const id = idOf(params);
      writes.deleted?.push(id);
      if (!connections.some((c) => c.id === id)) return gone();
      connections = connections.filter((c) => c.id !== id);
      return new HttpResponse(null, { status: 204 });
    }),
    http.post("/api/admin/notifications/test", async ({ request }) => {
      const body = await request.json();
      writes.tested?.push(body);
      const test = NotificationTest.parse(body);
      const was = connections.find((c) => c.id === test.id);
      if (test.id != null && !was) return gone();
      const refusal = was && lentSecretRefusal(test.settings, was.settings);
      if (refusal) return new HttpResponse(refusal, { status: 422 });
      return new HttpResponse(null, { status: 204 });
    }),
  ];
}

/** A healthy server: both folders set, the search index in step, an idle worker and a quiet error ring. */
export function aWireAdminHealth(
  overrides: Partial<AdminHealthReport> = {},
): AdminHealthReport {
  return {
    index: {
      ebook_library_path: "/library/ebooks",
      audiobook_library_path: "/library/audiobooks",
      book_count: 42,
      author_count: 7,
      series_count: 3,
      ghosted_book_count: 0,
    },
    worker_queue: [],
    fts: { books_rows: 42, fts_rows: 42, in_sync: true },
    storage: {
      library_bytes: 3_100_000,
      covers_bytes: 512,
      thumbs_bytes: 1_000,
      thumbs_cap_bytes: 5_000_000_000,
      hls_bytes: 0,
      hls_cap_bytes: 5_000_000_000,
      export_epub_bytes: 2_000,
      export_epub_cap_bytes: 5_000_000_000,
    },
    last_errors: [],
    ...overrides,
  };
}

/** One log record as `GET /api/admin/logs` lists it. */
export function aWireLogRecord(overrides: Partial<LogRecord> = {}): LogRecord {
  return {
    timestamp: "2026-07-19T10:30:12.345678Z",
    level: "INFO",
    target: "omnibus::backend",
    message: "request handled",
    fields: null,
    ...overrides,
  };
}

/** One page of log records, with nothing after it. */
export function aWireLogPage(overrides: Partial<LogPage> = {}): LogPage {
  return {
    records: [aWireLogRecord()],
    page: 0,
    per_page: 50,
    has_more: false,
    ...overrides,
  };
}

/** The query parameters of one `GET /api/admin/logs`, as received. */
export type LogRequest = Record<string, string>;

/** `GET /api/admin/logs`: `page` answers each request, and the handler adds every request's query to `received`. */
export function logsHandler(
  page: (request: LogRequest) => LogPage | Promise<LogPage>,
  { received = [] }: { received?: LogRequest[] } = {},
) {
  return http.get("/api/admin/logs", async ({ request }) => {
    const query = Object.fromEntries(new URL(request.url).searchParams);
    received.push(query);
    return HttpResponse.json(await page(query));
  });
}

/** The happy-path fakes for every admin section ported so far; a story's own handlers replace them. */
export function adminHandlers() {
  return [
    ...settingsHandlers(aWireSettings()),
    getGetLibraryMockHandler200(() => aWireLibraryContents()),
    getGetWorkerStatusMockHandler200(() => aWireWorkerStatus()),
    ...maintenanceJobHandlers(),
    getGetBackgroundTasksMockHandler200(() => [aWireBackgroundTask()]),
    ...metadataOrderHandlers(),
    getGetCleanupCountsMockHandler200(aWireCleanupCounts),
    getPostCleanupDetectMockHandler202(),
    ...registrationHandlers(),
    ...usersHandlers(aWireAdminUsers()),
    ...sessionsHandlers({
      sessions: [aWireAuthSession()],
      devices: [aWireDevice()],
    }),
    ...smtpHandlers(aWireSmtpStatus()),
    ...requestsHandlers(aWireRequestsSettings()),
    ...secretKeyHandlers("/api/hardcover-key", aWireKeyStatus()),
    ...secretKeyHandlers("/api/google-books-key", NO_KEY),
    ...ebookConvertHandlers(aWireEbookConvert()),
    ...mcpHandlers(false),
    ...publicUrlHandlers(aWirePublicUrl()),
    ...clubsSettingHandlers(),
    ...reviewLinksHandlers({ enabled: true, shared: [aWireSharedReview()] }),
    ...omnisyncSettingsHandlers(),
    ...notificationHandlers([aWireNotificationConnection()]),
    getGetAdminHealthMockHandler200(() => aWireAdminHealth()),
    logsHandler(() => aWireLogPage()),
  ];
}
