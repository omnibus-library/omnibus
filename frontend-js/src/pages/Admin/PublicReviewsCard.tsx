import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useId, useState } from "react";
import { Link } from "react-router";
import {
  replaceQueryData,
  reviewLinksQuery,
  type SharedReview,
  setReviewLinksEnabled,
  sharedReviewsQuery,
  stopSharedReview,
} from "../../api";
import { Button } from "../../components/Button/Button";
import { ConfirmDialog } from "../../components/ConfirmModal/ConfirmModal";
import { BusyLabel, RowSkeletons } from "../../components/Loading/Loading";
import {
  External,
  type Status,
  StatusLine,
} from "../../components/SettingsShell/SettingsShell";
import { ago, formatStarted, nowSecs } from "../../format";
import { PublicUrlNote } from "./PublicUrlNote";
import "./Admin.css";

const SWITCH_NOTES = {
  unknown: "Checking whether review links are on…",
  on: "Readers can make a link to their own review, and the links listed below open.",
  off: "No review link opens, and readers can’t make one. Links made earlier are kept, and open again if this is turned back on.",
};

const titleOf = (shared: SharedReview) => shared.bookTitle ?? "Untitled";

/** Whose review of what, as a sentence names it. */
const describe = (shared: SharedReview) =>
  `${shared.reader.name}’s review of ${titleOf(shared)}`;

/** The switch that lets readers share reviews by link at all. */
function LinksSwitch() {
  const queryClient = useQueryClient();
  const current = useQuery(reviewLinksQuery);
  const confirmed = current.data?.enabled ?? null;
  const toggle = useMutation({
    mutationFn: setReviewLinksEnabled,
    onSuccess: async (_, enabled) => {
      await replaceQueryData(queryClient, reviewLinksQuery.queryKey, {
        enabled,
      });
      // Each row's address shows only while its link would open.
      void queryClient.invalidateQueries({
        queryKey: sharedReviewsQuery.queryKey,
      });
    },
  });
  // While a save is out the switch shows what it asked for; the line under it waits for the server.
  const shown = toggle.isPending ? toggle.variables : confirmed;
  const pending = confirmed === null && !current.isError;
  const error = toggle.error ?? (confirmed === null ? current.error : null);
  const note =
    confirmed === null
      ? SWITCH_NOTES.unknown
      : confirmed
        ? SWITCH_NOTES.on
        : SWITCH_NOTES.off;
  return (
    <>
      <div className="setting-row">
        <div className="setting-row-text">
          <label className="setting-row-label" htmlFor="review-links-toggle">
            Allow review links
          </label>
          <p
            className={
              pending ? "setting-row-desc ld-sheen" : "setting-row-desc"
            }
            id="review-links-toggle-desc"
            data-testid="review-links-note"
          >
            {note}
          </p>
        </div>
        <div className="setting-row-control">
          <span className="settings-switch">
            <input
              type="checkbox"
              role="switch"
              id="review-links-toggle"
              aria-describedby="review-links-toggle-desc"
              aria-checked={shown ?? undefined}
              // While unknown, the knob waits at centre rather than claim either answer.
              className={pending ? "ld-unknown" : undefined}
              data-testid="review-links-toggle"
              checked={shown === true}
              disabled={confirmed === null || toggle.isPending}
              onChange={(e) => toggle.mutate(e.target.checked)}
            />
          </span>
        </div>
      </div>
      {error && (
        <p
          role="alert"
          className="settings-status error"
          data-testid="review-links-error"
        >
          {error.message}
        </p>
      )}
      {current.isError && confirmed === null && (
        <Button
          variant="ghost"
          size="sm"
          data-testid="review-links-retry"
          onClick={() => current.refetch()}
        >
          Retry
        </Button>
      )}
    </>
  );
}

/** One shared review: the book and who reviewed it, its link, when it was made, and Stop sharing. */
function SharedRow({
  shared,
  busy,
  onStop,
}: {
  shared: SharedReview;
  busy: boolean;
  onStop: () => void;
}) {
  const nameId = useId();
  return (
    <li
      className="shared-row"
      aria-labelledby={nameId}
      data-testid="shared-review-row"
    >
      <div className="shared-row-text">
        <p className="shared-row-name" id={nameId}>
          {/* The spaces sit outside the span, so the row's name keeps them. */}
          <Link to={`/books/${shared.bookUuid}`}>{titleOf(shared)}</Link>{" "}
          <span className="shared-row-by">reviewed by</span>{" "}
          {shared.reader.name}
        </p>
        {shared.url ? (
          <p className="shared-row-link" translate="no">
            <External href={shared.url}>{shared.url}</External>
          </p>
        ) : (
          <p className="shared-row-link is-closed">
            Its link opens once review links are on and a public server URL is
            set.
          </p>
        )}
        <p className="shared-row-when">
          Shared{" "}
          <time
            dateTime={new Date(shared.sharedAt * 1000).toISOString()}
            title={formatStarted(shared.sharedAt)}
          >
            {ago(nowSecs(), shared.sharedAt)}
          </time>
        </p>
      </div>
      <Button
        variant="danger"
        size="sm"
        disabled={busy}
        aria-label={`Stop sharing ${describe(shared)}`}
        onClick={onStop}
      >
        Stop sharing
      </Button>
    </li>
  );
}

