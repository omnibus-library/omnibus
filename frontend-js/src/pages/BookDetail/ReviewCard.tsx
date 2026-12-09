import { useQuery, useQueryClient } from "@tanstack/react-query";
import { type Ref, useEffect, useRef, useState } from "react";
import type { BookUuid, MyReview } from "../../api";
import { classes } from "../../classes";
import {
  ConfirmBody,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import {
  LinkGlyph,
  PencilGlyph,
  TrashGlyph,
} from "../../components/Glyphs/Glyphs";
import { nowSecs } from "../../format";
import { useCurrentUser } from "../../session";
import { reviewShareQuery } from "./queries";
import { RenderedMarkdown } from "./RenderedMarkdown";
import { ReviewComposer } from "./ReviewComposer";
import { starsMeta } from "./rating";
import { ShareReviewDialog } from "./ShareReviewDialog";
import { StarPicker } from "./StarPicker";
import { useClampOverflow } from "./useClampOverflow";
import type { MyRating } from "./useMyRating";

type Writes = MyRating["save"];

const TITLE_ID = "bp-my-review-title";

/** Your rendered text, then your private notes, marked as private; the spoiler flag is set in the composer, so read mode carries no marker of it. */
function MyReviewWriting({
  mine,
  textRef,
}: {
  mine: MyReview;
  /** Your text's element, which a phone clamps and measures. */
  textRef: Ref<HTMLDivElement>;
}) {
  return (
    <>
      {mine.bodyMd !== null && (
        <RenderedMarkdown
          html={mine.bodyHtml}
          md={mine.bodyMd}
          className="bd-review-text"
          testId="my-review-text"
          ref={textRef}
        />
      )}
      {mine.notesMd !== null && (
        <div className="bd-review-notes" data-testid="my-review-notes">
          <div className="mono bd-review-notes-k">
            <span aria-hidden="true">🔒 </span>
            Private notes · only you can see these
          </div>
          <RenderedMarkdown html={mine.notesHtml} md={mine.notesMd} />
        </div>
      )}
    </>
  );
}

/** The trash can's confirm modal: the delete lands only on success, and a refusal keeps the modal open with the reason. */
function DeleteReviewModal({
  save,
  onDeleted,
  onClose,
}: {
  save: Writes;
  /** Called once the server has taken the delete, before the modal closes. */
  onDeleted: () => void;
  onClose: () => void;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const remove = async () => {
    // A double-click can land before the disabled state re-renders.
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      await save.mutateAsync("delete");
      onDeleted();
      onClose();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <ConfirmModal
      testId="review-delete-modal"
      ariaLabel="Delete your review?"
      dialogClass="mg-modal confirm-modal"
      busy={busy}
      onDismiss={onClose}
      focusOnOpen
    >
      <ConfirmBody
        title="Delete your review?"
        body="This removes your stars, your review and your private notes for good. This can’t be undone."
        note={
          error && (
            <p
              className="mono bd-journal-error"
              role="alert"
              data-testid="review-delete-error"
            >
              {error}
            </p>
          )
        }
        actions={[
          {
            testId: "review-delete-cancel",
            label: "Cancel",
            tone: "ghost",
            disabled: busy,
            onClick: onClose,
          },
          {
            testId: "review-delete-confirm",
            label: "Delete",
            busyLabel: "Deleting…",
            busy,
            tone: "danger",
            disabled: busy,
            onClick: remove,
          },
        ]}
      />
    </ConfirmModal>
  );
}

/** Your review, always first: its heading row carries the link (share), the pencil (write or edit) and the trash can (delete); the card starts with the one-tap stars, then your text and private notes. */
export function ReviewCard({
  uuid,
  title,
  mine,
  rating,
}: {
  uuid: BookUuid;
  /** The book's title, for the share sheet. */
  title: string;
  mine: MyReview | null;
  /** The page's one queue of writes to your review, shared with the hero's stars. */
  rating: MyRating;
}) {
  const { save, pick, starsFailed, forgetTap } = rating;
  const [composing, setComposing] = useState(false);
  // The pencil and the prompt unmount while the editor is open, so the editor's own close can't
  // hand focus back to them; the card does, once they are mounted again.
  const pencil = useRef<HTMLButtonElement>(null);
  const prompt = useRef<HTMLButtonElement>(null);
  const openedFromPrompt = useRef(false);
  const refocusPencil = useRef(false);
  const openComposer = (fromPrompt: boolean) => {
    openedFromPrompt.current = fromPrompt;
    setComposing(true);
  };
  const closeComposer = () => {
    refocusPencil.current = true;
    setComposing(false);
  };
  // Opened in place, so the field takes focus, as a dialog's would.
  const composer = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (composing)
      composer.current?.querySelector<HTMLElement>('[role="textbox"]')?.focus();
  }, [composing]);
  useEffect(() => {
    if (composing || !refocusPencil.current) return;
    refocusPencil.current = false;
    // The prompt is gone once something is written, and the pencil is there to land on.
    ((openedFromPrompt.current && prompt.current) || pencil.current)?.focus();
  }, [composing]);
  const [confirming, setConfirming] = useState(false);
  // A refused rating takes the review back away, and the confirm with it. Its opener went too, so focus moves once the dialog has unmounted.
  const refocusAfterConfirm = useRef(false);
  useEffect(() => {
    if (mine || !confirming) return;
    refocusAfterConfirm.current = true;
    setConfirming(false);
  }, [mine, confirming]);
  useEffect(() => {
    if (confirming || !refocusAfterConfirm.current) return;
    refocusAfterConfirm.current = false;
    (
      pencil.current ??
      composer.current?.querySelector<HTMLElement>('[role="textbox"]')
    )?.focus();
  }, [confirming]);
  const [sharing, setSharing] = useState(false);
  // A link shows the stars and the text, so notes alone have nothing to share.
  const shareable =
    mine != null && (mine.stars !== null || mine.bodyMd !== null);
  const client = useQueryClient();
  const shareQuery = reviewShareQuery(uuid);
  const share = useQuery({ ...shareQuery, enabled: shareable });
  // A review that stops being shareable has lost its link on the server too,
  // so the cached one goes: the next shareable review reads its own afresh.
  const shareKey = shareQuery.queryKey;
  useEffect(() => {
    if (!shareable) client.removeQueries({ queryKey: shareKey });
  }, [shareable, client, shareKey]);
  // A reader gets the tool only where a link can be made. An admin keeps it
  // either way, since its dialog names the setting that is missing.
  const { isAdmin } = useCurrentUser();
  const offersShare = shareable && (isAdmin || share.data?.available === true);
  const hasWriting = mine?.bodyMd != null || mine?.notesMd != null;
  const writeLabel = hasWriting ? "Edit review" : "Write review";
  // On a phone your text is clamped to five lines and the notes wait behind "Read your review".
  const [expanded, setExpanded] = useState(false);
  const text = useRef<HTMLDivElement>(null);
  const overflowing = useClampOverflow(
    text,
    !expanded && !composing,
    mine?.bodyHtml ?? mine?.bodyMd,
  );
  // A review written after this one is gone starts folded again.
  useEffect(() => {
    if (!hasWriting) setExpanded(false);
  }, [hasWriting]);
  const hasNotes = mine?.notesMd != null;
  const canToggle = hasWriting && (overflowing || expanded || hasNotes);
  return (
    <section data-testid="my-review" aria-labelledby={TITLE_ID}>
      <div className="bp-section-head">
        <h2 id={TITLE_ID}>Your review</h2>
        <div className="bd-review-tools">
          {/* The saved review is what a link shows, so not while a draft is open over it. */}
          {offersShare && !composing && (
            <button
              type="button"
              className="bd-review-tool"
              data-testid="review-share"
              aria-label="Share review"
              title="Share review"
              onClick={() => setSharing(true)}
            >
              <LinkGlyph />
            </button>
          )}
          {/* An open editor already is what the pencil would open. */}
          {!composing && (
            <button
              type="button"
              ref={pencil}
              className="bd-review-tool"
              data-testid="review-write"
              aria-label={writeLabel}
              title={writeLabel}
              onClick={() => openComposer(false)}
            >
              <PencilGlyph />
            </button>
          )}
          {mine && (
            <button
              type="button"
              className="bd-review-tool bd-review-tool-danger"
              data-testid="review-delete"
              aria-label="Delete review"
              title="Delete review"
              onClick={() => setConfirming(true)}
            >
              <TrashGlyph />
            </button>
          )}
        </div>
      </div>
      <div
        className={classes(
          "bp-panel bd-review-mine",
          !expanded && "is-compact",
        )}
      >
        <div className="bd-review-starsline">
          <StarPicker
            stars={mine?.stars ?? null}
            onPick={pick}
            note={starsMeta(nowSecs(), starsFailed, mine)}
          />
          {!hasWriting && !composing && (
            <button
              type="button"
              ref={prompt}
              className="bp-link-row"
              data-testid="review-write-prompt"
              onClick={() => openComposer(true)}
            >
              <PencilGlyph />
              Write a review
            </button>
          )}
        </div>
        {composing ? (
          // Inline, so a click elsewhere on the page never throws away the draft.
          <div ref={composer}>
            <ReviewComposer
              uuid={uuid}
              mine={mine}
              onSave={(change) => save.mutateAsync(change)}
              onClose={closeComposer}
            />
          </div>
        ) : (
          <div className="bd-review-mine-body">
            {mine && <MyReviewWriting mine={mine} textRef={text} />}
            {mine?.bodyMd == null && hasNotes && !expanded && (
              <p className="mono bd-review-notes-only">
                Only private notes so far
              </p>
            )}
            {canToggle && (
              <button
                type="button"
                className="bp-link-row bd-review-more"
                data-testid="review-read-full"
                aria-expanded={expanded}
                onClick={() => setExpanded(!expanded)}
              >
                {expanded ? "Show less" : "Read your review"}
              </button>
            )}
          </div>
        )}
      </div>
      {sharing && mine && (
        <ShareReviewDialog
          uuid={uuid}
          title={title}
          spoiler={mine.spoiler}
          onClose={() => setSharing(false)}
        />
      )}
      {confirming && (
        <DeleteReviewModal
          save={save}
          onDeleted={forgetTap}
          onClose={() => setConfirming(false)}
        />
      )}
    </section>
  );
}
