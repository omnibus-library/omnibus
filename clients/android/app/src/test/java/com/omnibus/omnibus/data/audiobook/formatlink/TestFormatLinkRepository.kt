package com.omnibus.omnibus.data.audiobook.formatlink

import com.omnibus.omnibus.testing.unscripted

/** In-memory [FormatLinkRepository] for consumers' tests. Each call is recorded, then answered by its lambda. */
class TestFormatLinkRepository : FormatLinkRepository {

    /** How many times the alignment was read. */
    var reads = 0
        private set

    /** The choice of each confirm, in call order. */
    val confirms = mutableListOf<LinkChoice>()

    /** How many times the link was removed. */
    var unlinks = 0
        private set

    /** The setting of each follow change, in call order. */
    val follows = mutableListOf<Boolean>()

    var onRead: suspend () -> BookAlignmentResult = { unscripted("getAlignment") }
    var onConfirm: suspend (LinkChoice) -> FormatLinkWriteResult = { unscripted("confirmLink") }
    var onUnlink: suspend () -> FormatLinkWriteResult = { unscripted("unlink") }
    var onFollow: suspend (Boolean) -> FormatLinkWriteResult = { unscripted("setFollow") }

    override suspend fun getAlignment(bookUuid: String): BookAlignmentResult {
        reads++
        return onRead()
    }

    override suspend fun confirmLink(bookUuid: String, choice: LinkChoice): FormatLinkWriteResult {
        confirms += choice
        return onConfirm(choice)
    }

    override suspend fun unlink(bookUuid: String): FormatLinkWriteResult {
        unlinks++
        return onUnlink()
    }

    override suspend fun setFollow(bookUuid: String, enabled: Boolean): FormatLinkWriteResult {
        follows += enabled
        return onFollow(enabled)
    }
}
