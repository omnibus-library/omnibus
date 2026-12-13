import { useMutation, useQuery } from "@tanstack/react-query";
import {
  type ReactNode,
  type Ref,
  useEffect,
  useId,
  useRef,
  useState,
} from "react";
import { Link, useLocation } from "react-router";
import {
  type Book,
  type BookUuid,
  bookRequestQuery,
  bookRequestsQuery,
  chooseRequestVersion,
  type BookRequest as Request,
  type RequestKind,
  type RequestListing,
  type RequestVersion,
  thumbUrl,
  wishlistBooksQuery,
} from "../../api";
import { Button } from "../../components/Button/Button";
import { Cover } from "../../components/Cover/Cover";
import { ExternalGlyph } from "../../components/Glyphs/Glyphs";
import { BusyLabel, Loading } from "../../components/Loading/Loading";
import { PageError, PageNotFound } from "../../components/PageState/PageState";
import { PageTitle } from "../../components/PageTitle/PageTitle";
import { useToast } from "../../components/Toast/Toast";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { nowSecs, recency } from "../../format";
import { useCurrentUser } from "../../session";
import { PHONE_QUERY, useMediaQuery } from "../../useMediaQuery";
import { bookQuery } from "../BookDetail/queries";
import { CoverOffer } from "./CoverOffer";
import {
  type DossierVariant,
  RequestAgain,
  RequestHistory,
} from "./RequestHistory";
import {
  ADMIN_WAIT_HEADING,
  canCancel,
  convertsToEpub,
  downloadPercent,
  firstShown,
  fromWishlists,
  holds,
  isCancellable,
  isDownloading,
  isSearchSlow,
  isSearchStale,
  kindChip,
  kindLabel,
  LOOKING_LABEL,
  LOOKING_SLOW_LABEL,
  offersRequestAgain,
  pickedHeading,
  pickedMeta,
  pickedVersion,
  progressPercent,
  type RequestStep,
  SEARCH_SLOW_AFTER_SECS,
  SEARCH_STALE_AFTER_SECS,
  SEP,
  splitBookRequests,
  stateView,
  stepsFor,
  versionSource,
  versionsFound,
  wishersLine,
} from "./requestView";
import { useNowPast } from "./useNowPast";
import {
  messageOf,
  useAnswer,
  useCancel,
  useRetry,
  useSwap,
} from "./useRequestActions";
import { useStartRequest } from "./useStartRequest";
import { useTimeLeft } from "./useTimeLeft";
import "./BookRequest.css";

/** One version found: its name, its source line, a Best match or Didn’t work tag, a convert tag, and Choose. */
function VersionRow({
  version,
  choosing,
  locked,
  onChoose,
  rowRef,
}: {
  version: RequestVersion;
  /** This is the version being chosen. */
  choosing: boolean;
  /** Some version is being chosen, so no other can be. */
  locked: boolean;
  onChoose: () => void;
  /** Lets the page move focus to this row. */
  rowRef?: Ref<HTMLLIElement>;
}) {
  const nameId = useId();
  const metaId = useId();
  const bestId = useId();
  const convertId = useId();
  const best = version.bestMatch && !version.rejected;
  const converts = convertsToEpub(version) && !version.rejected;
  return (
    <li
      ref={rowRef}
      tabIndex={-1}
      className="rq-version"
      data-testid="request-version"
      data-best-match={best}
      data-rejected={version.rejected}
    >
      <div className="rq-version-text">
        <p className="rq-version-name" data-testid="request-version-name">
          {version.infoUrl ? (
            <a
              className="rq-version-link"
              href={version.infoUrl}
              target="_blank"
              rel="noopener noreferrer"
            >
              <span id={nameId}>{version.title}</span>
              <span className="sr-only">
                , opens the source’s page in a new tab
              </span>
              {/* The word joiner keeps the arrow on the name's last line. */}
              <span className="rq-version-arrow" aria-hidden="true">
                {"\u2060"}
                <ExternalGlyph />
              </span>
            </a>
          ) : (
            <span id={nameId}>{version.title}</span>
          )}
        </p>
        <p
          id={metaId}
          className="rq-version-meta"
          data-testid="request-version-meta"
        >
          {versionSource(version)}
        </p>
        {version.rejected ? (
          <p className="rq-tag" data-testid="request-didnt-work">
            Didn’t work
          </p>
        ) : (
          best && (
            <p id={bestId} className="rq-tag" data-testid="request-best-match">
              Best match
            </p>
          )
        )}
        {converts && (
          <p id={convertId} className="rq-tag" data-testid="request-converts">
            We’ll convert it to EPUB
          </p>
        )}
      </div>
      {!version.rejected && (
        <Button
          variant={best ? "primary" : "default"}
          size="sm"
          data-testid="request-choose"
          aria-describedby={`${nameId} ${metaId}${best ? ` ${bestId}` : ""}${converts ? ` ${convertId}` : ""}`}
          aria-busy={choosing}
          // aria-disabled, not disabled: a control that disables itself drops the keyboard's focus.
          aria-disabled={locked}
          onClick={() => {
            if (!locked) onChoose();
          }}
        >
          <BusyLabel busy={choosing} label="Choose" busyLabel="Choosing…" />
        </Button>
      )}
    </li>
  );
}

