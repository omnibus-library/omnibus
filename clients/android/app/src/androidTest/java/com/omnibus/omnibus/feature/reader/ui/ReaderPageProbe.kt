package com.omnibus.omnibus.feature.reader.ui

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** How long the page may take to answer a script or draw; both take milliseconds on a healthy emulator. */
private const val PAGE_TIMEOUT_SECONDS = 10L

/** The first WebView in this view's tree, or null when there is none. Call it on the main thread. */
internal fun View.findWebView(): WebView? {
    if (this is WebView) return this
    if (this is ViewGroup) {
        for (i in 0 until childCount) getChildAt(i).findWebView()?.let { return it }
    }
    return null
}

/** The reader's WebView in the activity's window, or null when none is showing. */
internal fun AndroidComposeTestRule<*, out ComponentActivity>.findWebView(): WebView? =
    runOnUiThread { activity.window.decorView.findWebView() }

/** Runs [script] in the reader page and returns its JSON answer. Fails when no page is showing or it never answers. */
internal fun AndroidComposeTestRule<*, out ComponentActivity>.evaluate(script: String): String {
    val answer = CompletableFuture<String>()
    runOnUiThread {
        val webView = checkNotNull(activity.window.decorView.findWebView()) { "no reader page to run a script in" }
        webView.evaluateJavascript(script) { answer.complete(it) }
    }
    return try {
        answer.get(PAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    } catch (e: TimeoutException) {
        throw AssertionError("the page did not answer: $script", e)
    }
}

/**
 * Waits until the WebView has drawn the page as it stands now. A touch sent before that can be dropped before any of
 * the page's listeners sees it, so a gesture right after the page reports ready or moves does nothing about half the
 * time. Call it before each gesture.
 */
internal fun AndroidComposeTestRule<*, out ComponentActivity>.awaitPageDrawn() {
    val drawn = CountDownLatch(1)
    runOnUiThread {
        val webView = checkNotNull(activity.window.decorView.findWebView()) { "no reader page to draw" }
        webView.postVisualStateCallback(
            0,
            object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    // The callback means the current state is ready for the next draw, not that it has been drawn.
                    val observer = webView.viewTreeObserver
                    observer.addOnDrawListener(
                        object : ViewTreeObserver.OnDrawListener {
                            override fun onDraw() {
                                drawn.countDown()
                                // A listener can't be removed while the draw is dispatching it.
                                webView.post { if (observer.isAlive) observer.removeOnDrawListener(this) }
                            }
                        },
                    )
                    webView.invalidate()
                }
            },
        )
    }
    if (!drawn.await(PAGE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) throw AssertionError("the reader page never drew")
}
