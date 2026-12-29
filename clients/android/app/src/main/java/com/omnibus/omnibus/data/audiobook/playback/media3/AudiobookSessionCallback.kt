package com.omnibus.omnibus.data.audiobook.playback.media3

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.IntentCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.audiobook.playback.AudiobookController
import com.omnibus.omnibus.data.audiobook.playback.NowPlaying
import com.omnibus.omnibus.data.audiobook.playback.RemoteTransport

/**
 * Exposes discovery and transport for the audiobook on the phone, including Android Auto's empty browse root.
 */
@OptIn(UnstableApi::class)
internal class AudiobookSessionCallback(
    private val player: ChapterForwardingPlayer,
    private val audiobookController: () -> AudiobookController,
) : MediaLibrarySession.Callback {

    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
        val isAuto = session.isAutoCompanionController(controller)
        val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
            .add(SKIP_BACK).add(SKIP_FORWARD)
        val verifiedAuto = isAuto && controller.isPackageNameVerified
        if (controller.isTrusted || session.isMediaNotificationController(controller) || verifiedAuto) {
            commands.add(PREVIOUS_CHAPTER).add(NEXT_CHAPTER)
        }
        val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
        if (isAuto) {
            playerCommands.remove(Player.COMMAND_SET_MEDIA_ITEM).remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
        }
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            .setAvailableSessionCommands(commands.build())
            .setAvailablePlayerCommands(playerCommands.build())
            .build()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPlayerCommandRequest(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        playerCommand: Int,
    ): Int = if (playerCommand == Player.COMMAND_PLAY_PAUSE && session.isAutoCompanionController(controller) &&
        player.mediaItemCount == 0 && audiobookController().state.value.book == null
    ) {
        SessionResult.RESULT_ERROR_INVALID_STATE
    } else {
        SessionResult.RESULT_SUCCESS
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(ROOT, params))

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = Futures.immediateFuture(
        if (parentId == ROOT.mediaId) LibraryResult.ofItemList(emptyList(), params)
        else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE),
    )

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle,
    ): ListenableFuture<SessionResult> {
        when (customCommand.customAction) {
            SKIP_BACK_ACTION -> player.remoteMove(RemoteTransport.SkipBackward)
            SKIP_FORWARD_ACTION -> player.remoteMove(RemoteTransport.SkipForward)
            PREVIOUS_CHAPTER.customAction -> audiobookController().previousChapter()
            NEXT_CHAPTER.customAction -> audiobookController().nextChapter()
            else -> return super.onCustomCommand(session, controller, customCommand, args)
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
    ): Boolean {
        val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
        val transport = RemoteTransport.forMediaKey(key.keyCode) ?: return false
        if (RemoteTransport.actsOn(key.action, key.repeatCount)) player.remoteMove(transport)
        return true
    }

    companion object {
        const val SKIP_BACK_ACTION = "com.omnibus.omnibus.audiobook.SKIP_BACK"
        const val SKIP_FORWARD_ACTION = "com.omnibus.omnibus.audiobook.SKIP_FORWARD"
        val SKIP_BACK = SessionCommand(SKIP_BACK_ACTION, Bundle.EMPTY)
        val SKIP_FORWARD = SessionCommand(SKIP_FORWARD_ACTION, Bundle.EMPTY)
        val PREVIOUS_CHAPTER = SessionCommand("com.omnibus.omnibus.audiobook.PREVIOUS_CHAPTER", Bundle.EMPTY)
        val NEXT_CHAPTER = SessionCommand("com.omnibus.omnibus.audiobook.NEXT_CHAPTER", Bundle.EMPTY)

        private val ROOT = MediaItem.Builder()
            .setMediaId("omnibus-playback-root")
            .setMediaMetadata(MediaMetadata.Builder().setIsBrowsable(true).setIsPlayable(false).build())
            .build()

        /** Playback preferences for the car and platform session. Chapter actions can fall back to overflow. */
        fun buttons(context: Context, nowPlaying: NowPlaying?): List<CommandButton> = buildList {
            val chapter = nowPlaying?.chapterIndex
            if (chapter != null) {
                add(
                    CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                        .setCustomIconResId(R.drawable.ic_audiobook_player_previous_chapter)
                        .setDisplayName(context.getString(R.string.audiobook_previous_chapter))
                        .setSessionCommand(PREVIOUS_CHAPTER)
                        .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
                        .build(),
                )
            }
            add(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15)
                    .setCustomIconResId(R.drawable.ic_audiobook_player_back_15)
                    .setDisplayName(context.getString(R.string.audiobook_playback_back_15))
                    .setSessionCommand(SKIP_BACK)
                    .setSlots(CommandButton.SLOT_BACK)
                    .build(),
            )
            add(
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30)
                    .setCustomIconResId(R.drawable.ic_audiobook_player_forward_30)
                    .setDisplayName(context.getString(R.string.audiobook_playback_forward_30))
                    .setSessionCommand(SKIP_FORWARD)
                    .setSlots(CommandButton.SLOT_FORWARD)
                    .build(),
            )
            if (chapter != null && chapter < nowPlaying.chapters.lastIndex) {
                add(
                    CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                        .setCustomIconResId(R.drawable.ic_audiobook_player_next_chapter)
                        .setDisplayName(context.getString(R.string.audiobook_next_chapter))
                        .setSessionCommand(NEXT_CHAPTER)
                        .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
                        .build(),
                )
            }
        }
    }
}