function Choices({
  request,
  focusFirst,
  onFocused,
}: {
  request: Request;
  /** Move focus to the first version, once, as the lane arrives after a swap. */
  focusFirst: boolean;
  onFocused: () => void;
}) {
  const first = useRef<HTMLLIElement>(null);
  useEffect(() => {
    if (!focusFirst) return;
    first.current?.focus();
    onFocused();
  }, [focusFirst, onFocused]);
  const listId = useId();
  const [all, setAll] = useState(false);
  const toast = useToast();
  const answer = useAnswer(request.id);
  const choose = useMutation({
    mutationFn: (versionId: number) =>
      chooseRequestVersion(request.id, versionId),
    onSuccess: answer,
    onError: (error) =>
      toast(`Couldn’t choose that version: ${messageOf(error)}`),
  });
  const collapsed = firstShown(request.versions);
  const shown = all ? request.versions : collapsed;
  const hidden = request.versions.length - collapsed.length;
  return (
    <>
      {request.note && (
        <p className="rq-note" data-testid="request-note">
          {request.note}
        </p>
      )}
      <p className="rq-found" data-testid="request-versions-found">
        {versionsFound(request.versions)}
      </p>
      <ul id={listId} className="rq-versions" aria-label="Versions found">
        {shown.map((version, index) => (
          <VersionRow
            key={version.id}
            rowRef={index === 0 ? first : undefined}
            version={version}
            choosing={choose.isPending && choose.variables === version.id}
            locked={choose.isPending}
            onChoose={() => choose.mutate(version.id)}
          />
        ))}
      </ul>
      {hidden > 0 && (
        <div className="rq-version-links">
          <button
            type="button"
            className="rq-link"
            data-testid="request-show-more"
            aria-expanded={all}
            aria-controls={listId}
            onClick={() => setAll(!all)}
          >
            {all ? "Show fewer" : `Show ${hidden} more`}
          </button>
        </div>
      )}
    </>
  );
}

/** What a reader who can't pick versions sees in place of the versions found: who picks one, and that nothing is theirs to do. */
function AdminWait() {
  return (
    <div className="rq-wait" data-testid="request-waiting-for-admin">
      <p className="rq-wait-title">An admin will pick a version</p>
      <p className="rq-version-meta">
        You’ll see it download here once they do.
      </p>
    </div>
  );
}

/** The version picked, named as its row named it: the release name over its size and source, with `children` (a download's bar) between, and `extra` (its time left) after the source. */
function Picked({
  request,
  children,
  extra,
}: {
  request: Request;
  children?: ReactNode;
  extra?: string | null;
}) {
  const picked = pickedVersion(request);
  const meta = [picked ? pickedMeta(picked) : "", extra ?? ""]
    .filter((part) => part)
    .join(SEP);
  return (
    <div className="rq-picked" data-testid="request-chosen">
      <p className="rq-version-name" title={picked?.title}>
        {picked ? picked.title : "Your pick"}
      </p>
      {children}
      {meta && <p className="rq-version-meta">{meta}</p>}
    </div>
  );
}

