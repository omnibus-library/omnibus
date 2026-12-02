import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { publicUrlQuery } from "../../api";
import { GENERAL_HREF } from "../../settingsIndex";
import "./Admin.css";

type PublicUrlNoteProps = {
  testId: string;
  /** What the feature does with the address, before it: "Notification links open at". */
  using: string;
  /** What the feature can't do while no address is set, as a sentence. */
  without: string;
};

/**
 * The public server URL as a feature that depends on it sees it: the address in effect with
 * a link to change it, or a warning that none is set and what that stops. The address itself
 * is set in Administration › General.
 */
export function PublicUrlNote({ testId, using, without }: PublicUrlNoteProps) {
  const current = useQuery(publicUrlQuery);
  if (current.data === undefined) {
    return current.isError ? (
      <p className="url-note is-missing" role="alert" data-testid={testId}>
        Couldn’t read the public server URL: {current.error.message}
      </p>
    ) : (
      <p className="url-note" data-testid={testId}>
        <span className="ld-sheen">Checking the public server URL…</span>
      </p>
    );
  }
  const { url } = current.data;
  if (url === null || url === undefined) {
    return (
      <p className="url-note is-missing" role="status" data-testid={testId}>
        <strong>No public server URL is set.</strong> {without}{" "}
        <Link to={GENERAL_HREF}>Set it in General</Link>
      </p>
    );
  }
  return (
    <p className="url-note" data-testid={testId}>
      {using}{" "}
      <span className="url-note-address" translate="no">
        {url}
      </span>
      . <Link to={GENERAL_HREF}>Change it in General</Link>
    </p>
  );
}
