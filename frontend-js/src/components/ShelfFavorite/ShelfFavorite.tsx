import {
  type QueryClient,
  useIsMutating,
  useMutation,
  useQueryClient,
} from "@tanstack/react-query";
import {
  type Shelf,
  setShelfFavorite,
  shelfQuery,
  shelvesQuery,
} from "../../api";
import { StarGlyph } from "../Glyphs/Glyphs";
import "./ShelfFavorite.css";

/** What a favorite toggle reads: "Favorited" when on, "Favorite" when off. */
export const favoriteLabel = (favorite: boolean) =>
  favorite ? "Favorited" : "Favorite";

// Every favorite write shares the first part, so a filter on it alone matches them all.
const favoriteKey = (id: number) => ["shelf-favorite", id] as const;

// A write's context, marked once its onSettled starts: the cache keeps it pending until that resolves.
type Save = { settling: boolean };

// Favorite writes on any shelf that have not begun to settle; a session change's cache clear drops the abandoned ones.
const unsettled = (client: QueryClient) =>
  client.getMutationCache().findAll({
    mutationKey: ["shelf-favorite"],
    status: "pending",
    predicate: (m) => !(m.state.context as Save | undefined)?.settling,
  }).length;

/**
 * Favorites or unfavorites shelf `id`. The shelf list and the shelf's own
 * detail flip at once, flip back when the server refuses, and are read again
 * either way. `toggle` is ignored while any write for this shelf is in flight.
 */
export function useShelfFavorite(id: number) {
  const client = useQueryClient();
  const detailKey = shelfQuery(id).queryKey;
  // Only this shelf's entry moves: a snapshot of the whole list would also undo other shelves' toggles still in flight.
  const flip = (favorite: boolean) => {
    client.setQueryData(shelvesQuery.queryKey, (list) =>
      list?.map((s) => (s.id === id ? { ...s, favorite } : s)),
    );
    client.setQueryData(detailKey, (d) => d && { ...d, favorite });
  };
  const mutation = useMutation({
    mutationKey: favoriteKey(id),
    mutationFn: (favorite: boolean) => setShelfFavorite(id, favorite),
    onMutate: async (favorite: boolean): Promise<Save> => {
      await Promise.all([
        client.cancelQueries({ queryKey: shelvesQuery.queryKey }),
        client.cancelQueries({ queryKey: detailKey }),
      ]);
      flip(favorite);
      return { settling: false };
    },
    onError: (_error, favorite) => flip(!favorite),
    onSettled: (_data, _error, _favorite, save) => {
      // Marked before anything awaits, so of two writes settling together the later one always reads the list.
      if (save) save.settling = true;
      return Promise.all([
        // While another shelf's write is in flight, the list it reads would unstar that one, so the last to settle reads it.
        unsettled(client) > 0
          ? undefined
          : client.invalidateQueries({ queryKey: shelvesQuery.queryKey }),
        client.invalidateQueries({ queryKey: detailKey }),
      ]);
    },
  });
  // From the mutation cache, not this hook's state: another star for the shelf, or the one before a remount, may hold the write.
  const busy = useIsMutating({ mutationKey: favoriteKey(id) }) > 0;
  const toggle = (favorite: boolean) => {
    // Read at the click, since two clicks can land before `busy` re-renders; the opposite write could reach the server first.
    if (client.isMutating({ mutationKey: favoriteKey(id) }) > 0) return;
    mutation.mutate(favorite);
  };
  return { busy, error: mutation.error, toggle };
}

/** The round star on a shelf card's ledge; `describedBy` names the card it toggles. */
export function FavoriteBadge({
  shelf,
  describedBy,
}: {
  shelf: Pick<Shelf, "id" | "favorite">;
  describedBy: string;
}) {
  const favorite = useShelfFavorite(shelf.id);
  const label = favoriteLabel(shelf.favorite);
  return (
    <>
      <button
        type="button"
        className="shf-badge"
        data-testid={`shelf-favorite-${shelf.id}`}
        data-favorite={shelf.favorite}
        aria-label={label}
        aria-describedby={describedBy}
        title={label}
        aria-busy={favorite.busy}
        onClick={() => favorite.toggle(!shelf.favorite)}
      >
        <StarGlyph size={13} filled={shelf.favorite} />
      </button>
      {favorite.error && (
        <p
          role="alert"
          className="shf-error"
          data-testid={`shelf-favorite-error-${shelf.id}`}
        >
          Couldn’t change favorite
        </p>
      )}
    </>
  );
}

/** The labelled star in a shelf page's action bar; the bar owns the toggle, so its error can sit below the bar. */
export function FavoriteButton({
  favorite,
  busy,
  onToggle,
}: {
  favorite: boolean;
  /** A change is in flight, so clicks are ignored until it settles. */
  busy: boolean;
  onToggle: () => void;
}) {
  return (
    <button
      type="button"
      className="btn shd-action shf-button"
      data-testid="shelf-favorite"
      data-favorite={favorite}
      aria-busy={busy}
      onClick={() => !busy && onToggle()}
    >
      <StarGlyph filled={favorite} />
      {favoriteLabel(favorite)}
    </button>
  );
}
