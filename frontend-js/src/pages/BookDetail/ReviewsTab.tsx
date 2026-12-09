import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import type { BookDetail } from "../../api";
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

/** The reviews, with the journal beside them (after them on a phone). The tab keeps the composer so the reviews loading can't close it. */
export function ReviewsTab({
  book,
  rating,
}: {
  book: BookDetail;
  rating: MyRating;
}) {
  const [composing, setComposing] = useState(false);
  return (
    <>
      <div className="bp-reviews-journal">
        <Reviews book={book} rating={rating} />
        <Journal book={book} onCompose={() => setComposing(true)} />
      </div>
      {composing && (
        <NewJournalEntryModal
          uuid={book.uuid}
          onClose={() => setComposing(false)}
        />
      )}
    </>
  );
}

/** Your review, then a card for every household reader who rated or reviewed the book. */
function Reviews({ book, rating }: { book: BookDetail; rating: MyRating }) {
  const reviews = useQuery(reviewsQuery(book.uuid));
  // Unknown reads as not finished, so spoilers stay shut.
  const status = useQuery(readStatusQuery(book.uuid));
  const finished = status.data?.status === "finished";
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
  const count = data.others.length;
  const average = householdAverage(data.others);
  const nobody = count === 0;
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
          <div className="bp-section-head">
            <h2 id="bp-household-reviews-title">
              Household{" "}
              <span className="bp-count bp-household-count">{count}</span>
            </h2>
            <p className="bp-household-meta" data-testid="household-meta">
              {average !== null && <>★ {fmtStars(average)} · </>}
              {count} review{plural(count)}
            </p>
          </div>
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
