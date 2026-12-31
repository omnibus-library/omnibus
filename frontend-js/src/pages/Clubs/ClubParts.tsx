import type { ReactNode } from "react";
import {
  type BookDetail,
  isClubsDisabled,
  isOffline,
  thumbSrcSet,
  thumbUrl,
} from "../../api";
import { Button } from "../../components/Button/Button";
import { ConfirmModal } from "../../components/ConfirmModal/ConfirmModal";
import { Cover } from "../../components/Cover/Cover";
import { BookGlyph } from "../../components/Glyphs/Glyphs";
import { BusyLabel } from "../../components/Loading/Loading";
import { PageError } from "../../components/PageState/PageState";
import { NotFound } from "../NotFound/NotFound";

/** A club's picture: its current book's cover, or the neutral plate between books. */
export function ClubThumb({
  book,
  size = "sm",
  sizes,
}: {
  book: Pick<
    BookDetail,
    "uuid" | "title" | "authors" | "accent" | "hasCover"
  > | null;
  size?: "sm" | "md";
  /** The rendered width for srcset, when it differs from the size's default. */
  sizes?: string;
}) {
  if (!book) {
    return (
      <div className="club-thumb club-thumb-plate" aria-hidden="true">
        <BookGlyph size={size === "sm" ? 18 : 28} />
      </div>
    );
  }
  return (
    <div className="club-thumb">
      <Cover
        book={book}
        src={book.hasCover ? thumbUrl(book.uuid, size) : null}
        srcSet={book.hasCover ? thumbSrcSet(book.uuid) : undefined}
        sizes={sizes ?? (size === "sm" ? "80px" : "160px")}
      />
    </div>
  );
}

/** No connection: the club screens are online-only, so they say so and offer another try. */
export function ClubsOffline({ onRetry }: { onRetry: () => void }) {
  return (
    <div className="clubs-offline" data-testid="clubs-offline">
      <h1 className="clubs-offline-title">You’re offline</h1>
      <p>Clubs need a connection.</p>
      <Button onClick={onRetry}>Try again</Button>
    </div>
  );
}

/** A club read that failed: Not Found while clubs are off, the offline state without a connection, else the message. */
export function ClubsFailure({
  error,
  onRetry,
  backTo = "/",
  backLabel = "Back to library",
}: {
  error: Error;
  onRetry: () => void;
  backTo?: string;
  backLabel?: string;
}) {
  if (isClubsDisabled(error)) return <NotFound />;
  if (isOffline(error)) return <ClubsOffline onRetry={onRetry} />;
  return (
    <PageError
      message={`Couldn’t load clubs: ${error.message}`}
      backTo={backTo}
      backLabel={backLabel}
    />
  );
}

type ClubDialogProps = {
  testId: string;
  title: string;
  busy: boolean;
  onClose: () => void;
  /** A refusal from the server, shown above the buttons. */
  error?: string | null;
  submit: {
    label: string;
    busyLabel: string;
    disabled?: boolean;
    danger?: boolean;
    onClick: () => void;
  };
  /** Wider, for a dialog that lists books or readers. */
  wide?: boolean;
  children?: ReactNode;
};

/** The club screens' dialog: a title, its body, a refusal, then Cancel and the one action. */
export function ClubDialog({
  testId,
  title,
  busy,
  onClose,
  error,
  submit,
  wide = false,
  children,
}: ClubDialogProps) {
  return (
    <ConfirmModal
      testId={testId}
      ariaLabel={title}
      dialogClass={
        wide ? "mg-modal club-dialog is-wide" : "mg-modal club-dialog"
      }
      busy={busy}
      onDismiss={onClose}
      focusOnOpen
    >
      <form
        className="club-dialog-body"
        onSubmit={(event) => {
          event.preventDefault();
          if (!busy && !submit.disabled) submit.onClick();
        }}
      >
        <h2 className="club-dialog-title">{title}</h2>
        {children}
        {error && (
          <p role="alert" className="club-dialog-error">
            {error}
          </p>
        )}
        <div className="club-dialog-actions">
          <Button variant="ghost" disabled={busy} onClick={onClose}>
            Cancel
          </Button>
          <Button
            type="submit"
            variant={submit.danger ? "danger" : "primary"}
            disabled={busy || submit.disabled}
            aria-busy={busy}
            data-testid={`${testId}-confirm`}
          >
            <BusyLabel
              busy={busy}
              label={submit.label}
              busyLabel={submit.busyLabel}
            />
          </Button>
        </div>
      </form>
    </ConfirmModal>
  );
}

/** A dialog with only a list to pick from and a Close, such as Invite a reader. */
export function ClubPickerDialog({
  testId,
  title,
  onClose,
  children,
}: {
  testId: string;
  title: string;
  onClose: () => void;
  children: ReactNode;
}) {
  return (
    <ConfirmModal
      testId={testId}
      ariaLabel={title}
      dialogClass="mg-modal club-dialog is-wide"
      busy={false}
      onDismiss={onClose}
      focusOnOpen
    >
      <div className="club-dialog-body">
        <div className="club-dialog-head">
          <h2 className="club-dialog-title">{title}</h2>
          <Button variant="ghost" size="sm" onClick={onClose}>
            Close
          </Button>
        </div>
        {children}
      </div>
    </ConfirmModal>
  );
}
