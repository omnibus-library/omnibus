package com.omnibus.omnibus.data.wishlist.remote

import com.omnibus.omnibus.data.library.remote.BookDto
import com.omnibus.omnibus.data.wishlist.WantedBook
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** The part of a `GET api/wishlists` row the Home widget reads. A book the library holds in any format has holdings. */
@Serializable
internal data class WishlistBookDto(
    val book: BookDto,
    val holdings: List<JsonElement> = emptyList(),
) {
    fun toDomain(): WantedBook = WantedBook(book = book.toDomain(), arrived = holdings.isNotEmpty())
}
