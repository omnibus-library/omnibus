import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import {
  type BookUuid,
  type ReviewLink,
  shareReview,
  stopSharingReview,
} from "../../api";
import { Button, ButtonLink } from "../../components/Button/Button";
import { ConfirmModal } from "../../components/ConfirmModal/ConfirmModal";
import { CopyGlyph } from "../../components/Glyphs/Glyphs";
import { BusyLabel, Loading } from "../../components/Loading/Loading";
import { useCurrentUser } from "../../session";
import { GENERAL_HREF, SHARING_HREF } from "../../settingsIndex";
import { reviewShareQuery } from "./queries";

const TITLE_ID = "bd-share-title";

const message = (e: unknown) => (e instanceof Error ? e.message : String(e));

/** Copies the link, saying so on the button for a moment; a refusal says that instead. */
function CopyLink({ url }: { url: string }) {
  const [label, setLabel] = useState("Copy link");
  // One timer: a second press restarts the wait, and closing the dialog ends it.
  const reset = useRef<ReturnType<typeof setTimeout>>(undefined);
  useEffect(() => () => clearTimeout(reset.current), []);
  const copy = async () => {
    setLabel(
      await navigator.clipboard.writeText(url).then(
        () => "Copied",
        () => "Couldn’t copy",
      ),
    );
    clearTimeout(reset.current);
    reset.current = setTimeout(() => setLabel("Copy link"), 1500);
  };
  return (
    <Button variant="primary" data-testid="review-share-copy" onClick={copy}>
      <CopyGlyph />
      {label}
    </Button>
  );
}

/** The link, the ways to send it, and Stop sharing. */
function SharedLink({
  url,
  title,
  stopping,
  onStop,
}: {
  url: string;
  title: string;
  stopping: boolean;
  onStop: () => void;
}) {
  // Not every browser has a share sheet; where one does, the link goes through it.
  const canShare = typeof navigator.share === "function";
  return (
    <>
      <p className="del-copy">
        Anyone with this link can read your stars and review, with your name and
        the book. Your private notes stay private.
      </p>
      <div className="bd-share-link">
        <label className="mono bd-share-link-k" htmlFor="bd-share-url">
          Link
        </label>
        <input
          id="bd-share-url"
          data-testid="review-share-url"
          type="url"
          readOnly
          value={url}
          onFocus={(e) => e.currentTarget.select()}
        />
      </div>
      <div className="del-actions bd-share-actions">
        <Button
          variant="danger"
          data-testid="review-share-stop"
          disabled={stopping}
          aria-busy={stopping}
          onClick={onStop}
        >
          <BusyLabel
            busy={stopping}
            label="Stop sharing"
            busyLabel="Stopping…"
          />
        </Button>
        <span className="bd-share-spacer" />
        {canShare && (
          <Button
            data-testid="review-share-sheet"
            onClick={() =>
              // A dismissed sheet rejects; that is the reader's choice, not a failure.
              navigator
                .share({ url, title: `My review of ${title}` })
                .catch(() => {})
            }
          >
            Share…
          </Button>
        )}
        <CopyLink url={url} />
      </div>
    </>
  );
}

// What stands between this server and a review link, and where an admin lifts it.
const BLOCKS = {
  disabled: {
    why: "Review links are turned off on this server.",
    admin: "Turn them on in Administration › Sharing.",
    reader: "An admin can turn them on in Administration › Sharing.",
    to: SHARING_HREF,
    action: "Open Sharing settings",
  },
  no_public_url: {
    why: "Review links are built on this server’s public address, and it doesn’t have one yet.",
    admin: "Set it in Administration › General.",
    reader: "An admin sets it in Administration › General.",
    to: GENERAL_HREF,
    action: "Set the public URL",
  },
} as const;

