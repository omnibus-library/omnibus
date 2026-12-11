package com.omnibus.omnibus.feature.bookdetail.reviews.mine

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.reviews.Review
import com.omnibus.omnibus.screenshot.Shot

private val Tint = Color(0xFFB8864A)

private val LongText = List(4) {
    "The second act drags a little, but the ending pays off every thread the first act left hanging."
}.joinToString(" ")

/** No review yet: the unrated note, "Write a review" and no trash. */
@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardNew() {
    MyReviewShot(MyReviewModel.Known(null))
}

/** A spoiler review with private notes: the text and "Read your review", with no veil and no notes box. */
@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardWithNotes() {
    MyReviewShot(
        MyReviewModel.Known(
            review(rating = 4.5f, text = "Paragraph *one* of the review.\n\nParagraph two.", notes = "Only mine", spoiler = true),
        ),
    )
}

/** Text that fits in five lines, without private notes, has no "Read your review". */
@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardTextOnly() {
    MyReviewShot(MyReviewModel.Known(review(rating = 4f, text = "Just the text")))
}

/** Only private notes: the line saying so and "Read your review", with no prompt. */
@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardNotesOnly() {
    MyReviewShot(MyReviewModel.Known(review(notes = "private")))
}

/** Stars and nothing written: "You rated it 4" and "Write a review". */
@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardRatedUnwritten() {
    MyReviewShot(MyReviewModel.Known(review(rating = 4f)))
}

/** A text longer than five lines is cut with an ellipsis, above "Read your review". */
@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardLongPreview() {
    MyReviewShot(MyReviewModel.Known(review(rating = 4.5f, text = LongText)))
}

@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardLoading() {
    MyReviewShot(MyReviewModel.Unknown(UnknownReason.Loading))
}

@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardOffline() {
    MyReviewShot(MyReviewModel.Unknown(UnknownReason.Offline))
}

@PreviewTest
@PreviewLightDark
@Composable
fun MyReviewCardFailed() {
    MyReviewShot(MyReviewModel.Unknown(UnknownReason.Failed))
}

private fun review(rating: Float? = null, text: String? = null, notes: String? = null, spoiler: Boolean = false) =
    Review(0L, "", false, rating, text, notes, isSpoiler = spoiler, updatedAtMillis = null)

@Composable
private fun MyReviewShot(model: MyReviewModel) {
    Shot {
        MyReviewCard(model, Tint, onRate = {}, onDelete = {}, onCompose = {}, modifier = Modifier.fillMaxWidth(), reducedMotion = true)
    }
}
