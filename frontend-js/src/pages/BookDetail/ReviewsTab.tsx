import { useQuery } from "@tanstack/react-query";
import { type ReactNode, type Ref, useEffect, useRef, useState } from "react";
import type { BookDetail, BookUuid, OtherReview } from "../../api";
import { Loading, Stale } from "../../components/Loading/Loading";
import { fmtStars } from "../../components/StarRating/stars";
import { plural } from "../../format";
import { EmptyNote } from "./EmptyNote";
import { Journal } from "./Journal";
import { NewJournalEntryModal } from "./JournalComposer";
import { OtherReviews } from "./OtherReviews";
import { readStatusQuery, reviewsQuery } from "./queries";
import { ReviewCard } from "./ReviewCard";
import { householdAverage } from "./reviews";
import type { MyRating } from "./useMyRating";
import "./ReviewsTab.css";

/** Whether you have finished the book; unknown reads as not finished, so spoilers stay shut. */
function useFinished(uuid: BookUuid) {
  return useQuery(readStatusQuery(uuid)).data?.hasFinishedRead === true;
}

/** The reviews, with the journal beside them (after them on a phone). The tab keeps the composer so the reviews loading can't close it. */
export function ReviewsTab({
  book,
  rating,
  active = true,
}: {
  book: BookDetail;
  rating: MyRating;
  /** Whether this is the open tab; leaving it closes "See all", so a jump back lands on the reviews. */
  active?: boolean;
}) {
  const [composing, setComposing] = useState(false);
  // A view of this tab, not a route. The reviews stay mounted behind it, so a draft survives the trip.
  const [showAll, setShowAll] = useState(false);
  useEffect(() => {
    if (!active) setShowAll(false);
  }, [active]);
  const seeAll = useRef<HTMLButtonElement>(null);
  const returning = useRef(false);
  useEffect(() => {
    if (showAll || !returning.current) return;
    returning.current = false;
    seeAll.current?.focus();
  }, [showAll]);
  return (
    <>
      <div className="bp-reviews-journal" hidden={showAll}>
        <Reviews
          book={book}
          rating={rating}
          seeAllRef={seeAll}
          onSeeAll={() => setShowAll(true)}
        />
        <Journal book={book} onCompose={() => setComposing(true)} />
      </div>
      {showAll && (
        <AllHouseholdReviews
          book={book}
          onBack={() => {
            returning.current = true;
            setShowAll(false);
          }}
        />
      )}
      {composing && (
        <NewJournalEntryModal
          uuid={book.uuid}
          onClose={() => setComposing(false)}
        />
      )}
    </>
  );
}

/** The household's heading: the count, which a phone swaps for the average and the review count, then whatever `children` adds at the row's end. */
function HouseholdHeading({
  id,
  others,
  children,
}: {
  id: string;
  others: OtherReview[];
  children?: ReactNode;
}) {
  const count = others.length;
  const average = householdAverage(others);
  return (
    <div className="bp-section-head">
      <h2 id={id}>
        Household <span className="bp-count bp-household-count">{count}</span>
      </h2>
      <p className="bp-reviews-meta" data-testid="household-meta">
        {average !== null && (
          <>
            <span aria-hidden="true">★ </span>
            <span className="sr-only">Average </span>
            {fmtStars(average)} ·{" "}
          </>
        )}
        {count} review{plural(count)}
      </p>
      {children}
    </div>
  );
}

/** "See all" on a phone: every household review stacked full-width, with a back control that takes focus. */
function AllHouseholdReviews({
  book,
  onBack,
}: {
  book: BookDetail;
  onBack: () => void;
}) {
  const reviews = useQuery(reviewsQuery(book.uuid));
  const finished = useFinished(book.uuid);
  const back = useRef<HTMLButtonElement>(null);
  useEffect(() => back.current?.focus(), []);
  return (
    <section data-testid="reviews-all" aria-labelledby="bp-household-all-title">
      <button
        type="button"
        ref={back}
        className="bp-link-row bp-back"
        aria-label="Back to Reviews & Journal"
        data-testid="reviews-back"
        onClick={onBack}
      >
        <span aria-hidden="true">‹</span>
        Reviews & Journal
      </button>
      {reviews.data ? (
        <>
          <HouseholdHeading
            id="bp-household-all-title"
            others={reviews.data.others}
          />
          <OtherReviews others={reviews.data.others} finished={finished} />
        </>
      ) : (
        <Loading
          kind="section"
          className="start"
          label="Gathering the reviews"
        />
      )}
    </section>
  );
}

/** Your review, then a card for every household reader who rated or reviewed the book. */
function Reviews({
  book,
  rating,
  seeAllRef,
  onSeeAll,
}: {
  book: BookDetail;
  rating: MyRating;
  seeAllRef: Ref<HTMLButtonElement>;
  onSeeAll: () => void;
}) {
  const reviews = useQuery(reviewsQuery(book.uuid));
  const finished = useFinished(book.uuid);
  const data = reviews.data;
  if (!data) {
    return reviews.isError ? (
      <div className="bd-journal-empty card" data-testid="reviews-error">
        <p className="mono">
          The reviews didn’t load — try reopening the book.
        </p>
      </div>
    ) : (
      <Loading
        kind="section"
        className="start"
        testId="reviews-loading"
        label="Gathering the reviews"
      />
    );
  }
  const nobody = data.others.length === 0;
  return (
    <div className="bp-reviews" data-testid="reviews-section">
      <ReviewCard
        uuid={book.uuid}
        title={book.title}
        mine={data.mine}
        rating={rating}
      />
      {nobody ? (
        <EmptyNote heading="h2" title="No ratings or reviews yet">
          Nobody in your household has rated or reviewed this book.
        </EmptyNote>
      ) : (
        <section aria-labelledby="bp-household-reviews-title">
          <HouseholdHeading
            id="bp-household-reviews-title"
            others={data.others}
          >
            <button
              type="button"
              ref={seeAllRef}
              className="bp-link-row bp-see-all"
              data-testid="reviews-see-all"
              onClick={onSeeAll}
            >
              See all
            </button>
          </HouseholdHeading>
          {/* A write's follow-up read moves the others, so they dim while it runs. */}
          <Stale stale={reviews.isFetching}>
            <OtherReviews others={data.others} finished={finished} row />
          </Stale>
        </section>
      )}
      {reviews.isRefetchError && (
        <p
          className="bp-quiet"
          role="status"
          data-testid="reviews-refresh-failed"
        >
          Couldn’t refresh the other readers’ ratings — reopen the book to see
          them.
        </p>
      )}
    </div>
  );
}
