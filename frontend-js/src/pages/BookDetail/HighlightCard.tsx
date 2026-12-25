import { useLayoutEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import type {
  AudienceChoice,
  BookDetail,
  ClubPerson,
  Highlight,
  HighlightColor,
} from "../../api";
import { classes } from "../../classes";
import {
  AudienceList,
  AudienceTag,
} from "../../components/Audience/AudiencePicker";
import {
  type AudienceClub,
  type AudienceOption,
  audienceIncludes,
  audienceShortLabel,
  toggleAudience,
} from "../../components/Audience/audience";
import {
  Button,
  ButtonLink,
  buttonClass,
} from "../../components/Button/Button";
import {
  ColorChips,
  HIGHLIGHT_COLORS,
} from "../../components/ColorChips/ColorChips";
import { CopyButton } from "../../components/CopyButton/CopyButton";
import {
  DownloadGlyph,
  MoreGlyph,
  NoteGlyph,
  RotateGlyph,
  SparkleGlyph,
} from "../../components/Glyphs/Glyphs";
import { MenuButton } from "../../components/MoreMenu/MenuButton";
import { MoreMenu } from "../../components/MoreMenu/MoreMenu";
import { Sheet } from "../../components/Sheet/Sheet";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { capitalize, formatShortDate } from "../../format";
import { highlightLocator, readerDeepLink } from "./highlightAnchors";
import { memberTint } from "./memberTint";
import { RenderedMarkdown } from "./RenderedMarkdown";
import type { Chapter } from "./readout";

/** Who wrote a note, named at its card's head: another reader, or you on a club's tab. */
export type Byline = { person: ClubPerson; you: boolean; byAssistant: boolean };

/** Who can see one of your highlights, and the choices for it. */
export type AudienceControl = {
  value: AudienceChoice;
  options: readonly AudienceOption[];
  /** Every club you're in, to name the one it is shared with. */
  named: readonly AudienceClub[];
  /** Whether the card wears the tag: not on a club's tab, where every note is the club's. */
  tag: boolean;
};

/** What a touch screen's ⋯ asks the tab to open; `quoteCard` is what its Quote card runs once the sheet has gone. */
export type SheetRequest = {
  highlight: Highlight;
  quoteCard: () => void;
  own: boolean;
  audience?: AudienceControl;
};

/** What a card asks of the tab, which holds the dialogs: a card may be clipped while off screen. */
export type CardActions = {
  /** A recolour is out, so the colours wait: a second pick would race the first. */
  recoloring: boolean;
  onSaveImage: (h: Highlight) => void;
  onDelete: (h: Highlight) => void;
  onRecolor: (h: Highlight, color: HighlightColor) => void;
  /** Saves `choice` behind any write still out; `onRefused` hears the stored audience if it fails. */
  onAudience: (
    h: Highlight,
    choice: AudienceChoice,
    onRefused: (stored: AudienceChoice) => void,
  ) => void;
  onSheet: (sheet: SheetRequest) => void;
};

/** Select mode's tick on a card, which stands in for its actions. */
export type Tick = { checked: boolean; onToggle: () => void };

type CardProps = {
  book: BookDetail;
  highlight: Highlight;
  chapters: readonly Chapter[];
  /** A touch screen has no hover to bring the tools out, so one ⋯ button opens them in a sheet. */
  coarse: boolean;
  actions: CardActions;
  /** Set on a note that names its author; one that isn't yours has no recolour, delete or audience. */
  byline?: Byline;
  /** Set on your own highlight once clubs are in play. */
  audience?: AudienceControl;
  tick?: Tick;
};

/** A passage's first words, for a tick's name. */
const opening = (text: string | null) =>
  text === null
    ? "highlighted passage"
    : text.length > 60
      ? `${text.slice(0, 60)}…`
      : text;

/**
 * A passage on a card that turns over to its shareable face, where "Save image…" opens the quote card editor.
 * With a fine pointer "Open in book" waits at the end of the meta line, and Quote card, Copy and a menu of
 * recolour, who can see it and delete come out beside it on hover or focus; a touch screen has one ⋯ there,
 * whose sheet leads with "Open in book". Another reader's card names them and has no menu, since the rest is theirs
 * to change; in select mode a tick stands in for every action.
 */
export function HighlightCard({
  book,
  highlight,
  chapters,
  coarse,
  actions,
  byline,
  audience,
  tick,
}: CardProps) {
  const own = !byline || byline.you;
  const { anchor, color, note, noteHtml, text } = highlight;
  // The server names the chapter of another reader's highlight, which `chapters` may not place as finely.
  const locator =
    own && anchor ? highlightLocator(anchor, chapters) : highlight.chapterTitle;
  const date = formatShortDate(highlight.createdAt);
  const author = book.authors[0];
  const [flipped, setFlipped] = useState(false);
  // The quote card stays in flow, holding the card's height, until the turn back to the front has finished.
  const [turningBack, setTurningBack] = useState(false);
  const item = useRef<HTMLLIElement>(null);
  const inner = useRef<HTMLDivElement>(null);
  const front = useRef<HTMLDivElement>(null);
  const back = useRef<HTMLDivElement>(null);
  // A card that leaves holding focus, recoloured out of a colour filter say, hands it to the next card, else the section, rather than the page.
  useLayoutEffect(() => {
    const card = item.current;
    return () => {
      if (!card?.contains(document.activeElement)) return;
      const section = card.closest("section");
      const cards = [
        ...(section?.querySelectorAll<HTMLElement>(
          '[data-testid="highlight-card"]',
        ) ?? []),
      ];
      const at = cards.indexOf(card);
      (cards[at + 1] ?? cards[at - 1] ?? section)?.focus();
    };
  }, []);
  // The hidden face is inert and cannot take focus until it is the live one, so focus
  // follows the card only after React has rendered the turn.
  const turn = (toBack: boolean) => {
    // Reduced motion leaves no property to turn, and then no `transitionend` would ever clear the state.
    const style = inner.current && getComputedStyle(inner.current);
    const animates =
      style !== null &&
      style.transitionProperty !== "none" &&
      Number.parseFloat(style.transitionDuration) > 0;
    flushSync(() => {
      setFlipped(toBack);
      setTurningBack(!toBack && animates);
    });
    (toBack ? back : front).current
      ?.querySelector<HTMLElement>("[data-flip]")
      ?.focus();
  };
  // A passage saved before the text column has none to put on a card.
  const noText = text === null;
  const [choosingAudience, setChoosingAudience] = useState(false);
  // What the open audiences show, ahead of the server: clubs tick together with the menu open.
  const [picked, setPicked] = useState<AudienceChoice | null>(null);
  return (
    <li
      ref={item}
      className={classes(
        "bp-quote",
        flipped && "is-flipped",
        turningBack && "is-turning-back",
      )}
      data-testid="highlight-card"
      data-color={color}
      data-highlight-id={highlight.id}
      // Not a tab stop: a jump from the map puts focus on the card it lands on.
      tabIndex={-1}
    >
      <div
        ref={inner}
        className="bp-quote-inner"
        onTransitionEnd={(e) => {
          if (e.target === e.currentTarget) setTurningBack(false);
        }}
        // Turning again mid-way cancels the running turn but starts another; only a turn that stopped outright ends it.
        onTransitionCancel={(e) => {
          if (
            e.target === e.currentTarget &&
            e.currentTarget.getAnimations().length === 0
          )
            setTurningBack(false);
        }}
      >
        <div
          ref={front}
          className="bp-quote-face bp-quote-front"
          data-testid="highlight-front"
          inert={flipped}
        >
          {tick && (
            <input
              type="checkbox"
              className="bp-quote-tick"
              aria-label={`Select ${opening(text)}`}
              checked={tick.checked}
              onChange={tick.onToggle}
            />
          )}
          {byline && <Author byline={byline} />}
          <blockquote className={noText ? "bp-quote-missing" : undefined}>
            {text ?? "(highlighted passage)"}
          </blockquote>
          {note && (
            <div className="bp-quote-note" data-testid="highlight-note">
              <NoteGlyph size={14} />
              <div className="bp-quote-note-body">
                {/* Unrendered markdown shows its spoilers as typed, which a search must not mark. */}
                <RenderedMarkdown
                  html={noteHtml}
                  md={note}
                  className={noteHtml === null ? "bp-note-raw" : undefined}
                />
              </div>
            </div>
          )}
          <div className="bp-quote-foot">
            <p className="bp-quote-meta" data-testid="highlight-meta">
              {locator ? `${locator} · ${date}` : date}
              {audience?.tag && (
                <AudienceTag choice={audience.value} named={audience.named} />
              )}
            </p>
            {!tick && (
              <div className="bp-quote-actions">
                {coarse ? (
                  <Button
                    variant="ghost"
                    size="sm"
                    className="bp-quote-more"
                    data-flip
                    aria-label="Highlight actions"
                    aria-haspopup="dialog"
                    onClick={() =>
                      actions.onSheet({
                        highlight,
                        quoteCard: () => turn(true),
                        own,
                        audience,
                      })
                    }
                  >
                    <MoreGlyph />
                  </Button>
                ) : (
                  <>
                    <div className="bp-quote-tools">
                      <Button
                        variant="ghost"
                        size="sm"
                        data-flip
                        data-testid="highlight-quote"
                        disabled={noText}
                        onClick={() => turn(true)}
                      >
                        Quote card
                      </Button>
                      <CopyButton
                        text={text ?? ""}
                        label="Copy"
                        testId="highlight-copy"
                        disabled={noText}
                      />
                      {own && (
                        <MenuButton
                          className={buttonClass({
                            variant: "ghost",
                            size: "sm",
                            className: "bp-quote-more",
                          })}
                          ariaLabel="Highlight actions"
                          menuLabel="Highlight actions"
                          radio
                          checkBesideIcon
                          items={[
                            ...HIGHLIGHT_COLORS.map((swatch) => ({
                              label: capitalize(swatch),
                              testId: `highlight-recolor-${swatch}`,
                              checked: swatch === color,
                              disabled: actions.recoloring,
                              icon: (
                                <span
                                  className="rd-chip-dot"
                                  data-color={swatch}
                                />
                              ),
                              onSelect: () =>
                                actions.onRecolor(highlight, swatch),
                            })),
                            ...(audience
                              ? [
                                  {
                                    label: "Who can see it",
                                    testId: "highlight-audience-menu",
                                    note: audienceShortLabel(
                                      audience.value,
                                      audience.named,
                                    ),
                                    onSelect: () => setChoosingAudience(true),
                                  },
                                ]
                              : []),
                            {
                              label: "Delete",
                              testId: "highlight-delete",
                              danger: true,
                              onSelect: () => actions.onDelete(highlight),
                            },
                          ]}
                        >
                          <MoreGlyph />
                        </MenuButton>
                      )}
                      {audience && choosingAudience && (
                        <div className="shd-more bp-quote-audience">
                          <MoreMenu
                            label="Who can see it"
                            onClose={() => {
                              setChoosingAudience(false);
                              setPicked(null);
                            }}
                            items={audience.options.map(({ choice, label }) => {
                              const current = picked ?? audience.value;
                              return {
                                label,
                                testId: `highlight-audience-${choice.audience}-${choice.clubIds.join("-") || "all"}`,
                                checked: audienceIncludes(current, choice),
                                keepOpen: choice.audience === "club",
                                onSelect: () => {
                                  const next = toggleAudience(current, choice);
                                  setPicked(next);
                                  // A refusal shows the stored audience, which the card's value now holds.
                                  actions.onAudience(highlight, next, () =>
                                    setPicked(null),
                                  );
                                },
                              };
                            })}
                          />
                        </div>
                      )}
                    </div>
                    {anchor && (
                      <ButtonLink
                        to={readerDeepLink(highlight.bookUuid, anchor)}
                        variant="ghost"
                        size="sm"
                        data-testid="highlight-open"
                      >
                        Open in book
                      </ButtonLink>
                    )}
                  </>
                )}
              </div>
            )}
          </div>
        </div>
        <div
          ref={back}
          className="bp-quote-face bp-quote-back"
          data-testid="highlight-back"
          inert={!flipped}
        >
          <p className="bp-qc-text">{text}</p>
          <p className="bp-qc-cite">
            <strong>{book.title}</strong>
            {author && ` · ${author}`}
          </p>
          <div className="bp-qc-actions">
            <Button size="sm" onClick={() => actions.onSaveImage(highlight)}>
              <DownloadGlyph />
              Save image…
            </Button>
            <Button size="sm" data-flip onClick={() => turn(false)}>
              <RotateGlyph />
              Flip back
            </Button>
          </div>
        </div>
      </div>
    </li>
  );
}

/** A note's author at the head of its card: their avatar and name, and whether their assistant wrote it. */
function Author({ byline }: { byline: Byline }) {
  return (
    <p className="bp-quote-by" data-testid="highlight-author">
      <UserAvatar
        user={byline.person}
        className="bp-quote-av"
        photoClassName="bp-quote-av-photo"
        style={memberTint(byline.person)}
      />
      <span className="bp-quote-name">
        {byline.you ? "You" : byline.person.name}
      </span>
      {byline.byAssistant && (
        <span className="bp-quote-via">
          <SparkleGlyph size={10} />
          via assistant
        </span>
      )}
    </p>
  );
}

/**
 * A touch screen's actions for one highlight, led by Open in book, in a sheet over the page rather than in its card, whose
 * 3D turn would otherwise be what a fixed sheet measures itself against. Quote card and Delete go
 * through `onLeave`, which runs them once the sheet has gone, so neither fights its return of focus.
 * A recolour, Only me or Everyone closes it too, so it never shows a choice the card has moved on
 * from; a club ticks with it open, so several can be picked.
 */
export function ActionsSheet({
  sheet: { highlight, quoteCard, own, audience },
  recoloring,
  closing,
  onDismiss,
  onClosed,
  onLeave,
  onDelete,
  onRecolor,
  onAudience,
}: {
  sheet: SheetRequest;
  recoloring: boolean;
  closing: boolean;
  onDismiss: () => void;
  onClosed: () => void;
  /** Closes the sheet, then runs `then` (none for a recolour, which has nothing left to do). */
  onLeave: (then?: () => void) => void;
  onDelete: (h: Highlight) => void;
  onRecolor: (h: Highlight, color: HighlightColor) => void;
  onAudience: CardActions["onAudience"];
}) {
  const noText = highlight.text === null;
  // The sheet keeps its ticks while clubs combine; the card's own value catches up once saved.
  const [picked, setPicked] = useState(audience?.value);
  return (
    <Sheet
      label="Highlight actions"
      testId="highlight-actions-sheet"
      compact
      closing={closing}
      onDismiss={onDismiss}
      onClosed={onClosed}
    >
      <div className="hl-sheet">
        {highlight.anchor && (
          <ButtonLink
            to={readerDeepLink(highlight.bookUuid, highlight.anchor)}
            variant="ghost"
            data-testid="highlight-sheet-open"
          >
            Open in book
          </ButtonLink>
        )}
        <Button
          variant="ghost"
          disabled={noText}
          onClick={() => onLeave(quoteCard)}
        >
          Quote card
        </Button>
        <CopyButton
          text={highlight.text ?? ""}
          label="Copy"
          testId="highlight-sheet-copy"
          disabled={noText}
        />
        {own && (
          <>
            {/* biome-ignore lint/a11y/useSemanticElements: a fieldset brings a border and min-width the chips never reset */}
            <div
              className="hl-sheet-colours"
              role="group"
              aria-label="Recolour"
            >
              <ColorChips
                active={highlight.color}
                disabled={recoloring}
                name={(swatch) => `Recolour ${swatch}`}
                onPick={(swatch) => {
                  onRecolor(highlight, swatch);
                  onLeave();
                }}
              />
            </div>
            {audience && (
              <AudienceList
                options={audience.options}
                value={picked ?? audience.value}
                onChange={(next, ticked) => {
                  setPicked(next);
                  onAudience(highlight, next, setPicked);
                  // A club ticks among others; Only me and Everyone are the whole answer.
                  if (ticked.audience !== "club") onLeave();
                }}
              />
            )}
            <Button
              variant="danger"
              onClick={() => onLeave(() => onDelete(highlight))}
            >
              Delete
            </Button>
          </>
        )}
      </div>
    </Sheet>
  );
}
