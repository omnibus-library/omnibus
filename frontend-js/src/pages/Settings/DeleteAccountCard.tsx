import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";
import { ApiError, deleteAccount } from "../../api";
import { Button } from "../../components/Button/Button";
import {
  ConfirmBody,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import { Field } from "../../components/Field/Field";
import { forgetAccountData } from "../../localData";
import { endSession, useCurrentUser } from "../../session";
import { type DeleteRefusal, deleteRefusal } from "./deleteAccount";

const TITLE = "Delete your account on this library?";
const PASSWORD_ID = "delete-account-password";

const REMOVED = [
  "Reading progress, stats and goals",
  "Highlights and notes, including ones shared with clubs",
  "Journal and reviews, and their share links",
  "Shelves and wishlist",
  "Book requests",
  "Club memberships; clubs you own pass to the next member",
];

const STAYS = [
  "Books in the library",
  "Metadata edits and merges you made",
  "Books you suggested to clubs",
];

function Consequences({ label, items }: { label: string; items: string[] }) {
  return (
    <div>
      <span className="label del-section-label">{label}</span>
      <ul className="delete-account-list">
        {items.map((item) => (
          <li key={item}>{item}</li>
        ))}
      </ul>
    </div>
  );
}

// A refusal about the account rather than the password sits under the field, not on it.
function Refusal({ refusal }: { refusal: DeleteRefusal }) {
  return (
    <div role="alert">
      <div className="auth-field-msg auth-field-msg-err">{refusal.message}</div>
      {refusal.hint && (
        <div className="auth-field-msg delete-account-hint">{refusal.hint}</div>
      )}
    </div>
  );
}

function DeleteAccountDialog({ onClose }: { onClose: () => void }) {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const { id: userId } = useCurrentUser();
  const [password, setPassword] = useState("");
  const [refusal, setRefusal] = useState<DeleteRefusal | null>(null);
  const remove = useMutation({
    mutationFn: () => deleteAccount(password),
    onMutate: () => setRefusal(null),
    onSuccess: () => {
      forgetAccountData(userId);
      endSession(queryClient, navigate, "/login?deleted=1");
    },
    onError: (error) => {
      // A 401 means the session is already gone (expired or ended elsewhere): the ordinary sign-out, nothing local to clear.
      if (error instanceof ApiError && error.status === 401) {
        return endSession(queryClient, navigate);
      }
      const next = deleteRefusal(error);
      setRefusal(next);
      if (next.clearPassword) setPassword("");
      if (next.field) document.getElementById(PASSWORD_ID)?.focus();
    },
  });
  const canDelete = password !== "" && !remove.isPending;
  const submit = () => {
    if (canDelete) remove.mutate();
  };

  return (
    <ConfirmModal
      testId="delete-account-dialog"
      ariaLabel={TITLE}
      dialogClass="mg-modal del-modal delete-account-modal"
      busy={remove.isPending}
      focusOnOpen
      onDismiss={onClose}
    >
      <ConfirmBody
        title={TITLE}
        body="Your account and everything personal to it are deleted right away, and you’re signed out everywhere. This cannot be undone."
        note={
          <>
            <div className="delete-account-lists">
              <Consequences label="Removed" items={REMOVED} />
              <Consequences label="Stays" items={STAYS} />
            </div>
            <form
              onSubmit={(event) => {
                event.preventDefault();
                submit();
              }}
            >
              <Field
                id={PASSWORD_ID}
                label="Password"
                type="password"
                autoComplete="current-password"
                value={password}
                error={refusal?.field ? refusal.message : undefined}
                onChange={(value) => {
                  setPassword(value);
                  if (refusal?.field) setRefusal(null);
                }}
              />
              {refusal && !refusal.field && <Refusal refusal={refusal} />}
            </form>
          </>
        }
        actions={[
          {
            testId: "delete-account-cancel",
            label: "Cancel",
            tone: "ghost",
            disabled: remove.isPending,
            onClick: onClose,
          },
          {
            testId: "delete-account-confirm",
            label: "Delete account",
            busyLabel: "Deleting…",
            busy: remove.isPending,
            tone: "danger",
            disabled: !canDelete,
            onClick: submit,
          },
        ]}
      />
    </ConfirmModal>
  );
}

/** Deletes the signed-in account for good, after a dialog that names what goes and what stays and asks for the password. */
export function DeleteAccountCard() {
  const [open, setOpen] = useState(false);
  return (
    <>
      <section
        className="card delete-account-card"
        data-testid="account-delete-card"
      >
        <h3>Delete account</h3>
        <p className="subtitle">
          Permanently delete your account on this library, with your reading
          history, notes, reviews and shelves. This cannot be undone.
        </p>
        <Button
          variant="danger"
          data-testid="delete-account-open"
          onClick={() => setOpen(true)}
        >
          Delete account…
        </Button>
      </section>
      {/* Beside the card, not in it: a settings card restyles every heading inside it. */}
      {open && <DeleteAccountDialog onClose={() => setOpen(false)} />}
    </>
  );
}