/** The one bar for a download: a native progress element, labelled; its percent is on the lane's stepper. Before the client has reported, the bar has no value. Once it is complete, the wait is for the library to take it. */
function Downloading({ request }: { request: Request }) {
  if ((request.progress ?? 0) >= 1) {
    return (
      <Loading
        kind="inline"
        label="Adding it to the library…"
        testId="request-downloading"
      />
    );
  }
  const percent =
    request.progress === null ? null : progressPercent(request.progress);
  return (
    <div className="rq-progress" data-testid="request-downloading">
      <progress
        className="rq-bar"
        aria-label="Download progress"
        value={percent ?? undefined}
        max={100}
      />
    </div>
  );
}

/** A download in its own card: the pick, its bar and its time left, with Choose another and Cancel beside. A phone heads the card with the format and size, dims the release name, ends on the percent and time left, and sets the buttons below. */
function Download({
  request,
  actions,
}: {
  request: Request;
  actions: ReactNode;
}) {
  const phone = useMediaQuery(PHONE_QUERY);
  const left = useTimeLeft(request);
  if (!phone) {
    return (
      <div className="rq-download">
        <Picked request={request} extra={left}>
          <Downloading request={request} />
        </Picked>
        {actions}
      </div>
    );
  }
  const picked = pickedVersion(request);
  const percent = downloadPercent(request);
  const heading = picked ? pickedHeading(picked) : "Your pick";
  return (
    <>
      <div className="rq-download" data-testid="request-chosen">
        <div className="rq-picked">
          <p className="rq-download-heading">{heading}</p>
          {picked && <p className="rq-version-meta">{picked.title}</p>}
          <Downloading request={request} />
          {(percent !== null || left) && (
            <p className="rq-version-meta">
              {percent !== null && (
                <span data-testid="request-percent">{percent}%</span>
              )}
              {percent !== null && left && SEP}
              {left}
            </p>
          )}
        </div>
      </div>
      {actions}
    </>
  );
}

/** The version a ready request added, as a download's card shows its pick, with when it was added where the time left was; a phone heads it with the format and size. */
function Added({ request }: { request: Request }) {
  const phone = useMediaQuery(PHONE_QUERY);
  const picked = pickedVersion(request);
  if (!picked) return null;
  const added = `added ${recency(nowSecs(), request.updatedAt)}`;
  if (!phone) {
    return (
      <div className="rq-download">
        <Picked request={request} extra={added} />
      </div>
    );
  }
  const meta = [picked.indexer, added].filter((part) => part).join(SEP);
  return (
    <div className="rq-download" data-testid="request-chosen">
      <div className="rq-picked">
        <p className="rq-download-heading">{pickedHeading(picked)}</p>
        <p className="rq-version-meta">{picked.title}</p>
        <p className="rq-version-meta">{meta}</p>
      </div>
    </div>
  );
}

/** Where a request stands as steps: Looking, Choose a version, On its way, Ready. */
function Steps({ steps }: { steps: readonly RequestStep[] }) {
  // A phone shows the download's percent in its card instead.
  const phone = useMediaQuery(PHONE_QUERY);
  return (
    <ol className="rq-steps" aria-label="Progress of this request">
      {steps.map((step) => (
        <li
          key={step.label}
          className="rq-step"
          data-status={step.status}
          aria-current={step.status === "current" ? "step" : undefined}
        >
          <span className="rq-step-dot" aria-hidden="true" />
          <span>
            {step.label}
            {step.percent !== null && !phone && (
              <>
                {" · "}
                <span data-testid="request-percent">{step.percent}%</span>
              </>
            )}
          </span>
        </li>
      ))}
    </ol>
  );
}

/** The small ghost Cancel; it reads "Cancel request" while nothing the request holds is moving. */
function CancelButton({
  request,
  cancel,
  busy,
  flush,
  cancelLabel,
}: {
  request: Request;
  cancel: ReturnType<typeof useCancel>;
  /** Whether a write on the lane is running, so a second click does nothing. */
  busy: boolean;
  /** Whether it starts the row, so its label lines up with the text links above. */
  flush: boolean;
  /** Names whose request it is when the viewer is cancelling another reader's. */
  cancelLabel: string | undefined;
}) {
  const early = request.state === "choose" || request.state === "stuck";
  return (
    <Button
      variant="ghost"
      size="sm"
      className={flush ? "rq-flush" : undefined}
      data-testid="request-cancel"
      aria-label={cancelLabel}
      // aria-disabled, not disabled: a control that disables itself drops the keyboard's focus.
      aria-disabled={busy}
      aria-busy={cancel.isPending}
      onClick={() => {
        if (!busy) cancel.mutate();
      }}
    >
      <BusyLabel
        busy={cancel.isPending}
        label={early ? "Cancel request" : "Cancel"}
        busyLabel="Cancelling…"
      />
    </Button>
  );
}

