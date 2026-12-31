package com.omnibus.omnibus.data.reader

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.data.reader.remote.BookFileSource
import kotlinx.coroutines.Dispatchers
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderAssetLoaderTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val consoleErrors = mutableListOf<String>()
    private val requestedBooks = mutableListOf<String>()
    private val bookResult: BookFileResult = BookFileResult.Opened(ByteArrayInputStream("epub-bytes".toByteArray()), 10)
    private val loader = ReaderAssetLoaderFactory(
        context,
        Dispatchers.Unconfined,
        BookFileSource { uuid ->
            requestedBooks += uuid
            bookResult
        },
    ).create {}
    private var webView: WebView? = null

    /** Loads reader.html through the loader in a real WebView; only the page-load test needs one. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun loadReaderPage() {
        val pageFinished = CountDownLatch(1)
        instrumentation.runOnMainSync {
            webView = WebView(context).apply {
                settings.javaScriptEnabled = true
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                        if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            consoleErrors += message.message()
                        }
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? = loader.shouldInterceptRequest(request.url)

                    override fun onPageFinished(view: WebView, url: String) {
                        pageFinished.countDown()
                    }

                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = Unit
                }
                loadUrl(ReaderAssets.ENTRY_URL)
            }
        }
        assertTrue("reader.html never finished loading", pageFinished.await(15, TimeUnit.SECONDS))
    }

    @After
    fun destroyWebView() {
        instrumentation.runOnMainSync { webView?.destroy() }
    }

    @Test
    fun tc214_readerPageLoadsItsScriptsAndDefinesOmnibusReader() {
        loadReaderPage()

        assertEquals("\"function\"", evaluate("typeof window.OmnibusReader.init"))
        assertEquals("\"function\"", evaluate("typeof window.JSZip"))
        assertEquals("\"function\"", evaluate("typeof window.ePub"))
        assertEquals(emptyList<String>(), consoleErrors)
    }

    @Test
    fun tc216_anUnknownReaderFileIsAnswered404NotLeftToTheNetwork() {
        val response = loader.shouldInterceptRequest(Uri.parse("${ReaderAssets.ORIGIN}/reader/missing.js"))

        assertNotNull("the loader should answer rather than fall through to the network", response)
        assertEquals(404, response!!.statusCode)
    }

    @Test
    fun tc217_bookPathServesTheBookBytesAsEpub() {
        val response = loader.shouldInterceptRequest(Uri.parse(ReaderAssets.bookUrl("abc-123")))

        assertEquals(200, response?.statusCode)
        assertEquals("epub-bytes", response?.data?.bufferedReader()?.readText())
        assertEquals(listOf("abc-123"), requestedBooks)
    }

    @Test
    fun tc219_bookPathRefusesAnythingThatIsNotAUuidDotEpub() {
        val response = loader.shouldInterceptRequest(Uri.parse("${ReaderAssets.ORIGIN}/book/..%2Fsecret"))

        assertEquals(404, response?.statusCode)
        assertEquals(emptyList<String>(), requestedBooks)
    }

    private fun evaluate(script: String): String {
        val result = arrayOfNulls<String>(1)
        val done = CountDownLatch(1)
        instrumentation.runOnMainSync {
            checkNotNull(webView).evaluateJavascript(script) {
                result[0] = it
                done.countDown()
            }
        }
        assertTrue("script did not return: $script", done.await(10, TimeUnit.SECONDS))
        return result[0].orEmpty()
    }
}
