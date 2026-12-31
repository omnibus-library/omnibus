import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import {
  clubsSettingQuery,
  invalidateClubs,
  replaceQueryData,
  setClubsEnabled,
} from "../../api";
import { Button } from "../../components/Button/Button";
import "./Admin.css";

const NOTES = {
  unknown: "Checking whether clubs are on…",
  on: "Readers can form clubs to read a book together.",
  off: "Clubs are hidden from every reader. Nothing is deleted.",
};

/** The server-wide switch for book clubs: on by default, and off hides them everywhere without deleting any. */
export function ClubsCard() {
  const client = useQueryClient();
  const current = useQuery(clubsSettingQuery);
  const confirmed = current.data?.enabled ?? null;
  const toggle = useMutation({
    mutationFn: setClubsEnabled,
    onSuccess: async (_, enabled) => {
      await replaceQueryData(client, clubsSettingQuery.queryKey, { enabled });
      // The Clubs link and every club read follow the switch.
      void invalidateClubs(client);
    },
  });
  // While a save is out the switch shows what it asked for; the note waits for the server.
  const shown = toggle.isPending ? toggle.variables : confirmed;
  const pending = confirmed === null && !current.isError;
  const error = toggle.error ?? (confirmed === null ? current.error : null);
  const note =
    confirmed === null ? NOTES.unknown : confirmed ? NOTES.on : NOTES.off;
  return (
    <section className="card" data-testid="clubs-card">
      <h3>Book clubs</h3>
      <div className="setting-row">
        <div className="setting-row-text">
          <label className="setting-row-label" htmlFor="clubs-toggle">
            Allow book clubs
          </label>
          <p
            className={
              pending ? "setting-row-desc ld-sheen" : "setting-row-desc"
            }
            id="clubs-toggle-desc"
            data-testid="clubs-note"
          >
            {note}
          </p>
        </div>
        <div className="setting-row-control">
          <span className="settings-switch">
            <input
              type="checkbox"
              role="switch"
              id="clubs-toggle"
              aria-describedby="clubs-toggle-desc"
              aria-checked={shown ?? undefined}
              // While unknown, the knob waits at centre rather than claim either answer.
              className={pending ? "ld-unknown" : undefined}
              data-testid="clubs-toggle"
              checked={shown === true}
              disabled={confirmed === null || toggle.isPending}
              onChange={(e) => toggle.mutate(e.target.checked)}
            />
          </span>
        </div>
      </div>
      {error && (
        <p role="alert" className="settings-status error">
          {error.message}
        </p>
      )}
      {current.isError && confirmed === null && (
        <Button variant="ghost" size="sm" onClick={() => current.refetch()}>
          Retry
        </Button>
      )}
    </section>
  );
}
