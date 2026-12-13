import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import {
  type OmnisyncSettings,
  omnisyncSettingsQuery,
  replaceQueryData,
  retryOmnisyncModel,
  setOmnisyncEnabled,
} from "../../api";
import { Button } from "../../components/Button/Button";
import { ConfirmDialog } from "../../components/ConfirmModal/ConfirmModal";
import { BusyLabel, Loading, Ring } from "../../components/Loading/Loading";
import {
  modelLine,
  omnisyncSettingsPollMs,
  runningProgress,
  switchLabel,
  switchNote,
  turnOffLoss,
  waitingLine,
} from "./omnisync";
import "./Admin.css";

function useSettings() {
  return useQuery({
    ...omnisyncSettingsQuery,
    refetchInterval: (query) => omnisyncSettingsPollMs(query.state.data),
  });
}

/** The switch: on installs the model, off drops the queue and keeps finished maps, confirmed first if that loses work. */
function OmnisyncSwitch() {
  const queryClient = useQueryClient();
  const current = useSettings();
  const confirmed = current.data?.enabled ?? null;
  const toggle = useMutation({
    mutationFn: setOmnisyncEnabled,
    onSuccess: (settings) =>
      replaceQueryData(queryClient, omnisyncSettingsQuery.queryKey, settings),
  });
  // While a save is out the switch shows what it asked for; the words wait for the server.
  const shown = toggle.isPending ? toggle.variables : confirmed;
  const pending = confirmed === null && !current.isError;
  // What turning off would drop, as it stood when asked.
  const [loss, setLoss] = useState<string | null>(null);
  const flip = (on: boolean) => {
    const dropping = on ? null : turnOffLoss(current.data);
    if (dropping) setLoss(dropping);
    else toggle.mutate(on);
  };
  return (
    <>
      <div className="setting-row">
        <div className="setting-row-text">
          <label
            className="setting-row-label"
            htmlFor="omnisync-toggle"
            data-testid="omnisync-state"
          >
            {switchLabel(confirmed)}
          </label>
          <p
            className={
              pending ? "setting-row-desc ld-sheen" : "setting-row-desc"
            }
            id="omnisync-toggle-desc"
            data-testid="omnisync-note"
          >
            {switchNote(confirmed, current.data?.model.status)}
          </p>
        </div>
        <div className="setting-row-control">
          <span className="settings-switch">
            <input
              type="checkbox"
              role="switch"
              id="omnisync-toggle"
              // A name that doesn't change as the switch does.
              aria-label="Omnisync"
              aria-describedby="omnisync-toggle-desc"
              aria-checked={shown ?? undefined}
              className={pending ? "ld-unknown" : undefined}
              data-testid="omnisync-toggle"
              checked={shown === true}
              disabled={confirmed === null || toggle.isPending}
              onChange={(e) => flip(e.target.checked)}
            />
          </span>
        </div>
      </div>
      {toggle.isError && (
        <p
          role="alert"
          className="settings-status error"
          data-testid="omnisync-switch-error"
        >
          Couldn’t save it: {toggle.error.message}
        </p>
      )}
      {loss && (
        <ConfirmDialog
          testId="omnisync-off-dialog"
          title="Turn Omnisync off?"
          body={loss}
          action="Turn off"
          busyLabel="Turning off…"
          busy={toggle.isPending}
          onCancel={() => setLoss(null)}
          onConfirm={() =>
            toggle.mutate(false, { onSettled: () => setLoss(null) })
          }
        />
      )}
    </>
  );
}

/** The model's state: downloading, ready with its credit, or failed with a way to try again. */
function ModelRow({ model }: { model: OmnisyncSettings["model"] }) {
  const queryClient = useQueryClient();
  const retry = useMutation({
    mutationFn: retryOmnisyncModel,
    onSuccess: (settings) =>
      replaceQueryData(queryClient, omnisyncSettingsQuery.queryKey, settings),
  });
  const line = modelLine(model);
  return (
    <div>
      <dt>Model</dt>
      <dd>
        <p
          className={line.error ? "omnisync-model is-error" : "omnisync-model"}
          role={line.error ? "alert" : "status"}
          data-testid="omnisync-model"
        >
          {line.busy && <Ring />}
          {line.text}
        </p>
        {model.status === "installed" && (
          <p className="omnisync-credit" data-testid="omnisync-credit">
            {model.attribution}
          </p>
        )}
        {line.error && (
          <Button
            size="sm"
            disabled={retry.isPending}
            aria-busy={retry.isPending}
            data-testid="omnisync-model-retry"
            onClick={() => retry.mutate()}
          >
            <BusyLabel
              busy={retry.isPending}
              label="Try again"
              busyLabel="Starting…"
            />
          </Button>
        )}
        {retry.isError && (
          <p
            role="alert"
            className="settings-status error"
            data-testid="omnisync-model-retry-error"
          >
            Couldn’t start it: {retry.error.message}
          </p>
        )}
      </dd>
    </div>
  );
}

/** The model, the book being matched and how many wait; shown only while Omnisync is on. */
function Details() {
  const current = useSettings();
  const settings = current.data;
  if (!settings) {
    return current.isError ? (
      <div className="notify-load-error">
        <p
          role="alert"
          className="settings-status error"
          data-testid="omnisync-load-error"
        >
          Couldn’t read Omnisync’s state: {current.error.message}
        </p>
        <Button
          variant="ghost"
          disabled={current.isFetching}
          aria-busy={current.isFetching}
          data-testid="omnisync-retry"
          onClick={() => void current.refetch()}
        >
          <BusyLabel
            busy={current.isFetching}
            label="Try again"
            busyLabel="Reading…"
          />
        </Button>
      </div>
    ) : (
      <Loading
        kind="section"
        label="Reading Omnisync’s state…"
        testId="omnisync-loading"
      />
    );
  }
  if (!settings.enabled) return null;
  const { running, queued } = settings;
  const progress = runningProgress(running);
  return (
    <dl className="omnisync-rows" data-testid="omnisync-details">
      <ModelRow model={settings.model} />
      {running && (
        <div>
          <dt>Matching</dt>
          <dd role="status" data-testid="omnisync-running">
            <Link to={`/books/${running.book_uuid}`}>{running.title}</Link>
            {progress && (
              <p
                className="omnisync-progress"
                data-testid="omnisync-running-progress"
              >
                {progress}
              </p>
            )}
          </dd>
        </div>
      )}
      {queued > 0 && (
        <div>
          <dt>Waiting</dt>
          <dd data-testid="omnisync-waiting">{waitingLine(queued)}</dd>
        </div>
      )}
    </dl>
  );
}

/** Omnisync: the switch, the speech model, the book being matched and the queue. */
export function OmnisyncCard() {
  return (
    <section className="card" data-testid="omnisync-card">
      <h3>Omnisync</h3>
      <p className="subtitle">
        Match a book’s ebook to its audiobook word by word, so switching formats
        lands on the same word.
      </p>
      <OmnisyncSwitch />
      <Details />
    </section>
  );
}
