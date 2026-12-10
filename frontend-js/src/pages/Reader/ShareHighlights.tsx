import { useState } from "react";
import type { AudienceChoice, Highlight } from "../../api";
import { AudienceChips } from "../../components/Audience/AudiencePicker";
import {
  type AudienceClub,
  audienceLabel,
  audienceOptions,
  defaultAudience,
} from "../../components/Audience/audience";
import { LockGlyph, PeopleGlyph } from "../../components/Glyphs/Glyphs";
import { BusyLabel } from "../../components/Loading/Loading";

/** What the EPUB reader's highlight lists need to share several passages at once; the PDF reader passes none, since only EPUB notes can be shared. */
export type Sharing = {
  /** The clubs reading this book: the club choices. */
  clubs: readonly AudienceClub[];
  /** Every club you're in, for naming the club a passage is shared with. */
  named: readonly AudienceClub[];
  /** Resolves to the server's refusal, or null once they're shared. */
  onShare: (
    ids: readonly number[],
    choice: AudienceChoice,
  ) => Promise<string | null>;
};

/** Select mode: which passages are picked, and whether picking is on at all. */
export function useSelectMode() {
  const [selecting, setSelecting] = useState(false);
  const [picked, setPicked] = useState<ReadonlySet<number>>(new Set());
  return {
    selecting,
    picked,
    start: () => setSelecting(true),
    stop() {
      setSelecting(false);
      setPicked(new Set());
    },
    toggle(id: number) {
      setPicked((now) => {
        const next = new Set(now);
        if (!next.delete(id)) next.add(id);
        return next;
      });
    },
  };
}

/** Who sees a passage today: a lock for only you, people for clubs or everyone; a long list of clubs trims, with the whole of it in the title. */
export function AudienceTag({
  choice,
  named,
}: {
  choice: AudienceChoice;
  named: readonly AudienceClub[];
}) {
  const label = audienceLabel(choice, named);
  return (
    <span
      className="rd-hl-aud"
      data-testid="highlight-audience"
      title={choice.audience === "club" ? label : undefined}
    >
      {choice.audience === "private" ? (
        <LockGlyph size={11} />
      ) : (
        <PeopleGlyph size={12} />
      )}
      <span className="rd-hl-aud-text">{label}</span>
    </span>
  );
}

/** A passage in select mode: the whole row toggles its check. */
export function PickRow({
  highlight,
  checked,
  onToggle,
  named,
}: {
  highlight: Highlight;
  checked: boolean;
  onToggle: () => void;
  named: readonly AudienceClub[];
}) {
  return (
    <label
      className="rd-hl-row rd-hl-pick"
      data-testid="reader-highlight-row"
      style={{ borderLeftColor: `var(--hl-${highlight.color})` }}
    >
      <input type="checkbox" checked={checked} onChange={onToggle} />
      <span className="rd-hl-pick-body">
        <span className="rd-hl-pick-text">
          {`“${highlight.text ?? "(highlighted passage)"}”`}
        </span>
        <AudienceTag choice={highlight.audience} named={named} />
      </span>
    </label>
  );
}

/** Select and Done, beside the drawer's close button. */
export function SelectToggle({
  selecting,
  onStart,
  onDone,
}: {
  selecting: boolean;
  onStart: () => void;
  onDone: () => void;
}) {
  return (
    <button
      type="button"
      className="rd-act sm"
      data-testid="highlights-select"
      onClick={selecting ? onDone : onStart}
    >
      {selecting ? "Done" : "Select"}
    </button>
  );
}

/** Share with: one audience for every picked passage, then Share. There is no way to share them all without picking them. */
export function ShareBar({
  sharing,
  picked,
  onShared,
}: {
  sharing: Sharing;
  picked: ReadonlySet<number>;
  onShared: () => void;
}) {
  const [choice, setChoice] = useState(() => defaultAudience(sharing.clubs));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const share = async () => {
    setBusy(true);
    setError(null);
    const refused = await sharing.onShare([...picked], choice);
    setBusy(false);
    if (refused === null) onShared();
    else setError(refused);
  };
  return (
    <div className="rd-share-bar" data-testid="highlights-share-bar">
      <AudienceChips
        legend="Share with"
        options={audienceOptions(sharing.clubs)}
        value={choice}
        onChange={setChoice}
      />
      <div className="rd-share-row">
        <p className="rd-share-hint">
          {choice.audience === "private"
            ? ""
            : "Shown once they’ve read that far."}
        </p>
        <button
          type="button"
          className="rd-share-go"
          disabled={picked.size === 0 || busy}
          aria-busy={busy}
          onClick={share}
        >
          <BusyLabel busy={busy} label="Share" busyLabel="Sharing…" />
        </button>
      </div>
      {error && (
        <p className="rd-share-error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