/** Cancel while a request is still going, and Choose another while its version downloads and the viewer can pick versions; one at a time. */
function Actions({
  request,
  cancel,
  swap,
  canSwap,
  busy,
  cancelLabel,
}: {
  request: Request;
  cancel: ReturnType<typeof useCancel>;
  swap: ReturnType<typeof useSwap>;
  canSwap: boolean;
  /** Whether a write on the lane is running, so a second click does nothing. */
  busy: boolean;
  /** Names whose request it is when the viewer is cancelling another reader's. */
  cancelLabel: string | undefined;
}) {
  return (
    <div className="rq-actions">
      {canSwap && isDownloading(request) && (
        <Button
          variant="ghost"
          size="sm"
          data-testid="request-pick-another"
          // aria-disabled, not disabled: a control that disables itself drops the keyboard's focus.
          aria-disabled={busy}
          aria-busy={swap.isPending}
          onClick={() => {
            if (!busy) swap.mutate();
          }}
        >
          <BusyLabel
            busy={swap.isPending}
            label="Choose another"
            busyLabel="Choosing…"
          />
        </Button>
      )}
      <CancelButton
        request={request}
        cancel={cancel}
        busy={busy}
        flush={request.state === "choose"}
        cancelLabel={cancelLabel}
      />
    </div>
  );
}

/** Tries the request again; it waits while any write on the lane runs, so two answers never race for the cached request. */
function TryAgain({
  retry,
  busy,
}: {
  retry: ReturnType<typeof useRetry>;
  busy: boolean;
}) {
  return (
    <Button
      variant="primary"
      data-testid="request-try-again"
      // aria-disabled, not disabled: a control that disables itself drops the keyboard's focus.
      aria-disabled={busy}
      aria-busy={retry.isPending}
      onClick={() => {
        if (!busy) retry.mutate();
      }}
    >
      <BusyLabel busy={retry.isPending} label="Try again" busyLabel="Trying…" />
    </Button>
  );
}

function Stuck({
  canChoose,
  retry,
  busy,
  cancelButton,
}: {
  canChoose: boolean;
  retry: ReturnType<typeof useRetry>;
  busy: boolean;
  /** The viewer's Cancel, after Try again in one row; absent when they may not cancel. */
  cancelButton: ReactNode;
}) {
  return (
    <div className="rq-stuck">
      {canChoose ? (
        <div className="rq-actions">
          <TryAgain retry={retry} busy={busy} />
          {cancelButton}
        </div>
      ) : (
        <>
          <p className="rq-note" data-testid="request-waiting-to-try-again">
            Waiting for someone who can pick versions to try again.
          </p>
          {cancelButton && <div className="rq-actions">{cancelButton}</div>}
        </>
      )}
    </div>
  );
}

/** Whether a search that began at `updatedAt` should have ended by now; re-checked when it would turn so. */
const useSearchStale = (updatedAt: number) =>
  isSearchStale(updatedAt, useNowPast(updatedAt + SEARCH_STALE_AFTER_SECS));

/** Whether a search that began at `updatedAt` has run long enough to say it is still going; re-checked when it would turn so. */
const useSearchSlow = (updatedAt: number) =>
  isSearchSlow(updatedAt, useNowPast(updatedAt + SEARCH_SLOW_AFTER_SECS));

/** The wait for a search, with a way out once it has run past its timeout. */
function Looking({
  request,
  canChoose,
  retry,
  busy,
}: {
  request: Request;
  canChoose: boolean;
  retry: ReturnType<typeof useRetry>;
  busy: boolean;
}) {
  const slow = useSearchSlow(request.updatedAt);
  const stale = useSearchStale(request.updatedAt);
  return (
    <>
      <Loading
        kind="section"
        label={slow ? LOOKING_SLOW_LABEL : LOOKING_LABEL}
        testId="request-looking"
      />
      {stale && canChoose && (
        <div className="rq-stuck">
          <p className="rq-note" data-testid="request-still-looking">
            Still looking…
          </p>
          <TryAgain retry={retry} busy={busy} />
        </div>
      )}
    </>
  );
}

