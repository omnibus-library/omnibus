import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import {
  type AudienceChoice,
  type BookDetail,
  type BookUuid,
  deleteHighlight,
  type Highlight,
  type HighlightColor,
  recolorHighlight,
  sameAudience,
  setHighlightAudience,
} from "../../api";
import { AudienceList } from "../../components/Audience/AudiencePicker";
import {
  audienceOptions,
  useBookClubs,
} from "../../components/Audience/audience";
import { Button, ButtonLink } from "../../components/Button/Button";
import { ColorChips } from "../../components/ColorChips/ColorChips";
import {
  ConfirmDialog,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import { CopyButton } from "../../components/CopyButton/CopyButton";
import {
  MoreGlyph,
  NoteGlyph,
  SparkleGlyph,
} from "../../components/Glyphs/Glyphs";
import { MoreMenu } from "../../components/MoreMenu/MoreMenu";
import { QuoteCard } from "../../components/QuoteCard/QuoteCard";
import { Sheet } from "../../components/Sheet/Sheet";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { nowSecs } from "../../format";
import { useMediaQuery } from "../../useMediaQuery";
import { readerDeepLink } from "../BookDetail/highlightAnchors";
import { highlightsQuery } from "../BookDetail/queries";
import { RenderedMarkdown } from "../BookDetail/RenderedMarkdown";
import { dayLabel } from "./clubView";
import type { ClubNote } from "./notesView";

/** A touch screen, where the card's actions open in a sheet from its ⋯ instead of showing on hover. */
export const COARSE_POINTER = "(pointer: coarse)";

/** Your own note's writes: recolour, delete and who can see it, each landing in your highlights once the server has it. */
function useOwnNoteWrites(note: ClubNote, uuid: BookUuid) {
  const client = useQueryClient();
  const { queryKey } = highlightsQuery(uuid);
  const patch = (change: (list: Highlight[]) => Highlight[]) =>
    client.setQueryData<Highlight[]>(queryKey, (old) => old && change(old));
  const recolour = useMutation({
    mutationFn: (color: HighlightColor) => recolorHighlight(note.id, color),
    onSuccess: (_done, color) =>
      patch((list) =>
        list.map((h) => (h.id === note.id ? { ...h, color } : h)),
      ),
  });
  const audience = useMutation({
    mutationFn: (choice: AudienceChoice) =>
      setHighlightAudience(note.id, choice),
    onSuccess: () =>
      Promise.all([
        client.invalidateQueries({ queryKey }),
        client.invalidateQueries({ queryKey: ["clubs"] }),
      ]),
  });
  return { recolour, audience };
}

/** The audiences your note can have: the clubs reading the book, plus the one it is shared with if that one isn't. */
function useAudiences(note: ClubNote, uuid: BookUuid) {
  const { reading, mine } = useBookClubs(uuid);
  const shown = note.audience?.clubId;
  return audienceOptions(
    reading.some((c) => c.id === shown)
      ? reading
      : [...reading, ...mine.filter((c) => c.id === shown)],
  );
}

/** Recolour's chips, over a click-away scrim; Escape closes it and hands focus back. */
function ColourPanel({
  active,
  onPick,
  onClose,
}: {
  active: HighlightColor;
  onPick: (color: HighlightColor) => void;
  onClose: () => void;
}) {
  const panel = useRef<HTMLFieldSetElement>(null);
  useEffect(() => {
    const opener = document.activeElement;
    panel.current?.querySelector<HTMLElement>('[aria-pressed="true"]')?.focus();
    return () => {
      if (opener instanceof HTMLElement && opener.isConnected) opener.focus();
    };
  }, []);
  return (
    <>
      {/* biome-ignore lint/a11y/noStaticElementInteractions lint/a11y/useKeyWithClickEvents: a click-away scrim; Escape closes from the keyboard */}
      <div className="shd-menu-scrim" onClick={onClose} />
      <fieldset
        ref={panel}
        aria-label="Recolour"
        className="shelf-actions-menu shd-menu club-note-colours"
        onKeyDown={(e) => {
          if (e.key !== "Escape") return;
          e.preventDefault();
          e.stopPropagation();
          onClose();
        }}
      >
        <ColorChips
          verb="Recolour"
          active={active}
          chipClass="bm-seg-btn bm-seg-dot"
          onPick={(c) => {
            onClose();
            onPick(c);
          }}
        />
      </fieldset>
    </>
  );
}

type Writes = ReturnType<typeof useOwnNoteWrites>;

/** Your own note's ⋯ on a pointer: Recolour, Who can see it and Delete. */
function OwnNoteMenu({
  note,
  uuid,
  writes,
  onDelete,
}: {
  note: ClubNote;
  uuid: BookUuid;
  writes: Writes;
  onDelete: () => void;
}) {
  const [menu, setMenu] = useState<"actions" | "colour" | "audience" | null>(
    null,
  );
  const options = useAudiences(note, uuid);
  const label = "More for your note";
  // MoreMenu closes itself first; the next popup opens after.
  const then = (next: "colour" | "audience") => () =>
    setTimeout(() => setMenu(next));
  return (
    <span className="shd-more club-note-more">
      <button
        type="button"
        className="club-icon-btn"
        aria-label={label}
        aria-haspopup="menu"
        aria-expanded={menu !== null}
        onClick={() => setMenu(menu ? null : "actions")}
      >
        <MoreGlyph size={16} />
      </button>
      {menu === "actions" && (
        <MoreMenu
          label={label}
          onClose={() => setMenu(null)}
          items={[
            {
              label: "Recolour",
              testId: "club-note-recolour",
              onSelect: then("colour"),
            },
            {
              label: "Who can see it",
              testId: "club-note-audience",
              onSelect: then("audience"),
            },
            {
              label: "Delete",
              testId: "club-note-delete",
              danger: true,
              onSelect: onDelete,
            },
          ]}
        />
      )}
      {menu === "colour" && (
        <ColourPanel
          active={note.color}
          onPick={(c) => writes.recolour.mutate(c)}
          onClose={() => setMenu(null)}
        />
      )}
      {menu === "audience" && (
        <MoreMenu
          label="Who can see it"
          radio
          onClose={() => setMenu(null)}
          items={options.map(({ choice, label }) => ({
            label,
            testId: `club-note-audience-${choice.audience}`,
            checked: note.audience
              ? sameAudience(choice, note.audience)
              : false,
            onSelect: () => writes.audience.mutate(choice),
          }))}
        />
      )}
    </span>
  );
}

/** Every action on one sheet, for a touch screen: the card itself stays free for its links and spoilers. */
function ActionSheet({
  note,
  book,
  actions,
  onClose,
}: {
  note: ClubNote;
  book: BookDetail;
  actions: NoteActions;
  onClose: () => void;
}) {
  const [closing, setClosing] = useState(false);
  const writes = useOwnNoteWrites(note, book.uuid);
  const options = useAudiences(note, book.uuid);
  // Leaving for another dialog: the sheet goes at once, so the two never stack.
  const leave = (next: () => void) => () => {
    onClose();
    next();
  };
  return (
    <Sheet
      label={note.mine ? "Your note" : `${note.author.name}’s note`}
      testId="club-note-sheet"
      compact
      closing={closing}
      onDismiss={() => setClosing(true)}
      onClosed={onClose}
    >
      <div className="club-note-sheet">
        <div className="club-note-sheet-actions">
          <Tools note={note} onQuote={leave(() => actions.quote(note))} />
          {note.mine && note.anchor && (
            <ButtonLink
              to={readerDeepLink(book.uuid, note.anchor)}
              variant="ghost"
              size="sm"
            >
              Open in book
            </ButtonLink>
          )}
        </div>
        {note.mine && (
          <>
            <fieldset
              className="bm-seg club-note-sheet-colours"
              aria-label="Recolour"
            >
              <ColorChips
                verb="Recolour"
                active={note.color}
                chipClass="bm-seg-btn bm-seg-dot"
                onPick={(c) => writes.recolour.mutate(c)}
              />
            </fieldset>
            {note.audience && (
              <AudienceList
                options={options}
                value={note.audience}
                onChange={(choice) => writes.audience.mutate(choice)}
              />
            )}
            <Button
              variant="danger"
              size="sm"
              data-testid="club-note-delete"
              onClick={leave(() => actions.remove(note))}
            >
              Delete
            </Button>
          </>
        )}
        <WriteError writes={writes} />
        <Button variant="ghost" onClick={() => setClosing(true)}>
          Close
        </Button>
      </div>
    </Sheet>
  );
}

/** What a failed recolour or audience change said. */
function WriteError({ writes }: { writes: Writes }) {
  const failed = [writes.recolour, writes.audience].find((m) => m.isError);
  return failed?.error ? (
    <p role="alert" className="club-dialog-error">
      {failed.error.message}
    </p>
  ) : null;
}

/** Quote card and Copy, both off for a note with no passage. */
function Tools({ note, onQuote }: { note: ClubNote; onQuote: () => void }) {
  return (
    <>
      <Button
        variant="ghost"
        size="sm"
        data-testid="club-note-quote"
        disabled={note.text === null}
        onClick={onQuote}
      >
        Quote card
      </Button>
      {note.text === null ? (
        <Button variant="ghost" size="sm" disabled data-testid="club-note-copy">
          Copy
        </Button>
      ) : (
        <CopyButton text={note.text} label="Copy" testId="club-note-copy" />
      )}
    </>
  );
}

/** What a card asks the tab to open: dialogs live outside the cards, which may be clipped while off screen. */
export type NoteActions = {
  quote: (note: ClubNote) => void;
  remove: (note: ClubNote) => void;
  sheet: (note: ClubNote) => void;
};

/** The quote card, the delete confirmation and the touch sheet for `notes`' cards, and the actions that open them. */
export function useNoteDialogs(
  book: BookDetail | null,
  notes: readonly ClubNote[],
) {
  const client = useQueryClient();
  const [quoting, setQuoting] = useState<ClubNote | null>(null);
  const [deleting, setDeleting] = useState<ClubNote | null>(null);
  const [sheetId, setSheetId] = useState<number | null>(null);
  // The sheet shows the note as it is now, and goes once the note leaves the list.
  const sheet = notes.find((n) => n.id === sheetId) ?? null;
  if (sheetId !== null && sheet === null) setSheetId(null);
  const remove = useMutation({
    mutationFn: (note: ClubNote) => deleteHighlight(note.id),
    // The card leaves only once the server has confirmed it.
    onSuccess: (_done, { id }) => {
      if (book)
        client.setQueryData<Highlight[]>(
          highlightsQuery(book.uuid).queryKey,
          (old) => old?.filter((h) => h.id !== id),
        );
      setDeleting(null);
    },
  });
  const actions: NoteActions = {
    quote: setQuoting,
    remove: (note) => {
      remove.reset();
      setDeleting(note);
    },
    sheet: (note) => setSheetId(note.id),
  };
  const dialogs = book && (
    <>
      {sheet && (
        <ActionSheet
          note={sheet}
          book={book}
          actions={actions}
          onClose={() => setSheetId(null)}
        />
      )}
      {quoting?.text && (
        <ConfirmModal
          testId="quote-card-modal"
          ariaLabel="Make a quote card"
          dialogClass="mg-modal bd-quote-modal"
          busy={false}
          onDismiss={() => setQuoting(null)}
          focusOnOpen
        >
          <QuoteCard
            text={quoting.text}
            author={book.authors[0] ?? ""}
            subtitle={book.title}
            uuid={book.uuid}
            accent={book.accent}
            onClose={() => setQuoting(null)}
          />
        </ConfirmModal>
      )}
      {deleting && (
        <ConfirmDialog
          testId="highlight-delete-modal"
          title="Delete this passage?"
          body="It will be removed from your saved passages. This can’t be undone."
          action="Delete"
          busyLabel="Deleting…"
          busy={remove.isPending}
          note={
            remove.isError && (
              <p
                className="bd-merge-error"
                role="alert"
                data-testid="highlight-delete-error"
              >
                Couldn’t delete the passage: {remove.error.message}
              </p>
            )
          }
          onCancel={() => setDeleting(null)}
          onConfirm={() => remove.mutate(deleting)}
        />
      )}
    </>
  );
  return { actions, dialogs };
}

/** A note: who wrote it, the passage, their note, and where in the book, on its colour's stripe, with its actions. */
export function NoteCard({
  note,
  book,
  place,
  actions,
}: {
  note: ClubNote;
  book: BookDetail;
  place: string | null;
  actions: NoteActions;
}) {
  const coarse = useMediaQuery(COARSE_POINTER);
  const writes = useOwnNoteWrites(note, book.uuid);
  const when = dayLabel(note.createdAt, nowSecs());
  return (
    <article
      className="club-note"
      style={{ "--stripe": `var(--hl-${note.color})` }}
      data-testid="club-note"
      data-note={note.id}
    >
      <header className="club-note-head">
        <UserAvatar
          user={note.author}
          className="club-av club-av-sm"
          photoClassName="club-av-photo"
        />
        <span className="club-note-author">
          {note.mine ? "You" : note.author.name}
        </span>
        {note.byAssistant && (
          <span className="club-note-via">
            <SparkleGlyph size={10} />
            via assistant
          </span>
        )}
        {coarse ? (
          <button
            type="button"
            className="club-icon-btn club-note-more"
            aria-label={note.mine ? "More for your note" : "More for this note"}
            aria-haspopup="dialog"
            onClick={() => actions.sheet(note)}
          >
            <MoreGlyph size={16} />
          </button>
        ) : (
          <span className="club-note-tools">
            <Tools note={note} onQuote={() => actions.quote(note)} />
            {note.mine && (
              <OwnNoteMenu
                note={note}
                uuid={book.uuid}
                writes={writes}
                onDelete={() => actions.remove(note)}
              />
            )}
          </span>
        )}
      </header>
      {note.text && (
        <blockquote className="club-note-passage" data-mark="passage">
          {note.text}
        </blockquote>
      )}
      {note.note !== null && (
        <div className="club-note-body" data-mark="note">
          <NoteGlyph />
          <RenderedMarkdown html={note.noteHtml} md={note.note} />
        </div>
      )}
      <footer className="club-note-foot">
        <p className="club-note-meta">{place ? `${place} · ${when}` : when}</p>
        {note.mine && note.anchor && (
          <ButtonLink
            to={readerDeepLink(book.uuid, note.anchor)}
            variant="ghost"
            size="sm"
            data-testid="club-note-open"
          >
            Open in book
          </ButtonLink>
        )}
      </footer>
      <WriteError writes={writes} />
    </article>
  );
}
