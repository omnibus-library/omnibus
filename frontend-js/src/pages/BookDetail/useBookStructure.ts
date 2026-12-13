/**
 * The book map's structure as a reader of a book's highlights waits for it: the columns from the alignment and
 * the chapters route, and the reader's position for the marker. Shared by the book's Highlights tab and a club's
 * Notes tab, so both wait on, and fall back from, the same three reads.
 */
import { useQuery } from "@tanstack/react-query";
import { useMemo } from "react";
import type { BookDetail, Progress } from "../../api";
import { type BookStructure, bookStructure } from "./bookMap";
import { alignmentQuery, chaptersQuery, progressQuery } from "./queries";

/** What the tab knows of the book's structure: still reading it, unable to, without one, or ready to draw. */
export type Structure =
  | { kind: "waiting" }
  | { kind: "failed" }
  | { kind: "none" }
  | { kind: "ready"; structure: BookStructure; progress: Progress | null };

/** The book's columns and the reader's position, from the three reads that give them; `toc` names chapters meanwhile. */
export function useBookStructure(book: BookDetail) {
  const hasText = book.hasEbook || book.hasComic || book.hasPdf;
  const alignment = useQuery({
    ...alignmentQuery(book.uuid),
    enabled: hasText,
  });
  const chapters = useQuery({
    ...chaptersQuery(book.uuid),
    enabled: hasText,
  });
  const progress = useQuery({
    ...progressQuery(book.uuid),
    enabled: hasText,
  });
  const columns = useMemo(
    () =>
      alignment.data && chapters.data
        ? bookStructure({
            toc: alignment.data.chapters,
            list: chapters.data,
            hasEbook: book.hasEbook,
          })
        : null,
    [alignment.data, chapters.data, book.hasEbook],
  );
  let structure: Structure;
  if (!hasText) structure = { kind: "none" };
  else if (alignment.isPending || chapters.isPending || progress.isPending)
    structure = { kind: "waiting" };
  // A failed refetch keeps the data it had, so only a read that never succeeded is a failure.
  else if (
    (alignment.isError && !alignment.data) ||
    (chapters.isError && !chapters.data)
  )
    structure = { kind: "failed" };
  else if (!columns) structure = { kind: "none" };
  else
    structure = {
      kind: "ready",
      structure: columns,
      progress: progress.data ?? null,
    };
  return { structure, toc: alignment.data?.chapters ?? [] };
}