/** Who made a request and how long ago: "requested by (AL) Ada Lovelace · 2h ago"; a phone drops "requested by". */
function Requester({
  request,
  listing,
}: {
  request: Request;
  listing: RequestListing;
}) {
  const viewer = useCurrentUser();
  const phone = useMediaQuery(PHONE_QUERY);
  const mine = request.userId === viewer.id;
  const user = {
    id: request.userId,
    name: listing.requesterName,
    hasAvatar: listing.requesterHasAvatar,
  };
  return (
    <p className="rq-requester" data-testid="request-requester">
      {!phone && <span>· requested by</span>}{" "}
      <UserAvatar
        user={user}
        className="rq-avatar"
        photoClassName="rq-avatar-photo"
      />{" "}
      <span className="rq-requester-name">
        {mine ? "You" : listing.requesterName}
      </span>{" "}
      <span>· {recency(nowSecs(), request.createdAt)}</span>
    </p>
  );
}

/** A request's lane: its format, who asked, and what became of it in the state's own words. */
function Lane({
  request,
  context,
  main,
}: {
  request: Request;
  context: LaneContext;
  /** The request the page or pane is for, rather than another of the book's. */
  main: boolean;
}) {
  const viewer = useCurrentUser();
  const titleId = useId();
  // Held here: a cancelled request has no Cancel button left, but its Undo toast still needs this.
  const title = useRef<HTMLHeadingElement>(null);
  const focusTitle = () => title.current?.focus();
  const { focusNew } = context;
  useEffect(() => {
    if (focusNew.current !== request.kind) return;
    focusNew.current = null;
    title.current?.focus();
  }, [focusNew, request.kind]);
  const cancel = useCancel(request.id, focusTitle);
  const [focusVersions, setFocusVersions] = useState(false);
  const swap = useSwap(request.id, () => setFocusVersions(true));
  const retry = useRetry(request.id, focusTitle);
  // Cancel, swap and retry wait for each other, so a late answer can't overwrite a newer one.
  const busy = cancel.isPending || swap.isPending || retry.isPending;
  const now = useNowPast(request.cancelAt);
  // Anyone may read a request; picking versions is a permission of its own, and its maker may always cancel.
  const canChoose = viewer.canChooseRequestVersions;
  const listing = context.listings?.find((l) => l.request.id === request.id);
  const mine = request.userId === viewer.id;
  // Another reader's Cancel names whose request it is, so it waits for the list that says.
  const cancelLabel = mine
    ? undefined
    : listing &&
      `Cancel ${listing.requesterName}’s request for ${context.book.title}`;
  const mayCancel =
    canCancel(viewer, request) &&
    isCancellable(request) &&
    (mine || cancelLabel);
  // A stuck lane puts its Cancel in Try again's row instead.
  const actions = mayCancel && request.state !== "stuck" && (
    <Actions
      request={request}
      cancel={cancel}
      swap={swap}
      canSwap={canChoose}
      busy={busy}
      cancelLabel={cancelLabel}
    />
  );
  const Heading = context.variant === "pane" ? "h3" : "h2";
  const view = stateView(
    request.state,
    request.stuckReason,
    request.kind,
    request.stuckDetail,
  );
  const { note, explicit } = view;
  const heading =
    request.state === "choose" && !canChoose
      ? ADMIN_WAIT_HEADING
      : view.heading;
  const steps = stepsFor(request, canChoose);
  return (
    <section
      className="rq-panel rq-lane"
      aria-labelledby={titleId}
      data-needs-you={request.state === "choose" && canChoose}
      data-testid={`${main ? "request-lane" : "request-other-lane"}-${request.kind}`}
    >
      <div className="rq-lane-head">
        <span className="rq-chip">{kindChip(request.kind)}</span>
        <Heading
          ref={title}
          tabIndex={-1}
          id={titleId}
          className="rq-lane-title"
        >
          {kindLabel(request.kind)}
        </Heading>
        {listing && <Requester request={request} listing={listing} />}
      </div>
      {/* The stepper shows where it stands; the words stay for a screen reader to announce, with the error under a stuck heading. */}
      <div className={steps ? "ld-sr" : "rq-status"} role="status">
        <p
          className="rq-state"
          data-testid="request-state"
          data-state={request.state}
        >
          {heading}
        </p>
        {!steps && note && (
          <p
            className="rq-note"
            data-testid={explicit ? "request-stuck-detail" : undefined}
          >
            {note}
          </p>
        )}
      </div>
      {steps && <Steps steps={steps} />}
      {request.state === "looking" && (
        <Looking
          request={request}
          canChoose={canChoose}
          retry={retry}
          busy={busy}
        />
      )}
      {request.state === "choose" &&
        (canChoose ? (
          <Choices
            request={request}
            focusFirst={focusVersions}
            onFocused={() => setFocusVersions(false)}
          />
        ) : (
          <AdminWait />
        ))}
      {request.state === "chosen" && <Picked request={request} />}
      {request.state === "ready" && <Added request={request} />}
      {request.state === "ready" && canChoose && request.coverOffer && (
        <CoverOffer
          request={request}
          offer={request.coverOffer}
          book={context.book}
          variant={context.variant}
          onDone={focusTitle}
        />
      )}
      {request.state === "on_its_way" ? (
        <Download request={request} actions={actions} />
      ) : (
        actions
      )}
      {request.state === "stuck" && (
        <Stuck
          canChoose={canChoose}
          retry={retry}
          busy={busy}
          cancelButton={
            mayCancel && (
              <CancelButton
                request={request}
                cancel={cancel}
                busy={busy}
                flush={!canChoose}
                cancelLabel={cancelLabel}
              />
            )
          }
        />
      )}
      {context.listings &&
        offersRequestAgain(
          request,
          viewer,
          context.listings.map((l) => l.request),
          now,
        ) && (
          <div className="rq-actions">
            <RequestAgain uuid={request.bookUuid} kind={request.kind} />
          </div>
        )}
    </section>
  );
}

