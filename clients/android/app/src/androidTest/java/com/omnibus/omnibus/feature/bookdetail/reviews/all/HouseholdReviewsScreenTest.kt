package com.omnibus.omnibus.feature.bookdetail.reviews.all

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.bookdetail.detailText
import com.omnibus.omnibus.feature.bookdetail.reviews.HouseholdReviewsUIState
import com.omnibus.omnibus.feature.bookdetail.reviews.ReviewsTabModel
import com.omnibus.omnibus.feature.bookdetail.reviews.StageRatingModel
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * The See all screen: what it shows while the reviews are not listed, and its back control.
 * HouseholdReviewsScreenScreenshotTest covers how the listed screen looks.
 */
class HouseholdReviewsScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val loading = HouseholdReviewsUIState(stage = StageRatingModel.Checking, tab = ReviewsTabModel.Hidden)

    /** The reviews loaded, and only the reader's own rating is there: the tab is hidden and the stage has an average. */
    private val loadedWithNoOthers =
        HouseholdReviewsUIState(stage = StageRatingModel.Average(4f, 4f, 1), tab = ReviewsTabModel.Hidden)

    private fun show(state: HouseholdReviewsUIState, onBack: () -> Unit = {}) = rule.setContent {
        OmnibusTheme(darkTheme = true) {
            HouseholdReviewsScreenContent(state, onBack, onReveal = {}, onRetry = {})
        }
    }

    @Test
    fun whileTheReviewsLoadTheScreenShowsTheLoadingView() {
        show(loading)

        rule.onNodeWithText(detailText(R.string.book_detail_reviews_loading)).assertIsDisplayed()
    }

    @Test
    fun aLoadedBookWithNoOtherReviewsIsNotBlank() {
        show(loadedWithNoOthers)

        rule.onNodeWithText(detailText(R.string.book_detail_reviews_empty_title)).assertIsDisplayed()
    }

    @Test
    fun aLoadedBookWithNoOtherReviewsShowsNoLoadingView() {
        show(loadedWithNoOthers)

        rule.onAllNodesWithText(detailText(R.string.book_detail_reviews_loading)).assertCountEquals(0)
    }

    @Test
    fun theBackControlCallsOnBackOnce() {
        var backs = 0
        show(loading, onBack = { backs++ })

        rule.onNodeWithContentDescription(detailText(R.string.navigation_back)).performClick()

        assertEquals(1, backs)
    }
}
