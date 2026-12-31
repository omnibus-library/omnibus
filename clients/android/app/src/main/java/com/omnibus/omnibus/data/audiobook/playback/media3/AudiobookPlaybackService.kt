package com.omnibus.omnibus.data.audiobook.playback.media3

import android.app.PendingIntent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.audiobook.playback.AudiobookController
import com.omnibus.omnibus.data.audiobook.playback.RemotePressFilter
import com.omnibus.omnibus.data.library.MAX_CONTINUE_CARDS
import com.omnibus.omnibus.di.TimeSource
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Owns the single audiobook player and session shared by the phone, Android Auto, and other system media controls.
 * Media3 manages the service's foreground state from the player's state.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class AudiobookPlaybackService : MediaLibraryService() {

    @Inject lateinit var playerFactory: AudiobookPlayerFactory
    @Inject lateinit var bridge: PlaybackServiceBridge

    /** Lazy, because the controller connects to this service. */
    @Inject lateinit var controller: Lazy<AudiobookController>

    @Inject lateinit var timeSource: TimeSource

    @Inject internal lateinit var continueListening: CarContinueListening

    private var player: ChapterForwardingPlayer? = null
    private var session: MediaLibrarySession? = null
    private var browseBookUuid: String? = null

    override fun onCreate() {
        super.onCreate() // Hilt injects here.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelName(R.string.audiobook_playback_notification_channel)
                .build(),
        )
        val exo = playerFactory.createPlayer()
        val forwarding = ChapterForwardingPlayer(exo, bridge, RemotePressFilter(timeSource), ::selectCarBook) {
            controller.get().play()
        }
        val builder = MediaLibrarySession.Builder(
            this, forwarding, AudiobookSessionCallback(forwarding, continueListening, controller::get),
        )
            .setLibraryErrorReplicationMode(MediaLibrarySession.LIBRARY_ERROR_REPLICATION_MODE_NONE)
            .setMediaButtonPreferences(AudiobookSessionCallback.buttons(this, bridge.nowPlaying))
            .setBitmapLoader(
                CacheBitmapLoader(
                    DataSourceBitmapLoader.Builder(this).setMaximumOutputDimension(MAX_ARTWORK_PX).build(),
                ),
            )
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            builder.setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        val built = builder.build()
        forwarding.session = built
        player = forwarding
        session = built
        bridge.mediaSession = built
        bridge.attach(exo)
        bridge.addNowPlayingListener(::refreshTransportButtons)
        continueListening.observeAccount(::refreshContinueListening)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    private fun refreshTransportButtons() {
        val current = session ?: return
        val buttons = AudiobookSessionCallback.buttons(this, bridge.nowPlaying)
        if (current.mediaButtonPreferences != buttons) current.setMediaButtonPreferences(buttons)
        val bookUuid = bridge.nowPlaying?.bookUuid
        if (bookUuid != browseBookUuid) {
            browseBookUuid = bookUuid
            refreshContinueListening()
        }
    }

    private fun refreshContinueListening() {
        session?.notifyChildrenChanged(CarContinueListening.CONTINUE_ID, MAX_CONTINUE_CARDS, null)
    }

    private fun selectCarBook(selection: CarBookSelection) {
        val playback = controller.get()
        if (playback.state.value.book?.bookUuid != selection.bookUuid) {
            playback.load(selection.bookUuid, selection.bookFileId, positionSeconds = null, autoplay = false)
        }
    }

    override fun onDestroy() {
        bridge.removeNowPlayingListener(::refreshTransportButtons)
        continueListening.close()
        bridge.detach()
        bridge.mediaSession = null
        session?.release()
        player?.release()
        session = null
        player = null
        super.onDestroy()
    }

    companion object {
        /** The connection hint the app's own controller sends, so its commands aren't taken for system ones. */
        const val HINT_APP_CONTROLLER = "com.omnibus.omnibus.audiobook.APP_CONTROLLER"

        /** The largest artwork the session loads, in pixels on either side. */
        const val MAX_ARTWORK_PX = 1024
    }
}
