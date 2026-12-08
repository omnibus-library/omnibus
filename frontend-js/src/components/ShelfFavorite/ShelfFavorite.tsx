import {
  hashKey,
  type QueryCacheNotifyEvent,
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
import { useToast } from "../Toast/Toast";
import "./ShelfFavorite.css";

/** What a favorite toggle reads: "Favorited" when on, "Favorite" when off. */
export const favoriteLabel = (favorite: boolean) =>
  favorite ? "Favorited" : "Favorite";

// Every favorite write shares the first part, so a filter on it alone matches them all.
const favoriteKey = (id: number) => ["shelf-favorite", id] as const;

// A write's context, marked once its onSettled starts: the cache keeps it pending until that resolves.
type Save = { settling: boolean };

// Favorite writes on any shelf that have not begun to settle; a session change's cache clear drops the abandoned ones.
const unsettledWrites = (client: QueryClient) =>
  client.getMutationCache().findAll({
    mutationKey: ["shelf-favorite"],
    status: "pending",
    predicate: (m) => !(m.state.context as Save | undefined)?.settling,
  });

// What each unsettled write asks for, by shelf id.
const wanted = (client: QueryClient) =>
  new Map(
    unsettledWrites(client).map((m) => [
      m.options.mutationKey?.[1] as number,
      m.state.variables as boolean,
    ]),
  );

const SHELVES_HASH = hashKey(shelvesQuery.queryKey);

// A read of the list or a shelf that lands mid-write carries the flag from before it, so the reader's choice goes back on top.
function keepWanted(client: QueryClient, event: QueryCacheNotifyEvent) {
  if (event.type !== "updated" || event.action.type !== "success") return;
  // A manual set is a write's own flip, or its undo after a refusal.
  if (event.action.manual) return;
  const want = wanted(client);
  if (want.size === 0) return;
  const { queryHash } = event.query;
  if (queryHash === SHELVES_HASH) {
    client.setQueryData(shelvesQuery.queryKey, (list) =>
      list?.map((s) => {
        const favorite = want.get(s.id);
        return favorite === undefined || favorite === s.favorite
          ? s
          : { ...s, favorite };
      }),
    );
    return;
  }
  for (const [id, favorite] of want) {
    const { queryKey } = shelfQuery(id);
    if (queryHash !== hashKey(queryKey)) continue;
    client.setQueryData(
      queryKey,
      (d) => d && (d.favorite === favorite ? d : { ...d, favorite }),
    );
  }
}

// One watch per client, from its first write on; it lives as long as the client does.
const watched = new WeakSet<QueryClient>();
function watchReads(client: QueryClient) {
  if (watched.has(client)) return;
  watched.add(client);
  client.getQueryCache().subscribe((event) => keepWanted(client, event));
}

/**
 * Favorites or unfavorites shelf `shelf`. The shelf list and the shelf's own
 * detail flip at once, and keep the flip through any read that lands before
 * the write does; a refusal flips them back and says so in a toast. `toggle`
 * is ignored while any write for this shelf is in flight.
 */
export function useShelfFavorite(shelf: Pick<Shelf, "id" | "name">) {
  const { id, name } = shelf;
  const client = useQueryClient();
  const toast = useToast();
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
      watchReads(client);
      await Promise.all([
        client.cancelQueries({ queryKey: shelvesQuery.queryKey }),
        client.cancelQueries({ queryKey: detailKey }),
      ]);
      flip(favorite);
      return { settling: false };
    },
    // Set on the write, not on a star, so it still runs when the star that started it is gone.
    onError: (error, favorite) => {
      flip(!favorite);
      toast(
        `Couldn’t ${favorite ? "favorite" : "unfavorite"} ${name}: ${error.message}`,
      );
    },
    onSettled: (_data, _error, _favorite, save) => {
      // Marked before anything awaits, so of two writes settling together the later one always reads the list.
      if (save) save.settling = true;
      return Promise.all([
        // While another shelf's write is in flight, the list it reads would unstar that one, so the last to settle reads it.
        unsettledWrites(client).length > 0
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
  return { busy, toggle };
}

/** The round star on a shelf card's ledge; `describedBy` names the card it toggles. */
export function FavoriteBadge({
  shelf,
  describedBy,
}: {
  shelf: Pick<Shelf, "id" | "name" | "favorite">;
  describedBy: string;
}) {
  const favorite = useShelfFavorite(shelf);
  const label = favoriteLabel(shelf.favorite);
  return (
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
  );
}

/** The labelled star in a shelf page's action bar, which owns the toggle. */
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
