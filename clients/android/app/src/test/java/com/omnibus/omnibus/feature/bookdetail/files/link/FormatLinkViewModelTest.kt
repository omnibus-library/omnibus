package com.omnibus.omnibus.feature.bookdetail.files.link

import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignmentResult
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLink
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkError
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkWriteResult
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import com.omnibus.omnibus.data.audiobook.formatlink.TestFormatLinkRepository
import com.omnibus.omnibus.data.audiobook.formatlink.randomAlignedAudioFile
import com.omnibus.omnibus.data.audiobook.formatlink.randomBookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.randomFormatLink
import com.omnibus.omnibus.data.audiobook.formatlink.randomFormatLinkRefusal
import com.omnibus.omnibus.data.network.TestConnectivityMonitor
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class FormatLinkViewModelTest : DescribeSpec({

    beforeSpec { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    afterSpec { Dispatchers.resetMain() }

    val narrator = randomAlignedAudioFile(id = 1)
    val cast = randomAlignedAudioFile(id = 2)

    /** A server holding one book: a confirm, an unlink and a follow change are kept, and the next read shows them. */
    class Server(link: FormatLink? = null, val twoFiles: Boolean = true) {
        var book: BookAlignment =
            randomBookAlignment(audioFiles = if (twoFiles) listOf(narrator, cast) else listOf(narrator), link = link)
        val online = TestConnectivityMonitor(online = true)
        val repository = TestFormatLinkRepository().apply {
            onRead = { BookAlignmentResult.Success(book) }
            onConfirm = {
                book = book.copy(link = FormatLink(it, stale = false, follow = book.link?.follow ?: true, syncPoints = 0))
                FormatLinkWriteResult.Saved
            }
            onUnlink = {
                book = book.copy(link = null)
                FormatLinkWriteResult.Saved
            }
            onFollow = {
                book = book.copy(link = book.link?.copy(follow = it))
                FormatLinkWriteResult.Saved
            }
        }
        val viewModel = FormatLinkViewModel(randomString(), repository, online).apply { load() }
        val state get() = viewModel.uiState.value

        fun opened() = apply { viewModel.open() }
    }

    fun refused(error: FormatLinkError = randomFormatLinkRefusal()) = FormatLinkWriteResult.Failed(error)

    describe("the row") {
        it("follows the link the server holds") {
            Server().state.row shouldBe LinkRowState.Offer
            Server(randomFormatLink()).state.row shouldBe LinkRowState.Linked
            Server(randomFormatLink(stale = true)).state.row shouldBe LinkRowState.Check
        }

        it("keeps what it said when a later read fails") {
            val server = Server(randomFormatLink())
            server.repository.onRead = { BookAlignmentResult.Failed(FormatLinkError.Unreachable) }
            server.viewModel.load()
            server.state.row shouldBe LinkRowState.Linked
        }
    }

    describe("opening the sheet") {
        it("shows the saved choice, and changes nothing by being closed") {
            val server = Server(randomFormatLink(LinkChoice.Narration(cast.id))).opened()
            server.state.choice shouldBe LinkChoice.Narration(cast.id)
            server.viewModel.requestClose()
            server.state.closing shouldBe true
            server.viewModel.closed()
            server.state.open shouldBe false
            server.repository.confirms shouldBe emptyList()
        }

        it("shows neither a link nor an error while the first read runs") {
            val answer = CompletableDeferred<BookAlignmentResult>()
            val repository = TestFormatLinkRepository().apply { onRead = { answer.await() } }
            val viewModel = FormatLinkViewModel(randomString(), repository, TestConnectivityMonitor(online = true))
            viewModel.open()
            viewModel.uiState.value.run {
                alignment.shouldBeNull()
                loadFailed shouldBe false
                canChange shouldBe false
            }
            answer.complete(BookAlignmentResult.Success(randomBookAlignment()))
            viewModel.uiState.value.canChange shouldBe true
        }

        it("offers a retry when the read fails, which brings the sheet back") {
            val repository = TestFormatLinkRepository().apply {
                onRead = { BookAlignmentResult.Failed(randomFormatLinkRefusal()) }
            }
            val viewModel = FormatLinkViewModel(randomString(), repository, TestConnectivityMonitor(online = true))
            viewModel.open()
            viewModel.uiState.value.loadFailed shouldBe true
            viewModel.confirm()
            repository.confirms shouldBe emptyList()

            repository.onRead = { BookAlignmentResult.Success(randomBookAlignment()) }
            viewModel.load()
            viewModel.uiState.value.loadFailed shouldBe false
            viewModel.uiState.value.canChange shouldBe true
        }
    }

    describe("the choice") {
        it("starts narrations on the first file when none is saved, or the saved one is gone") {
            val unsaved = Server().opened()
            unsaved.viewModel.pickNarrations()
            unsaved.state.choice shouldBe LinkChoice.Narration(narrator.id)

            Server(randomFormatLink(LinkChoice.Narration(99))).opened().state.choice shouldBe
                LinkChoice.Narration(narrator.id)
        }

        it("goes back to the saved narration from a sequence") {
            val server = Server(randomFormatLink(LinkChoice.Narration(cast.id))).opened()
            server.viewModel.pickSequence()
            server.state.choiceChanged shouldBe true
            server.viewModel.pickNarrations()
            server.state.choice shouldBe LinkChoice.Narration(cast.id)
            server.state.choiceChanged shouldBe false
        }

        it("outlives a read that lands behind the sheet, unless its file went") {
            val server = Server().opened()
            server.viewModel.pickNarration(cast.id)
            server.viewModel.load()
            server.state.choice shouldBe LinkChoice.Narration(cast.id)

            server.book = server.book.copy(audioFiles = listOf(narrator, randomAlignedAudioFile(id = 3)))
            server.viewModel.load()
            server.state.choice shouldBe LinkChoice.Sequence
        }
    }

    describe("confirming") {
        it("saves the choice on the sheet, closes it and turns the row") {
            val server = Server().opened()
            server.viewModel.pickNarration(cast.id)
            server.viewModel.confirm()
            server.repository.confirms shouldBe listOf(LinkChoice.Narration(cast.id))
            server.state.row shouldBe LinkRowState.Linked
            server.state.closing shouldBe true
            server.viewModel.closed()
            server.state.follow shouldBe true
        }

        it("sends a sequence for a one-file book, whatever was saved") {
            val server = Server(randomFormatLink(LinkChoice.Narration(narrator.id)), twoFiles = false).opened()
            server.viewModel.confirm()
            server.repository.confirms shouldBe listOf(LinkChoice.Sequence)
        }

        it("runs once, and holds the sheet open while it runs") {
            val answer = CompletableDeferred<FormatLinkWriteResult>()
            val server = Server(randomFormatLink()).opened()
            server.repository.onConfirm = { answer.await() }
            server.viewModel.confirm()
            server.state.saving shouldBe LinkAction.Confirm

            server.viewModel.confirm()
            server.viewModel.setFollow(!server.state.follow!!)
            server.viewModel.askToUnlink()
            server.viewModel.requestClose()
            server.repository.confirms.size shouldBe 1
            server.repository.follows shouldBe emptyList()
            server.state.run {
                askingUnlink shouldBe false
                closing shouldBe false
            }
            answer.complete(FormatLinkWriteResult.Saved)
            server.state.closing shouldBe true
        }

        it("keeps the sheet, the choice and the reason when it fails") {
            checkAll(
                Exhaustive.of(
                    FormatLinkError.Unreachable to LinkFailureReason.NoAnswer,
                    FormatLinkError.NoServer to LinkFailureReason.NoAnswer,
                    FormatLinkError.Rejected to LinkFailureReason.BookChanged,
                    FormatLinkError.BookNotFound to LinkFailureReason.BookChanged,
                    FormatLinkError.Conflict to LinkFailureReason.BookChanged,
                    FormatLinkError.SessionExpired to LinkFailureReason.Other,
                    FormatLinkError.UnexpectedResponse to LinkFailureReason.Other,
                    randomFormatLinkRefusal() to LinkFailureReason.Other,
                ),
            ) { (error, reason) ->
                val server = Server().opened()
                server.repository.onConfirm = { refused(error) }
                server.viewModel.pickNarration(cast.id)
                server.viewModel.confirm()
                server.state.run {
                    open shouldBe true
                    closing shouldBe false
                    saving.shouldBeNull()
                    choice shouldBe LinkChoice.Narration(cast.id)
                    failure shouldBe LinkFailure(LinkAction.Confirm, reason)
                    row shouldBe LinkRowState.Offer
                }
            }
        }

        it("drops a read that began before it, and reads again after") {
            val early = CompletableDeferred<BookAlignmentResult>()
            val server = Server().opened()
            val before = server.book
            server.repository.onRead = { early.await() }
            server.viewModel.load()
            server.repository.onRead = { BookAlignmentResult.Success(server.book) }
            server.viewModel.confirm()
            early.complete(BookAlignmentResult.Success(before))
            server.state.row shouldBe LinkRowState.Linked
        }

        it("leaves nothing of the old preview for the next open when the read after it fails") {
            val server = Server().opened()
            server.repository.onRead = { BookAlignmentResult.Failed(FormatLinkError.Unreachable) }
            server.viewModel.confirm()
            server.viewModel.closed()
            server.state.alignment.shouldBeNull()
            server.state.row shouldBe LinkRowState.Linked
        }
    }

    describe("unlinking") {
        it("asks first, and keeps the link when the reader says so") {
            val server = Server(randomFormatLink()).opened()
            server.viewModel.unlink()
            server.repository.unlinks shouldBe 0
            server.viewModel.askToUnlink()
            server.state.askingUnlink shouldBe true
            server.viewModel.keepLinked()
            server.state.askingUnlink shouldBe false
            server.repository.unlinks shouldBe 0
        }

        it("closes the sheet and turns the row back") {
            val server = Server(randomFormatLink()).opened()
            server.viewModel.askToUnlink()
            server.viewModel.unlink()
            server.state.row shouldBe LinkRowState.Offer
            server.state.closing shouldBe true
            // The question stays until the sheet has gone, so the body doesn't flash past behind it.
            server.state.askingUnlink shouldBe true
            server.viewModel.closed()
            server.state.askingUnlink shouldBe false
        }

        it("stays open with the reason, still linked, when it fails") {
            val server = Server(randomFormatLink()).opened()
            server.repository.onUnlink = { refused(FormatLinkError.Unreachable) }
            server.viewModel.askToUnlink()
            server.viewModel.unlink()
            server.state.run {
                open shouldBe true
                closing shouldBe false
                askingUnlink shouldBe true
                failure shouldBe LinkFailure(LinkAction.Unlink, LinkFailureReason.NoAnswer)
                row shouldBe LinkRowState.Linked
            }
        }

        it("is not offered without a link") {
            val server = Server().opened()
            server.viewModel.askToUnlink()
            server.state.askingUnlink shouldBe false
        }
    }

    describe("following") {
        it("shows the new setting while it saves, and takes no other change meanwhile") {
            val answer = CompletableDeferred<FormatLinkWriteResult>()
            val server = Server(randomFormatLink(follow = true)).opened()
            server.repository.onFollow = {
                server.book = server.book.copy(link = server.book.link?.copy(follow = it))
                answer.await()
            }
            server.viewModel.setFollow(false)
            server.state.follow shouldBe false
            server.viewModel.setFollow(true)
            server.repository.follows shouldBe listOf(false)

            answer.complete(FormatLinkWriteResult.Saved)
            server.state.follow shouldBe false
            server.state.canChange shouldBe true
            server.state.row shouldBe LinkRowState.Linked
        }

        it("goes back with the reason when it fails") {
            val server = Server(randomFormatLink(follow = true)).opened()
            server.repository.onFollow = { refused() }
            server.viewModel.setFollow(false)
            server.state.follow shouldBe true
            server.state.failure shouldBe LinkFailure(LinkAction.Follow, LinkFailureReason.Other)
        }

        it("has no switch without a link, or while it is stale") {
            Server().opened().state.follow.shouldBeNull()
            Server(randomFormatLink(stale = true)).opened().state.follow.shouldBeNull()
        }
    }

    describe("offline") {
        it("takes no change, and takes them again on return with the choice kept") {
            val server = Server(randomFormatLink(follow = true)).opened()
            server.viewModel.pickNarration(cast.id)
            server.online.isOnline.value = false
            server.state.canChange shouldBe false
            server.viewModel.confirm()
            server.viewModel.setFollow(false)
            server.viewModel.askToUnlink()
            server.repository.run {
                confirms shouldBe emptyList()
                follows shouldBe emptyList()
            }
            server.state.askingUnlink shouldBe false

            server.online.isOnline.value = true
            server.state.canChange shouldBe true
            server.state.choice shouldBe LinkChoice.Narration(cast.id)
            server.repository.confirms shouldBe emptyList()
        }

        it("reads again on return after a read that failed") {
            val online = TestConnectivityMonitor(online = false)
            val repository = TestFormatLinkRepository().apply {
                onRead = { BookAlignmentResult.Failed(FormatLinkError.Unreachable) }
            }
            val viewModel = FormatLinkViewModel(randomString(), repository, online).apply { load() }
            viewModel.uiState.value.row shouldBe LinkRowState.Offer
            repository.onRead = { BookAlignmentResult.Success(randomBookAlignment(link = randomFormatLink())) }
            online.isOnline.value = true
            viewModel.uiState.value.row shouldBe LinkRowState.Linked
        }
    }

    describe("closing with a changed choice") {
        it("asks first, and keeps the choice when the reader stays") {
            val server = Server().opened()
            server.viewModel.pickNarrations()
            server.viewModel.requestClose()
            server.state.confirmingDiscard shouldBe true
            server.state.closing shouldBe false
            server.viewModel.keepChoosing()
            server.state.confirmingDiscard shouldBe false
            server.state.choice shouldBe LinkChoice.Narration(narrator.id)
        }

        it("drops it on discard, so the next open starts on the saved one") {
            val server = Server().opened()
            server.viewModel.pickNarrations()
            server.viewModel.requestClose()
            server.viewModel.discard()
            server.state.closing shouldBe true
            server.viewModel.closed()
            server.opened().state.choice shouldBe LinkChoice.Sequence
            server.state.choiceChanged shouldBe false
        }

        it("doesn't ask once the choice is back where it was") {
            val server = Server().opened()
            server.viewModel.pickNarrations()
            server.viewModel.pickSequence()
            server.viewModel.requestClose()
            server.state.closing shouldBe true
        }
    }
})
