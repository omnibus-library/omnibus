import { type CSSProperties, useLayoutEffect, useRef, useState } from "react";
import type { Highlight, HighlightColor, SharedNote } from "../../api";
import { PeopleGlyph, SparkleGlyph } from "../../components/Glyphs/Glyphs";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { RenderedMarkdown } from "../BookDetail/RenderedMarkdown";
import type { SharedLine } from "./epubGlue";
import { type LineList, NAMED, othersSentence } from "./sharedHighlights";
import "./SharedHighlights.css";

type SharedHighlightsPopoverProps = {
  /** The tapped line's rows and the point tapped, in viewport coordinates. */
  line: SharedLine;
  list: LineList;
  /** Your own highlight at the point tapped, listed when it has a note. */
  own: Highlight | null;
};

/** The gap between the line and the popover, and between the popover and the window's edges. */
const GAP = 12;

/** The reader's top bar and footer, which the popover keeps clear of. */
const BARS = { top: 60, bottom: 54 };

/** Above or below the line, whichever holds it, and as tall as that side allows; a phone's CSS docks it at the foot instead. */
function placed(line: SharedLine, width: number, height: number) {
  const top = Math.min(...line.rects.map((r) => r.y));
  const bottom = Math.max(...line.rects.map((r) => r.y + r.height));
  const below = window.innerHeight - bottom - 2 * GAP - BARS.bottom;
  const above = top - 2 * GAP - BARS.top;
  const goesBelow = below >= height || below >= above;
  const left = Math.min(
    Math.max(line.at.x - width / 2, GAP),
    Math.max(window.innerWidth - width - GAP, GAP),
  );
  return goesBelow
    ? { left, top: bottom + GAP, maxHeight: below }
    : { left, top: top - GAP - Math.min(height, above), maxHeight: above };
}

/** Who highlighted the words on a tapped dotted line: their notes by passage, then the readers who wrote none, then your own note, which stays in view while the rest scrolls. */
export function SharedHighlightsPopover({
  line,
  list,
  own,
}: SharedHighlightsPopoverProps) {
  const popover = useRef<HTMLDivElement>(null);
  const scroller = useRef<HTMLDivElement>(null);
  const [size, setSize] = useState({ width: 340, height: 0 });
  useLayoutEffect(() => {
    const box = popover.current;
    const inner = scroller.current;
    if (!box || !inner) return;
    // The height it wants, not the one `maxHeight` last cut it to.
    const height = box.offsetHeight - inner.clientHeight + inner.scrollHeight;
    const width = box.offsetWidth;
    setSize((now) =>
      now.width === width && now.height === height ? now : { width, height },
    );
  });
  // Focus moves in, so Escape and the arrow keys act on the list rather than the page behind it.
  useLayoutEffect(() => {
    popover.current?.focus({ preventScroll: true });
  }, []);
  const quoted = list.passages.length > 1;
  return (
    <div
      ref={popover}
      className="rd-shared"
      role="dialog"
      aria-label="Others’ highlights"
      data-testid="shared-highlights"
      tabIndex={-1}
      style={placed(line, size.width, size.height)}
    >
      {/* biome-ignore lint/a11y/noNoninteractiveTabindex: a long list scrolls from the keyboard */}
      <div ref={scroller} className="rd-shared-scroll" tabIndex={0}>
        {list.passages.map((passage) => (
          <section key={passage.notes[0]?.id} className="rd-shared-passage">
            {quoted && <p className="rd-shared-quote">{passage.text}</p>}
            {passage.notes.map((note) => (
              <Note key={note.id} note={note} />
            ))}
          </section>
        ))}
        {list.others.length > 0 && (
          <div className="rd-shared-others" data-testid="shared-others">
            <span className="rd-shared-faces">
              {list.others.slice(0, NAMED).map((person) => (
                <Face key={person.id} person={person} />
              ))}
            </span>
            <span>
              {othersSentence(
                list.others.map((person) => person.name),
                list.passages.length > 0,
              )}
            </span>
          </div>
        )}
      </div>
      {own?.note && (
        <div
          className="rd-shared-note rd-shared-own"
          style={inColor(own.color)}
          data-testid="shared-own-note"
        >
          <span className="rd-shared-name">You</span>
          <Body html={own.noteHtml} md={own.note} />
        </div>
      )}
    </div>
  );
}

const inColor = (color: HighlightColor) =>
  ({ "--hl": `var(--hl-${color})` }) as CSSProperties;

function Note({ note }: { note: SharedNote }) {
  const seenBy =
    note.audience === "everyone" ? [{ id: 0, name: "Everyone" }] : note.clubs;
  return (
    <article
      className="rd-shared-note"
      style={inColor(note.color)}
      data-testid="shared-note"
    >
      <p className="rd-shared-by">
        <Face person={note.author} />
        <span className="rd-shared-name">{note.author.name}</span>
        {note.byAssistant && (
          <span className="rd-shared-via">
            <SparkleGlyph size={10} />
            via assistant
          </span>
        )}
      </p>
      <p className="rd-shared-clubs">
        {seenBy.map((club) => (
          <span key={club.id} className="rd-shared-club">
            {note.audience === "club" && <PeopleGlyph size={12} />}
            {club.name}
          </span>
        ))}
      </p>
      {note.note && <Body html={note.noteHtml} md={note.note} />}
    </article>
  );
}

function Face({ person }: { person: SharedNote["author"] }) {
  return (
    <UserAvatar
      user={person}
      className="rd-shared-face"
      photoClassName="rd-shared-photo"
    />
  );
}

function Body({ html, md }: { html: string | null; md: string }) {
  return (
    <div className="rd-shared-body">
      <RenderedMarkdown html={html} md={md} />
    </div>
  );
}
