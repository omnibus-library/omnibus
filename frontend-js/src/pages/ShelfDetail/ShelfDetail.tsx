import { skipToken, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useParams } from "react-router";
import {
  fetchShelfPage,
  invalidateShelf,
  parseShelfId,
  type SortKey,
  shelfQuery,
} from "../../api";
import { AddBooksModal } from "../../components/AddBooksModal/AddBooksModal";
import { Loading } from "../../components/Loading/Loading";
import { PageError } from "../../components/PageState/PageState";
import { PageTitle } from "../../components/PageTitle/PageTitle";
import { EditShelfModal } from "../../components/ShelfForm/EditShelfModal";
import { ToastProvider } from "../../components/Toast/Toast";
import { useCurrentUser } from "../../session";
import { defaultDirFor } from "../Library/sorting";
import { fullList } from "./narrow";
import { ShelfBooks } from "./ShelfBooks";
import { ShelfHero } from "./ShelfHero";
import { canEdit, resolveAccess } from "./shelfAccess";
import { useSettling } from "./useSettling";
import "./ShelfDetail.css";

/** The way back to the index, above every state of the page. */
function BackCrumb() {
  return (
    <nav className="shd-crumbs" aria-label="Breadcrumb">
      <Link to="/shelves" className="shd-back" data-testid="shelf-back">
        ← All shelves
      </Link>
    </nav>
  );
}

function PageState({ children }: { children: React.ReactNode }) {
  return (
    <div className="shd-page">
      <BackCrumb />
      <div className="shd-state">{children}</div>
    </div>
  );
}

function ShelfDetailPage() {
  const id = parseShelfId(useParams().id);
  const viewer = useCurrentUser();
  const client = useQueryClient();
  const [editing, setEditing] = useState(false);
  const [adding, setAdding] = useState(false);
  const [settling, settle] = useSettling(id);
  const [sort, setSort] = useState<SortKey>("recently_interacted");
  const shelf = useQuery(shelfQuery(id));
  // The whole member list, which the filter narrows and Add books marks as already on the shelf.
  const whole = { sort, dir: defaultDirFor(sort), clauses: [] };
  const members = useQuery({
    queryKey: ["shelf-page", id, whole],
    queryFn: id === null ? skipToken : () => fetchShelfPage(id, whole),
    enabled: shelf.data != null,
  });

  if (!shelf.data) {
    return (
      <PageState>
        {shelf.isError ? (
          <PageError
            message={shelf.error.message}
            backTo="/shelves"
            backLabel="Back to shelves"
          />
        ) : shelf.data === null || id === null ? (
          <PageError
            message="Shelf not found."
            backTo="/shelves"
            backLabel="Back to shelves"
          />
        ) : (
          <Loading kind="page" label="Opening the shelf" />
        )}
      </PageState>
    );
  }

  const current = shelf.data;
  const access = resolveAccess(viewer, current);
  const full = fullList(members, settling);
  return (
    <div
      className="shd-page"
      style={{ "--shelf-accent": current.accent ?? "var(--accent)" }}
      data-testid="shelf-detail"
    >
      <PageTitle page={current.name} />
      <BackCrumb />
      <ShelfHero
        shelf={current}
        access={access}
        full={full}
        onAdd={() => setAdding(true)}
        onEdit={() => setEditing(true)}
      />
      <ShelfBooks
        shelfId={current.id}
        kind={current.kind}
        canEdit={canEdit(access)}
        sort={sort}
        onSort={setSort}
        full={full}
        onAdd={() => setAdding(true)}
        onEdit={() => setEditing(true)}
      />
      {adding && (
        <AddBooksModal
          shelfId={current.id}
          shelfName={current.name}
          members={full.books.map((b) => b.uuid)}
          onClose={() => setAdding(false)}
          onAdded={() => {
            setAdding(false);
            settle(current.id, invalidateShelf(client, current.id));
          }}
        />
      )}
      {editing && (
        <EditShelfModal
          shelf={current}
          onClose={() => setEditing(false)}
          onSaved={() => {
            setEditing(false);
            invalidateShelf(client, current.id);
          }}
        />
      )}
    </div>
  );
}

/** `/shelves/:id`: the shelf's hero and actions, and the books on it. Under a toast, which a refused favorite speaks through. */
export function ShelfDetail() {
  return (
    <ToastProvider>
      <ShelfDetailPage />
    </ToastProvider>
  );
}
