import { useRef, useState } from "react";
import type { OtherReview } from "../../api";
import { classes } from "../../classes";
import { fmtStars } from "../../components/StarRating/stars";
import { UserAvatar } from "../../components/UserAvatar/UserAvatar";
import { formatLongDate } from "../../format";
import { MiniStars } from "./MiniStars";
import { RenderedMarkdown } from "./RenderedMarkdown";
import { spoilerVeiled } from "./reviews";
import { useClampOverflow } from "./useClampOverflow";

/** One household reader: who, when, their stars and then their text, a spoiler's behind a reveal; "Rated only" when they wrote nothing. */
function HouseholdCard({
  review,
  finished,
}: {
  review: OtherReview;
  finished: boolean;
}) {
  const [revealed, setRevealed] = useState(false);
  const [expanded, setExpanded] = useState(false);
  const text = useRef<HTMLDivElement>(null);
  const { reader, stars, spoiler } = review;
  const md = review.bodyMd;
  const veiled = spoilerVeiled(spoiler, finished, revealed);
  const overflowing = useClampOverflow(
    text,
    md !== null && !veiled && !expanded,
    review.bodyHtml ?? md,
  );
  return (
    <article
      aria-label={`${reader.name}'s review`}
      className="bp-panel bp-entry bp-review-card"
      data-testid="review-card"
    >
      <UserAvatar
        user={reader}
        className="bp-avatar"
        photoClassName="bp-avatar-photo"
      />
      <div>
        <p className="bp-entry-meta">
          <strong>{reader.name}</strong> · {formatLongDate(review.updatedAt)}
          {spoiler && <span className="bp-spoiler-tag"> · spoilers</span>}
        </p>
        {stars !== null && (
          <p className="bp-review-score">
            <MiniStars stars={stars} />
            {fmtStars(stars)}
          </p>
        )}
        {md === null ? (
          <p className="bp-entry-text bp-rated-only">Rated only</p>
        ) : veiled ? (
          <div className="bp-review-veil" data-testid="review-spoiler-veil">
            <span>This review gives away the story.</span>
            <button
              type="button"
              className="bp-link-row"
              data-testid="review-spoiler-reveal"
              onClick={() => setRevealed(true)}
            >
              Show review
            </button>
          </div>
        ) : (
          <>
            <RenderedMarkdown
              html={review.bodyHtml}
              md={md}
              className={classes(
                "bp-entry-text bd-review-text",
                !expanded && "is-clamped",
              )}
              testId="review-text"
              ref={text}
            />
            {(overflowing || expanded) && (
              <button
                type="button"
                className="bp-link-row"
                data-testid="review-read-more"
                aria-expanded={expanded}
                onClick={() => setExpanded(!expanded)}
              >
                {expanded ? "Show less" : "Read more"}
              </button>
            )}
          </>
        )}
      </div>
    </article>
  );
}

/** A card for every other reader who rated or reviewed, in the server's order; a `row` is the one a phone scrolls sideways. */
export function OtherReviews({
  others,
  finished,
  row = false,
}: {
  others: OtherReview[];
  finished: boolean;
  row?: boolean;
}) {
  return (
    <ul
      className={classes("bp-review-list", row && "is-row")}
      // A row with nothing to press in it scrolls from the keyboard only once the row itself takes focus.
      tabIndex={row ? 0 : undefined}
      aria-label={row ? "Household reviews" : undefined}
      data-testid="other-reviews"
    >
      {others.map((review) => (
        <li key={review.reader.id}>
          <HouseholdCard review={review} finished={finished} />
        </li>
      ))}
    </ul>
  );
}
