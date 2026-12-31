package com.omnibus.omnibus.data.audiobook.playback.media3

import android.Manifest
import android.app.NotificationManager
import android.content.ComponentName
import android.media.browse.MediaBrowser as PlatformBrowser
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.audiobook.playback.Chapter
import com.omnibus.omnibus.data.audiobook.playback.NowPlaying
import com.omnibus.omnibus.data.audiobook.playback.NowPlayingImage
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import android.media.MediaMetadata as PlatformMetadata
import android.media.session.MediaController as PlatformController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The media session service on the device (R2, R15–R17). Each test connects its own controller with the app's hint,
 * which starts the service, and releases it at the end. The fixture book is 130 seconds in three parts, with chapters at
 * 0, 60 and 110 seconds.
 */
@OptIn(UnstableApi::class)
class AudiobookPlaybackServiceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val bridge by lazy { entryPoint(context).playbackServiceBridge() }
    private val factory by lazy { entryPoint(context).audiobookPlayerFactory() }
    private val controllers = mutableListOf<MediaController>()

    @After
    fun tearDown() {
        onMain {
            controllers.forEach { it.release() }
            bridge.nowPlaying = null
        }
        controllers.clear()
        context.stopService(Intent(context, AudiobookPlaybackService::class.java))
    }

    private fun connect(): MediaController =
        connectController(context, appController = true).also { controllers += it }

    private fun connectBrowser(): MediaBrowser {
        val token = SessionToken(context, ComponentName(context, AudiobookPlaybackService::class.java))
        return MediaBrowser.Builder(context, token).buildAsync().get(WAIT_MILLIS, TimeUnit.MILLISECONDS)
            .also { controllers += it }
    }

    /** Loads the fixture into the service's player, shows chapter two, and seeks to [positionMs]. */
    private fun startBookAt(positionMs: Long): ExoPlayer {
        awaitUntil("the service's player") { bridge.player != null }
        val exo = onMain { bridge.player!! }
        prepareLocalBook(context, factory, exo)
        onMain { bridge.nowPlaying = nowPlaying(chapterIndex = 1) }
        onMain { exo.seekTo(positionMs) }
        awaitUntil("a seek to $positionMs") { near(positionMs, exo.currentPosition) }
        return exo
    }

    private fun nowPlaying(chapterIndex: Int?) = NowPlaying(
        bookUuid = "book-1",
        bookTitle = "The Book",
        author = "An Author",
        chapters = CHAPTERS,
        durationSeconds = 130.0,
        chapterIndex = chapterIndex,
        image = NowPlayingImage.None,
    )

    // AND-STK-1, AND-STK-2, P-PLAY-1
    @Test
    fun declaresTheServiceAndPermissions() {
        // TC-91: the merged manifest exports the service with the media playback type, requests the two foreground
        // permissions, doesn't ask for notifications, and resolves the Media3 session action.
        val packageManager = context.packageManager
        val info = packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_SERVICES or PackageManager.GET_PERMISSIONS,
        )
        val service = info.services.orEmpty().first { it.name == AudiobookPlaybackService::class.java.name }
        assertTrue(service.exported)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            assertTrue(service.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK != 0)
        }

        val permissions = info.requestedPermissions.orEmpty().toSet()
        assertTrue(permissions.contains(Manifest.permission.FOREGROUND_SERVICE))
        assertTrue(permissions.contains("android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"))
        assertFalse(permissions.contains("android.permission.POST_NOTIFICATIONS"))

        for (action in listOf(
            "androidx.media3.session.MediaSessionService",
            "androidx.media3.session.MediaLibraryService",
            "android.media.browse.MediaBrowserService",
        )) {
            val services = packageManager.queryIntentServices(Intent(action).setPackage(context.packageName), 0)
            assertTrue(action, services.any { it.serviceInfo.name == AudiobookPlaybackService::class.java.name })
        }
        val app = packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
        assertEquals(R.xml.automotive_app_desc, app.metaData.getInt("com.google.android.gms.car.application"))
    }

    @Test
    fun theLegacyLauncherOpensContinueListeningWithoutStartingAudio() {
        val phone = connect()
        // The service can stay alive while a previous controller's unbind is in flight.
        onMain { requireNotNull(bridge.player).clearMediaItems() }
        awaitUntil("the phone player to have no loaded media") { phone.mediaItemCount == 0 }

        val connected = CompletableFuture<Unit>()
        val children = CompletableFuture<List<PlatformBrowser.MediaItem>>()
        val browser = onMain {
            PlatformBrowser(
                context,
                ComponentName(context, AudiobookPlaybackService::class.java),
                object : PlatformBrowser.ConnectionCallback() {
                    override fun onConnected() { connected.complete(Unit) }
                    override fun onConnectionFailed() { connected.completeExceptionally(AssertionError("Browse connection failed")) }
                },
                null,
            ).also { it.connect() }
        }
        try {
            connected.get(WAIT_MILLIS, TimeUnit.MILLISECONDS)
            onMain {
                browser.subscribe(browser.root, object : PlatformBrowser.SubscriptionCallback() {
                    override fun onChildrenLoaded(parentId: String, items: List<PlatformBrowser.MediaItem>) {
                        children.complete(items)
                    }

                    override fun onError(parentId: String) {
                        children.completeExceptionally(AssertionError("Root children failed to load"))
                    }
                })
            }
            val entry = children.get(WAIT_MILLIS, TimeUnit.MILLISECONDS).single()
            assertEquals(CarContinueListening.CONTINUE_ID, entry.mediaId)
            assertTrue(entry.isBrowsable)
            assertFalse(entry.isPlayable)
            assertEquals(0, onMain { phone.mediaItemCount })
            assertFalse(onMain { phone.playWhenReady })
        } finally {
            onMain { browser.disconnect() }
        }
    }

    // Scenario: android-auto-playback › Connect or disconnect without a playback request
    @Test
    fun theBrowserSharesTheExistingPausedSession() {
        val phone = connect()
        val player = startBookAt(70_000)
        val browser = connectBrowser()
        assertEquals(onMain { phone.connectedToken }, onMain { browser.connectedToken })
        awaitUntil("the shared book to reach the browser") { browser.mediaMetadata.title == "Two" }
        assertFalse(onMain { browser.playWhenReady })
        onMain { browser.release() }
        controllers.remove(browser)
        onMain {
            assertSame(player, bridge.player)
            assertFalse(phone.playWhenReady)
            assertTrue(near(70_000, player.currentPosition))
        }
    }

    // AND-STK-1
    @Test
    fun releasesOnDestroy() {
        // TC-92: when the last controller releases and the service stops, the player and session are released.
        // This needs no other connection to the service, so it relies on the other tests releasing theirs.
        val controller = connect()
        awaitUntil("the service's player") { bridge.player != null }
        val exo = onMain { bridge.player!! }

        onMain { controller.release() }
        controllers.remove(controller)
        context.stopService(Intent(context, AudiobookPlaybackService::class.java))

        awaitUntil("the service to detach its player") { bridge.player == null }
        assertTrue(onMain { exo.isReleased })
    }

    // I-SYS-2, P-PLAY-2
    @Test
    fun thePlatformSessionShowsTheChapterSpan() {
        // TC-103: the platform session shows the chapter title and the span's duration.
        connect()
        startBookAt(70_000)
        val platform = openPlatformController()

        awaitUntil("the platform session to show the chapter title") {
            platform.metadata?.getString(PlatformMetadata.METADATA_KEY_TITLE) == "Two"
        }
        // The platform session can show the new title while the duration is still the previous one's.
        awaitUntil("the platform session to show the span's duration") {
            platform.metadata?.getLong(PlatformMetadata.METADATA_KEY_DURATION) == 50_000L
        }
        awaitUntil("the platform session's chapter elapsed time") {
            platform.playbackState?.position?.let { near(10_000, it) } == true
        }
        assertEquals("The Book · An Author", onMain { platform.metadata?.description?.subtitle?.toString() })
    }

    // Scenario: android-auto-playback › Scrub within the current chapter
    @Test
    fun thePlatformScrubberSeeksInChapterTime() {
        connect()
        val player = startBookAt(70_000)
        val platform = openPlatformController()
        onMain { platform.transportControls.seekTo(25_000) }
        awaitUntil("the second chapter's 25-second mark") { near(85_000, player.currentPosition) }
        awaitUntil("the updated chapter position in the platform session") {
            platform.playbackState?.position?.let { near(25_000, it) } == true
        }
    }

    // Scenario: android-auto-playback › Show the book without a cover
    @Test
    fun thePlatformSessionPublishesGeneratedArtwork() {
        connect()
        startBookAt(70_000)
        val platform = openPlatformController()
        onMain { bridge.nowPlaying = nowPlaying(1).copy(image = NowPlayingImage.Plate) }
        awaitUntil("book artwork in the platform session") { platform.metadata?.description?.iconBitmap != null }
    }

    // Scenario: android-auto-playback › Change the current chapter or book on the phone
    // Scenario: android-auto-playback › Reach the last chapter
    // Scenario: android-auto-playback › Open a book without chapter markers
    @Test
    fun thePlatformSessionRefreshesTheTimelineAndChapterActions() {
        connect()
        val player = startBookAt(70_000)
        val platform = openPlatformController()
        val previous = AudiobookSessionCallback.PREVIOUS_CHAPTER.customAction
        val next = AudiobookSessionCallback.NEXT_CHAPTER.customAction
        fun actions() = platform.playbackState?.customActions.orEmpty().map { it.action }
        awaitUntil("both chapter actions in the platform session") { actions().containsAll(listOf(previous, next)) }

        onMain {
            player.seekTo(112_000)
            bridge.nowPlaying = nowPlaying(2)
        }
        awaitUntil("the last chapter's timeline and actions") {
            platform.metadata?.description?.title == "Three" &&
                platform.metadata?.getLong(PlatformMetadata.METADATA_KEY_DURATION) == 20_000L &&
                previous in actions() && next !in actions()
        }

        onMain { bridge.nowPlaying = nowPlaying(null).copy(bookUuid = "book-2", bookTitle = "Another Book", chapters = emptyList()) }
        awaitUntil("book-wide progress and no chapter actions") {
            platform.metadata?.description?.title == "Another Book" &&
                platform.metadata?.getLong(PlatformMetadata.METADATA_KEY_DURATION) == 130_000L &&
                platform.playbackState?.position?.let { near(112_000, it) } == true &&
                previous !in actions() && next !in actions()
        }
    }

    /** The platform controller for the service's session, which is what the system surfaces read. */
    private fun openPlatformController(): PlatformController {
        awaitUntil("the service's session") { bridge.mediaSession != null }
        val token = onMain { bridge.mediaSession!!.platformToken }
        return onMain { PlatformController(context, token) }
    }

    // AND-STK-2
    // Scenario: android-auto-playback › Skip by time across a chapter boundary
    @Test
    fun customButtonsSkipThroughTheFilter() {
        // TC-104: the custom skip commands move the book by 30 s forward and 15 s back, through the press filter.
        val controller = connect()
        val exo = startBookAt(55_000)

        onMain { controller.sendCustomCommand(AudiobookSessionCallback.SKIP_FORWARD, Bundle.EMPTY) }
            .get(WAIT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
        awaitUntil("forward 30 s across the chapter boundary to 85 s") { near(85_000, exo.currentPosition) }

        // The press filter only merges presses in one direction, so these two both move the book.
        onMain { exo.seekTo(70_000) }
        awaitUntil("the seek to 70 s") { near(70_000, exo.currentPosition) }
        onMain { controller.sendCustomCommand(AudiobookSessionCallback.SKIP_BACK, Bundle.EMPTY) }
            .get(WAIT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
        awaitUntil("back 15 s across the chapter boundary to 55 s") { near(55_000, exo.currentPosition) }
    }

    // AND-STK-2, P-PLAY-2
    @Test
    fun customButtonsAreBack15AndForward30InTheirSlots() {
        // TC-104: the media button preferences are the two skip buttons, with their icons and slots.
        val controller = connect()
        awaitUntil("the media button preferences") { controller.mediaButtonPreferences.size == 2 }
        val buttons = onMain { controller.mediaButtonPreferences }

        val back = buttons.first { it.sessionCommand?.customAction == AudiobookSessionCallback.SKIP_BACK_ACTION }
        assertEquals(CommandButton.ICON_SKIP_BACK_15, back.icon)
        assertTrue(back.slots.contains(CommandButton.SLOT_BACK))

        val forward = buttons.first { it.sessionCommand?.customAction == AudiobookSessionCallback.SKIP_FORWARD_ACTION }
        assertEquals(CommandButton.ICON_SKIP_FORWARD_30, forward.icon)
        assertTrue(forward.slots.contains(CommandButton.SLOT_FORWARD))
    }

    // Scenario: android-auto-playback › Show the transport row
    @Test
    fun chapterActionsRequestOuterSlotsAroundTheTimeSkips() {
        val browser = connectBrowser()
        startBookAt(70_000)
        awaitUntil("the chapter and time skip preferences") { browser.mediaButtonPreferences.size == 4 }
        val buttons = onMain { browser.mediaButtonPreferences }
        val expected = listOf(
            AudiobookSessionCallback.PREVIOUS_CHAPTER to CommandButton.SLOT_BACK_SECONDARY,
            AudiobookSessionCallback.SKIP_BACK to CommandButton.SLOT_BACK,
            AudiobookSessionCallback.SKIP_FORWARD to CommandButton.SLOT_FORWARD,
            AudiobookSessionCallback.NEXT_CHAPTER to CommandButton.SLOT_FORWARD_SECONDARY,
        )
        assertEquals(expected, buttons.map { it.sessionCommand to it.slots[0] })
        assertTrue(buttons.first().slots.contains(CommandButton.SLOT_OVERFLOW))
        assertTrue(buttons.last().slots.contains(CommandButton.SLOT_OVERFLOW))
        assertTrue(buttons.all { it.displayName.isNotBlank() })
    }

    // AND-STK-2
    @Test
    fun aMediaNotificationIsPostedWithoutAPOSTNOTIFICATIONSPrompt() {
        // TC-104: a loaded book posts the media notification on the playback channel, with no permission request.
        // It doesn't press play: playing asks for a foreground start, and a player that pauses itself first (no audio
        // focus on an emulator) never answers it, so tearDown's stopService leaves it unanswered and Android kills
        // the process with ForegroundServiceDidNotStartInTimeException.
        connect()
        startBookAt(10_000)

        val manager = context.getSystemService(NotificationManager::class.java)
        val channelName = context.getString(R.string.audiobook_playback_notification_channel)
        awaitUntil("a media notification on the playback channel") {
            manager.activeNotifications.any { notification ->
                manager.getNotificationChannel(notification.notification.channelId)?.name?.toString() == channelName
            }
        }
    }

    @Test
    fun sessionActivityOpensTheApp() {
        // TC-104: the session carries the activity a tap on the notification opens.
        val controller = connect()
        awaitUntil("the session activity") { controller.sessionActivity != null }
    }

    private companion object {
        val CHAPTERS = listOf(
            Chapter(1L, "One", 0.0, 60.0),
            Chapter(2L, "Two", 60.0, 50.0),
            Chapter(3L, "Three", 110.0, 20.0),
        )
    }
}
