import { useQuery } from "@tanstack/react-query";
import {
  type BookDetail,
  type BookUuid,
  fetchSpineCount,
  hasFile,
} from "../../api";
import {
  type BookStructure,
  bookStructure,
} from "../../components/BookMap/bookMap";
import { alignmentQuery } from "../BookDetail/queries";

export type StructureState =
  | { status: "pending" }
  | { status: "error"; retry: () => void }
  | { status: "success"; structure: BookStructure };

/** The book's shape for the map: its table of contents, else its sections; a book with no file to read has neither. */
export function useBookStructure(book: BookDetail | null): StructureState {
  const reads = book !== null && hasFile(book);
  const uuid = book?.uuid ?? ("" as BookUuid);
  const alignment = useQuery({ ...alignmentQuery(uuid), enabled: reads });
  const chapters = alignment.data?.chapters ?? null;
  const needsSpine = alignment.isSuccess && (chapters?.length ?? 0) === 0;
  const spine = useQuery({
    queryKey: ["book", uuid, "spineCount"],
    queryFn: () => fetchSpineCount(uuid),
    enabled: reads && needsSpine,
  });
  if (!reads) return { status: "success", structure: { kind: "single" } };
  if (alignment.isError)
    return { status: "error", retry: () => void alignment.refetch() };
  if (alignment.isPending) return { status: "pending" };
  if (!needsSpine)
    return { status: "success", structure: bookStructure(chapters, null) };
  if (spine.isError)
    return { status: "error", retry: () => void spine.refetch() };
  if (spine.isPending) return { status: "pending" };
  return { status: "success", structure: bookStructure(null, spine.data) };
}
