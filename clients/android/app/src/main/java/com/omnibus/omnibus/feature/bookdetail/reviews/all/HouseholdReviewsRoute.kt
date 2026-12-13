package com.omnibus.omnibus.feature.bookdetail.reviews.all

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Every household review of one book, pushed on the stack of the book page that asked.
 *
 * @property uuid The book's stable identity, as [com.omnibus.omnibus.data.library.Book.uuid].
 */
@Serializable
data class HouseholdReviewsRoute(val uuid: String) : NavKey
