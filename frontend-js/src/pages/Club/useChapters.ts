import { useQuery } from "@tanstack/react-query";
import { type BookDetail, type BookUuid, hasFile } from "../../api";
import { alignmentQuery } from "../BookDetail/queries";

/** The current book's chapter table, which cuts each bar and names each note's chapter; null until it loads, and for a book with no file to read. */
export function useChapters(book: BookDetail | null) {
  const alignment = useQuery({
    ...alignmentQuery(book?.uuid ?? ("" as BookUuid)),
    enabled: book !== null && hasFile(book),
  });
  return alignment.data?.chapters ?? null;
}