/** What a lane needs to know about the rest of the book's requests. */
type LaneContext = {
  /** The book: its title names a Cancel on another reader's request, and its look stands in for its covers. */
  book: Book;
  /** The book's requests as listed, for who made each and whether Request again would only return one going; `undefined` until read. */
  listings: readonly RequestListing[] | undefined;
  variant: DossierVariant;
  /** The kind of a request just started from a not-requested lane; its lane takes focus when it mounts. */
  focusNew: { current: RequestKind | null };
};

const KINDS: readonly RequestKind[] = ["ebook", "audiobook"];

/** A format the book has neither in the library nor among its requests, with a button to request it. */
function UnrequestedLane({
  uuid,
  kind,
  variant,
  onStarted,
}: {
  uuid: BookUuid;
  kind: RequestKind;
  variant: DossierVariant;
  onStarted: () => void;
}) {
  const phone = useMediaQuery(PHONE_QUERY);
  const titleId = useId();
  // The page stays put while the lists are read again, then this lane gives way to the new request's.
  const start = useStartRequest(uuid, { stay: true, onStarted });
  const Heading = variant === "pane" ? "h3" : "h2";
  return (
    <section
      className="rq-panel rq-lane"
      aria-labelledby={titleId}
      data-testid={`request-unrequested-${kind}`}
    >
      <div className="rq-lane-head">
        <span className="rq-chip">{kindChip(kind)}</span>
        <Heading id={titleId} className="rq-lane-title">
          {kindLabel(kind)}
        </Heading>
        <p className="rq-requester">
          {phone ? "not requested" : "· not requested"}
        </p>
      </div>
      <div className="rq-actions">
        <Button
          size="sm"
          // aria-disabled, not disabled: a control that disables itself drops the keyboard's focus.
          aria-disabled={start.isPending}
          aria-busy={start.isPending}
          onClick={() => {
            if (!start.isPending) start.mutate(kind);
          }}
        >
          <BusyLabel
            busy={start.isPending}
            label={phone ? "Request" : `Request ${kind}`}
            busyLabel="Requesting…"
          />
        </Button>
      </div>
    </section>
  );
}

/** Another of the book's requests that is not cancelled, in a lane of its own. */
function OtherLane({ id, context }: { id: number; context: LaneContext }) {
  const request = useQuery(bookRequestQuery(id));
  if (request.data === undefined) {
    return request.isPending ? (
      <Loading kind="section" label="Reading this request…" />
    ) : null;
  }
  return <Lane request={request.data} context={context} main={false} />;
}

