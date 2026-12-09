package com.omnibus.omnibus.feature.bookdetail.reviews.all

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.bookdetail.reviews.HouseholdReviews
import com.omnibus.omnibus.feature.bookdetail.reviews.HouseholdReviewsUIState
import com.omnibus.omnibus.feature.bookdetail.reviews.HouseholdReviewsViewModel
import com.omnibus.omnibus.feature.bookdetail.reviews.ReviewsTabModel
import com.omnibus.omnibus.feature.bookdetail.reviews.StageRatingModel
import com.omnibus.omnibus.ui.components.LoadingStateView
import com.omnibus.omnibus.ui.components.OmnibusBackButton
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing

/** The full list of the household's reviews of the book with [uuid], opened from the Reviews tab's See all. */
@Composable
fun HouseholdReviewsScreen(uuid: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel = hiltViewModel<HouseholdReviewsViewModel, HouseholdReviewsViewModel.Factory>(
        key = "household-reviews-$uuid",
        creationCallback = { it.create(uuid) },
    )
    // The list may be the first screen restored after a process death, so it asks for the reviews itself.
    LaunchedEffect(viewModel) { viewModel.reload(0) }
    val state by viewModel.uiState.collectAsState()
    HouseholdReviewsScreenContent(
        state = state,
        onBack = onBack,
        onReveal = viewModel::reveal,
        onRetry = viewModel::retry,
        modifier = modifier,
    )
}

/**
 * The full list for [state]: a back header, then the household's reviews stacked at full width, scrolling. While the
 * reviews load it shows a loading view, and a book nobody else has reviewed shows the empty message, never a blank page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HouseholdReviewsScreenContent(
    state: HouseholdReviewsUIState,
    onBack: () -> Unit,
    onReveal: (Long) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = OmnibusTheme.palette
    val hidden = state.tab == ReviewsTabModel.Hidden
    Column(modifier.fillMaxSize().background(palette.bg0)) {
        TopAppBar(
            title = {},
            navigationIcon = { OmnibusBackButton(onClick = onBack) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = palette.bg0,
                scrolledContainerColor = palette.bg0,
                navigationIconContentColor = palette.ink0,
            ),
        )
        if (hidden && state.stage == StageRatingModel.Checking) {
            LoadingStateView(label = stringResource(R.string.book_detail_reviews_loading), modifier = Modifier.weight(1f))
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = Spacing.screen, end = Spacing.screen, bottom = 32.dp),
            ) {
                HouseholdReviews(
                    // Hidden once the reviews are known means nobody else has reviewed the book.
                    model = if (hidden) ReviewsTabModel.Empty else state.tab,
                    tint = palette.accent,
                    nowMillis = state.nowMillis,
                    onReveal = onReveal,
                    onRetry = onRetry,
                )
            }
        }
    }
}
