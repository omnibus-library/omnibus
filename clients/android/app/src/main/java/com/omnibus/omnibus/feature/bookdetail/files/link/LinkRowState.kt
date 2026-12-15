package com.omnibus.omnibus.feature.bookdetail.files.link

import com.omnibus.omnibus.data.audiobook.formatlink.FormatLink
import com.omnibus.omnibus.data.library.Book

/** What the Files tab's link row says. */
internal enum class LinkRowState {
    /** Offers to link. Also stands for a link that is still loading or can't be read, as the sheet is where that shows. */
    Offer,

    Linked,

    /** The audio files changed since the link was confirmed. */
    Check,
}

/** The row for a book's [link], which is null when the book has none or it isn't known. */
internal fun linkRowState(link: FormatLink?): LinkRowState = when {
    link == null -> LinkRowState.Offer
    link.stale -> LinkRowState.Check
    else -> LinkRowState.Linked
}

/** Whether [book]'s formats can be linked. The server can only measure an EPUB, so another ebook format doesn't count. */
internal fun offersLink(book: Book): Boolean = book.hasEpub && book.hasAudiobook