/** Every review readers have shared by link, each with a stop. */
function SharedReviews() {
  const queryClient = useQueryClient();
  const list = useQuery(sharedReviewsQuery);
  const [stopping, setStopping] = useState<SharedReview | null>(null);
  const [status, setStatus] = useState<Status | null>(null);
  const { queryKey } = sharedReviewsQuery;
  const stop = useMutation({
    mutationFn: (shared: SharedReview) => stopSharedReview(shared.reviewId),
    onMutate: () => setStatus(null),
    onSuccess: async (_, shared) => {
      await queryClient.cancelQueries({ queryKey });
      queryClient.setQueryData<SharedReview[]>(queryKey, (was) =>
        was?.filter((s) => s.reviewId !== shared.reviewId),
      );
      void queryClient.invalidateQueries({ queryKey });
      setStopping(null);
      setStatus({
        message: `Stopped sharing ${describe(shared)}.`,
        error: false,
      });
    },
  });
  const shared = list.data;
  const loadError = shared === undefined ? list.error : null;
  return (
    <>
      <h4 className="shared-head">
        Shared reviews{" "}
        {shared && shared.length > 0 && (
          <span className="shared-count" data-testid="shared-reviews-count">
            {shared.length}
          </span>
        )}
      </h4>
      {list.isPending && (
        <div
          role="status"
          aria-live="polite"
          data-testid="shared-reviews-loading"
        >
          <span className="ld-sr">Finding the shared reviews</span>
          <RowSkeletons count={2} avatar={false} />
        </div>
      )}
      {loadError && (
        <div className="notify-load-error">
          <p
            role="alert"
            className="settings-status error"
            data-testid="shared-reviews-load-error"
          >
            Couldn’t read the shared reviews: {loadError.message}
          </p>
          <Button
            variant="ghost"
            disabled={list.isFetching}
            aria-busy={list.isFetching}
            data-testid="shared-reviews-retry"
            onClick={() => void list.refetch()}
          >
            <BusyLabel
              busy={list.isFetching}
              label="Try again"
              busyLabel="Reading…"
            />
          </Button>
        </div>
      )}
      {shared?.length === 0 && (
        <p className="settings-hint" data-testid="shared-reviews-empty">
          No reviews are shared. When a reader shares one, it is listed here.
        </p>
      )}
      {shared && shared.length > 0 && (
        <ul
          className="shared-list"
          aria-label="Shared reviews"
          data-testid="shared-reviews-list"
        >
          {shared.map((s) => (
            <SharedRow
              key={s.reviewId}
              shared={s}
              busy={stop.isPending}
              onStop={() => {
                stop.reset();
                setStopping(s);
              }}
            />
          ))}
        </ul>
      )}
      <StatusLine testId="shared-reviews-status" status={status} />
      {stopping && (
        <ConfirmDialog
          testId="shared-review-stop-dialog"
          title={`Stop sharing ${describe(stopping)}?`}
          body={`The link stops working for good. ${stopping.reader.name} can share the review again, which makes a new link.`}
          action="Stop sharing"
          busyLabel="Stopping…"
          busy={stop.isPending}
          note={
            stop.isError && (
              <p
                className="settings-status error"
                role="alert"
                data-testid="shared-review-stop-error"
              >
                Couldn’t stop sharing it: {stop.error.message}
              </p>
            )
          }
          onCancel={() => setStopping(null)}
          onConfirm={() => stop.mutate(stopping)}
        />
      )}
    </>
  );
}

/** Public reviews: the switch that allows review links, the address they are built on, and every review shared so far. */
export function PublicReviewsCard() {
  return (
    <section className="card" data-testid="public-reviews-card">
      <h3>Public reviews</h3>
      <p className="subtitle">
        A reader can share their own review by link. Anyone holding the link can
        read that review’s stars and text, with the reader’s name and the book,
        without an account. Private notes are never shown.
      </p>
      <LinksSwitch />
      <PublicUrlNote
        testId="review-links-url"
        using="Review links are built on"
        without="Review links can’t be made or opened until it is."
      />
      <SharedReviews />
    </section>
  );
}