/** Why there is no link to make here, and for an admin, where to fix that. */
function Unavailable({ blockedBy }: { blockedBy: ReviewLink["blockedBy"] }) {
  const { isAdmin } = useCurrentUser();
  const block = BLOCKS[blockedBy ?? "disabled"];
  return (
    <>
      <p className="del-copy" data-testid="review-share-unavailable">
        {block.why} {isAdmin ? block.admin : block.reader}
      </p>
      {isAdmin && (
        <div className="del-actions">
          <ButtonLink
            to={block.to}
            variant="primary"
            data-testid="review-share-settings"
          >
            {block.action}
          </ButtonLink>
        </div>
      )}
    </>
  );
}

/**
 * The Share dialog of your review: it makes a link anyone can open to read your stars and
 * text, shows the link with Copy and the share sheet, and stops it. Where the server isn't
 * handing links out it says which setting is missing, and points an admin at it.
 */
export function ShareReviewDialog({
  uuid,
  title,
  spoiler,
  onClose,
}: {
  uuid: BookUuid;
  /** The book's title, for the share sheet. */
  title: string;
  /** Whether your review is marked as giving away the story. */
  spoiler: boolean;
  onClose: () => void;
}) {
  const client = useQueryClient();
  const query = reviewShareQuery(uuid);
  const share = useQuery(query);
  const [stopped, setStopped] = useState(false);
  const store = (link: ReviewLink) => client.setQueryData(query.queryKey, link);
  const create = useMutation({
    mutationFn: () => shareReview(uuid),
    onSuccess: (link) => {
      setStopped(false);
      store(link);
    },
  });
  const stop = useMutation({
    mutationFn: () => stopSharingReview(uuid),
    onSuccess: () => {
      setStopped(true);
      if (share.data) store({ ...share.data, url: null });
    },
  });
  const busy = create.isPending || stop.isPending;
  const failed = create.error ?? stop.error;
  const data = share.data;
  return (
    <ConfirmModal
      testId="review-share-modal"
      labelledBy={TITLE_ID}
      dialogClass="mg-modal confirm-modal bd-share-modal"
      busy={busy}
      onDismiss={onClose}
      focusOnOpen
    >
      <div className="del-body">
        <h3 className="del-title" id={TITLE_ID}>
          Share your review
        </h3>
        {data === undefined ? (
          share.isError ? (
            <>
              <p className="del-copy" role="alert">
                Couldn’t check whether your review can be shared.
              </p>
              <div className="del-actions">
                <Button
                  data-testid="review-share-retry"
                  onClick={() => share.refetch()}
                >
                  Try again
                </Button>
              </div>
            </>
          ) : (
            <Loading
              kind="section"
              className="start"
              testId="review-share-loading"
              label="Checking your review’s link"
            />
          )
        ) : !data.available ? (
          <Unavailable blockedBy={data.blockedBy} />
        ) : data.url ? (
          <SharedLink
            url={data.url}
            title={title}
            stopping={stop.isPending}
            onStop={() => stop.mutate()}
          />
        ) : (
          <>
            {stopped && (
              <p
                className="del-copy bd-share-stopped"
                role="status"
                data-testid="review-share-stopped"
              >
                Sharing stopped. The old link no longer opens your review.
              </p>
            )}
            <p className="del-copy">
              Make a link anyone can open, without an account, to read your
              stars and review, with your name and the book’s title and cover.
              Your private notes stay private.
            </p>
            {spoiler && (
              <p className="del-copy">
                Your review is marked as giving away the story, so the page
                keeps it hidden until the reader chooses to see it.
              </p>
            )}
            <div className="del-actions">
              <Button variant="ghost" onClick={onClose}>
                Cancel
              </Button>
              <Button
                variant="primary"
                data-testid="review-share-create"
                disabled={create.isPending}
                aria-busy={create.isPending}
                onClick={() => create.mutate()}
              >
                <BusyLabel
                  busy={create.isPending}
                  label="Create link"
                  busyLabel="Creating…"
                />
              </Button>
            </div>
          </>
        )}
        {failed && (
          <p
            className="mono bd-journal-error"
            role="alert"
            data-testid="review-share-error"
          >
            {message(failed)}
          </p>
        )}
      </div>
    </ConfirmModal>
  );
}