/** A book's requests: the book above, a lane for the request asked for and each other one not cancelled, and the book's history below. It is the Requests list's detail pane and, on a phone, the full-screen page; `focusTitle` moves focus to the book's title once it shows. */
export function RequestDossier({
  uuid,
  id,
  variant,
  focusTitle = false,
}: {
  uuid: BookUuid;
  id: number;
  variant: DossierVariant;
  focusTitle?: boolean;
}) {
  const book = useQuery(bookQuery(uuid));
  const request = useQuery(bookRequestQuery(id));
  const listed = useQuery(bookRequestsQuery(uuid));
  // shortcut: the merged list holds the newest 1000 wished books; a book past them reads as unwished.
  const wishlists = useQuery(wishlistBooksQuery("all"));
  const viewer = useCurrentUser();
  const { state } = useLocation();
  const titleRef = useRef<HTMLHeadingElement>(null);
  const focusNew = useRef<RequestKind | null>(null);
  const shown = book.data !== undefined && request.data !== undefined;
  useEffect(() => {
    if (focusTitle && shown) titleRef.current?.focus();
  }, [focusTitle, shown]);
  const back = `/books/${uuid}`;
  // A failed background poll keeps showing what was last read.
  if (book.data === undefined || request.data === undefined) {
    if (book.isPending || request.isPending) {
      return <Loading kind={variant === "page" ? "page" : "section"} />;
    }
    return (
      <PageError
        message={messageOf(book.error ?? request.error)}
        backTo={back}
        backLabel="Back to book"
      />
    );
  }
  if (book.data === null) return <PageNotFound subject="Book" />;
  const { title, authors, formats } = book.data;
  // Unknown until the wishlists answer: the clause stays out rather than claiming nobody.
  const wanted = wishlists.data?.find((w) => w.uuid === uuid)?.wantedBy;
  const wishers = wanted ? wishersLine(wanted, viewer.id) : null;
  const split = listed.data && splitBookRequests(listed.data, id);
  const context: LaneContext = {
    book: book.data,
    listings: listed.data,
    variant,
    focusNew,
  };
  const Title = variant === "page" ? "h1" : "h2";
  return (
    <div
      className="rq-page"
      data-variant={variant}
      data-testid={variant === "page" ? "request-page" : "requests-pane"}
    >
      {variant === "page" && <PageTitle page={`Request ${title}`} />}
      {fromWishlists(state) ? (
        <Link className="rq-back" to="/wishlists">
          ← Back to Wishlists
        </Link>
      ) : (
        variant === "page" && (
          <Link className="rq-back" to="/requests">
            ‹ Requests
          </Link>
        )
      )}
      <header className="rq-head">
        <div className="rq-cover">
          <Cover
            book={book.data}
            src={book.data.hasCover ? thumbUrl(uuid) : null}
          />
        </div>
        <div className="rq-head-text">
          <Title
            ref={titleRef}
            tabIndex={-1}
            className="rq-title"
            data-testid="request-title"
          >
            {title}
          </Title>
          {(authors.length > 0 || wishers) && (
            <p className="rq-author" data-testid="request-byline">
              {authors.length > 0 && <span>{authors.join(", ")}</span>}
              {authors.length > 0 && wishers && (
                <span className="rq-byline-sep"> · </span>
              )}
              {wishers && <span className="rq-wishers">{wishers}</span>}
            </p>
          )}
        </div>
        <Link className="rq-open" to={back}>
          Open book page
        </Link>
      </header>
      <Lane
        key={request.data.id}
        request={request.data}
        context={context}
        main
      />
      {split?.lanes.map((other) => (
        <OtherLane
          key={other.request.id}
          id={other.request.id}
          context={context}
        />
      ))}
      {listed.data &&
        viewer.canStartRequests &&
        KINDS.filter(
          (kind) =>
            !holds(kind, formats) &&
            // Any request for the kind, live or over, has its own lane or history row.
            ![request.data, ...listed.data.map((l) => l.request)].some(
              (r) => r.kind === kind,
            ),
        ).map((kind) => (
          <UnrequestedLane
            key={kind}
            uuid={uuid}
            kind={kind}
            variant={variant}
            onStarted={() => {
              focusNew.current = kind;
            }}
          />
        ))}
      <RequestHistory
        listed={listed}
        history={split?.history}
        variant={variant}
      />
    </div>
  );
}
