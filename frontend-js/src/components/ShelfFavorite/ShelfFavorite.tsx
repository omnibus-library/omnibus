import { useMutation, useQueryClient } from "@tanstack/react-query";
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

/**
 * Favorites or unfavorites shelf `id`. The shelf list and the shelf's own
 * detail flip at once, flip back when the server refuses, and are read again
 * either way.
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
  return useMutation({
    mutationFn: (favorite: boolean) => setShelfFavorite(id, favorite),
    onMutate: async (favorite: boolean) => {
      await Promise.all([
        client.cancelQueries({ queryKey: shelvesQuery.queryKey }),
        client.cancelQueries({ queryKey: detailKey }),
      ]);
      flip(favorite);
    },
    onError: (_error, favorite) => flip(!favorite),
    onSettled: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: shelvesQuery.queryKey }),
        client.invalidateQueries({ queryKey: detailKey }),
      ]),
  });
}

/** The round star on a shelf card's ledge; `describedBy` names the card it toggles. */
export function FavoriteBadge({
  shelf,
  describedBy,
}: {
  shelf: Pick<Shelf, "id" | "favorite">;
  describedBy: string;
}) {
  const toggle = useShelfFavorite(shelf.id);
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
        aria-busy={toggle.isPending}
        // A second toggle while one is in flight could reach the server first and leave the opposite of the last click.
        onClick={() => !toggle.isPending && toggle.mutate(!shelf.favorite)}
      >
        <StarGlyph size={13} filled={shelf.favorite} />
      </button>
      {toggle.error && (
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
