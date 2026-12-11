package com.omnibus.omnibus.feature.bookdetail.reviews.all

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.feature.bookdetail.reviews.HouseholdReviewsUIState
import com.omnibus.omnibus.feature.bookdetail.reviews.ReviewBody
import com.omnibus.omnibus.feature.bookdetail.reviews.ReviewEntry
import com.omnibus.omnibus.feature.bookdetail.reviews.ReviewsTabModel
import com.omnibus.omnibus.screenshot.Shot

// Instants are at noon UTC, so they fall on the same date in every zone the shots could be taken in.
/** 2025-11-01 12:00 UTC. */
private const val NOW_MILLIS = 1_761_998_400_000L

/** 2025-06-14 12:00 UTC. */
private const val JUN_14_2025 = 1_749_902_400_000L

/** The back header, then the heading with its count and average and three stacked reviews, one of them veiled. */
@PreviewTest
@PreviewLightDark
@Composable
fun HouseholdReviewsScreenListed() {
    val entries = listOf(
        entry(3, "Maren", date = JUN_14_2025, rating = 4.5f, markdown = "Loved it.", body = ReviewBody.Text),
        entry(5, "Jonas", rating = 3.5f, body = ReviewBody.RatedOnly),
        entry(7, "Priya", rating = 4f, markdown = "The butler did it.", body = ReviewBody.Text, veiled = true),
    )
    Shot {
        HouseholdReviewsScreenContent(
            state = HouseholdReviewsUIState(
                tab = ReviewsTabModel.Listed(count = entries.size, average = 4.0f, entries = entries, finished = false),
                nowMillis = NOW_MILLIS,
            ),
            onBack = {},
            onReveal = {},
            onRetry = {},
        )
    }
}

private fun entry(
    id: Long,
    name: String,
    date: Long? = null,
    rating: Float? = null,
    markdown: String? = null,
    body: ReviewBody = ReviewBody.None,
    veiled: Boolean = false,
) = ReviewEntry(
    userId = id,
    name = name,
    hasAvatar = false,
    dateMillis = date,
    rating = rating,
    markdown = markdown,
    body = body,
    veiled = veiled,
)
