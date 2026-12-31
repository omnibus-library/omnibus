/**
 * What a highlight card's actions open and write, for the book's Highlights tab and a club's Notes tab alike:
 * the touch sheet, the quote card and the delete confirmation, which live outside the cards, and the recolour,
 * delete and audience writes, each landing in the book's highlights once the server has it. Select mode's
 * writes on many highlights at once come from here too.
 */
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useEffect, useRef, useState } from "react";
import {
  type AudienceChoice,
  type BookDetail,
  deleteHighlight,
  type Highlight,
  type HighlightColor,
  recolorHighlight,
  setHighlightAudience,
  setHighlightsAudience,
} from "../../api";
import {
  ConfirmDialog,
  ConfirmModal,
} from "../../components/ConfirmModal/ConfirmModal";
import { QuoteCard } from "../../components/QuoteCard/QuoteCard";
import { useToast } from "../../components/Toast/Toast";
import { type AudienceIo, audienceWriter } from "./audienceWrites";
import {
  ActionsSheet,
  type CardActions,
  type SheetRequest,
} from "./HighlightCard";
import { highlightsQuery } from "./queries";

/** Many highlights' writes, for select mode: each resolves to the ids that failed, the rest having landed. */
export type BulkWrites = {
  /** One request for all of them; all or nothing, so it fails as a whole. */
  share: (ids: readonly number[], choice: AudienceChoice) => Promise<number[]>;
  /** One request per highlight, since no route takes many. */
  recolor: (ids: readonly number[], color: HighlightColor) => Promise<number[]>;
  remove: (ids: readonly number[]) => Promise<number[]>;
};

/** Runs `write` on each id at once, and gives back the ids it failed for. */
async function eachOf(
  ids: readonly number[],
  write: (id: number) => Promise<unknown>,
): Promise<{ done: number[]; failed: number[] }> {
  const settled = await Promise.allSettled(ids.map(write));
  const done: number[] = [];
  const failed: number[] = [];
  settled.forEach((result, i) => {
    const id = ids[i];
    if (id === undefined) return;
    (result.status === "fulfilled" ? done : failed).push(id);
  });
  return { done, failed };
}

/** The cards' actions on `book`'s highlights, the dialogs they open, and select mode's writes. */
export function useHighlightActions(book: BookDetail): {
  actions: CardActions;
  dialogs: ReactNode;
  bulk: BulkWrites;
} {
  const client = useQueryClient();
  const { queryKey } = highlightsQuery(book.uuid);
  const toast = useToast();
  const patch = (change: (list: Highlight[]) => Highlight[]) =>
    client.setQueryData<Highlight[]>(queryKey, (old) => old && change(old));
  const [deleting, setDeleting] = useState<Highlight | null>(null);
  const [quoting, setQuoting] = useState<Highlight | null>(null);
  const [sheet, setSheet] = useState<
    (SheetRequest & { closing: boolean }) | null
  >(null);
  // What the sheet's choice does once it has left, so its return of focus has finished first.
  const afterSheet = useRef<(() => void) | undefined>(undefined);
  const leaving = useRef(false);
  // The first choice stands: a second one while the sheet fades has been answered already.
  const leaveSheet = (then?: () => void) => {
    if (leaving.current) return;
    leaving.current = true;
    afterSheet.current = then;
    setSheet((was) => was && { ...was, closing: true });
  };
  const remove = useMutation({
    mutationFn: (highlight: Highlight) => deleteHighlight(highlight.id),
    // The row leaves only once the server has confirmed it.
    onSuccess: (_done, { id }) => {
      patch((list) => list.filter((h) => h.id !== id));
      setDeleting(null);
    },
  });
  const recolor = useMutation({
    mutationFn: ({ id, color }: { id: number; color: HighlightColor }) =>
      recolorHighlight(id, color),
    // The card repaints only once the server has the new colour.
    onSuccess: (_done, { id, color }) =>
      patch((list) => list.map((h) => (h.id === id ? { ...h, color } : h))),
    onError: (error) =>
      toast(`Couldn’t recolour the passage: ${error.message}`),
  });
  // The tag changes once the server has the last of a run of ticks; the writer outlives renders.
  const settled = useRef<AudienceIo["settled"]>(() => {});
  useEffect(() => {
    settled.current = (id, stored, error) => {
      patch((list) =>
        list.map((h) => (h.id === id ? { ...h, audience: stored } : h)),
      );
      if (error) toast(`Couldn’t change who can see it: ${error.message}`);
    };
  });
  const [wantAudience] = useState(() =>
    audienceWriter({
      send: setHighlightAudience,
      settled: (...args) => settled.current(...args),
    }),
  );
  const askToDelete = (highlight: Highlight) => {
    remove.reset();
    setDeleting(highlight);
  };
  const actions: CardActions = {
    recoloring: recolor.isPending,
    onSaveImage: setQuoting,
    onDelete: askToDelete,
    onRecolor: (highlight, color) => {
      if (color !== highlight.color)
        recolor.mutate({ id: highlight.id, color });
    },
    onAudience: (highlight, choice, onRefused) =>
      wantAudience(highlight.id, highlight.audience, choice, onRefused),
    onSheet: (request) => setSheet({ ...request, closing: false }),
  };
  const bulk: BulkWrites = {
    share: async (ids, choice) => {
      try {
        await setHighlightsAudience([...ids], choice);
      } catch (error) {
        toast(`Couldn’t share them: ${(error as Error).message}`);
        return [...ids];
      }
      const shared = new Set(ids);
      patch((list) =>
        list.map((h) => (shared.has(h.id) ? { ...h, audience: choice } : h)),
      );
      return [];
    },
    recolor: async (ids, color) => {
      const { done, failed } = await eachOf(ids, (id) =>
        recolorHighlight(id, color),
      );
      const changed = new Set(done);
      patch((list) =>
        list.map((h) => (changed.has(h.id) ? { ...h, color } : h)),
      );
      return failed;
    },
    remove: async (ids) => {
      const { done, failed } = await eachOf(ids, deleteHighlight);
      const gone = new Set(done);
      patch((list) => list.filter((h) => !gone.has(h.id)));
      return failed;
    },
  };
  const dialogs = (
    <>
      {sheet && (
        <ActionsSheet
          sheet={sheet}
          recoloring={recolor.isPending}
          closing={sheet.closing}
          onDismiss={() => leaveSheet()}
          onClosed={() => {
            leaving.current = false;
            setSheet(null);
            afterSheet.current?.();
          }}
          onLeave={leaveSheet}
          onDelete={askToDelete}
          onRecolor={actions.onRecolor}
          onAudience={actions.onAudience}
        />
      )}
      {quoting && (
        <ConfirmModal
          testId="quote-card-modal"
          ariaLabel="Make a quote card"
          dialogClass="mg-modal bd-quote-modal"
          busy={false}
          onDismiss={() => setQuoting(null)}
          focusOnOpen
        >
          <QuoteCard
            text={quoting.text ?? ""}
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
  return { actions, dialogs, bulk };
}
