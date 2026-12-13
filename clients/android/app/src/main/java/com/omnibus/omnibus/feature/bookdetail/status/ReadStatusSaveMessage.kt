package com.omnibus.omnibus.feature.bookdetail.status

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.omnibus.omnibus.feature.bookdetail.BookDetailMessage

/**
 * Posts the snackbar for a failed save, once per failure. [onShown] clears the failure, so a later failure posts
 * again. Recomposing with the same failure does nothing.
 */
@Composable
internal fun ReadStatusSaveMessage(
    failure: ReadStatusSaveFailure?,
    onShowMessage: (BookDetailMessage) -> Unit,
    onShown: () -> Unit,
) {
    val text = failure?.let { stringResource(it.message) }
    LaunchedEffect(failure) {
        if (text == null) return@LaunchedEffect
        onShowMessage(BookDetailMessage(text))
        onShown()
    }
}
