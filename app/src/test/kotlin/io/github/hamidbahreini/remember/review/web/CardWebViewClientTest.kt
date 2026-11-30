package io.github.hamidbahreini.remember.review.web

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayTap
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CardWebViewClientTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val mediaDirectory = File(context.filesDir, "media")
    private val webView = WebView(context)
    private val played = ArrayList<PlayTap>()
    private var rendererGone = 0
    private val client = CardWebViewClient(mediaDirectory, webView, onPlay = { played += it }, onRendererGone = { rendererGone++ })

    @Before
    fun writeMedia() {
        mediaDirectory.mkdirs()
        File(mediaDirectory, "pomme.png").writeBytes(byteArrayOf(1, 2, 3))
        File(mediaDirectory, "été 1.png").writeBytes(byteArrayOf(4))
        // Files that a card must never reach.
        File(context.filesDir, "secret.txt").writeText("secret")
        File(mediaDirectory, "sub").mkdirs()
        File(mediaDirectory, "sub/inner.png").writeBytes(byteArrayOf(9))
    }

    private fun request(url: String, method: String = "GET", mainFrame: Boolean = false) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = mainFrame
        override fun isRedirect() = false
        override fun hasGesture() = false
        override fun getMethod() = method
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    private fun load(url: String, method: String = "GET") = client.shouldInterceptRequest(webView, request(url, method))!!

    @Test
    fun `the card page itself is let through, a framed page is not`() {
        // Found on the emulator: the WebView asks for its own HTML as a "data:" address.
        val page = "data:text/html;charset=utf-8;base64,"
        assertNull(client.shouldInterceptRequest(webView, request(page, mainFrame = true)))
        assertEquals(404, load(page).statusCode)
        assertEquals(404, client.shouldInterceptRequest(webView, request("https://example.com/", mainFrame = true))!!.statusCode)
    }

    @Test
    fun `the view is locked down`() {
        CardWebViewClient.configure(webView)
        val settings = webView.settings
        assertFalse(settings.javaScriptEnabled)
        assertTrue(settings.blockNetworkLoads)
        assertFalse(settings.allowFileAccess)
        assertFalse(settings.allowContentAccess)
        assertFalse(settings.domStorageEnabled)
    }

    @Test
    fun `a picture in the media folder is served`() {
        val response = load("https://appassets.androidplatform.net/media/pomme.png")
        assertEquals(200, response.statusCode)
        assertEquals("image/png", response.mimeType)
        assertArrayEquals(byteArrayOf(1, 2, 3), response.data.readBytes())

        val encoded = load("https://appassets.androidplatform.net/media/%C3%A9t%C3%A9%201.png")
        assertArrayEquals(byteArrayOf(4), encoded.data.readBytes())
    }

    @Test
    fun `every other request gets an empty answer`() {
        val blocked = listOf(
            "https://example.com/a.png",
            "http://appassets.androidplatform.net/media/pomme.png", // not https
            "https://appassets.androidplatform.net.example.com/media/pomme.png",
            "https://appassets.androidplatform.net/favicon.ico",
            "https://appassets.androidplatform.net/media/missing.png",
            "https://appassets.androidplatform.net/media/sub/inner.png",
            "https://appassets.androidplatform.net/media/../secret.txt",
            "https://appassets.androidplatform.net/media/..%2Fsecret.txt",
            "https://appassets.androidplatform.net/media/%2E%2E/secret.txt",
            "https://appassets.androidplatform.net/media/",
            "file:///data/data/io.github.hamidbahreini.remember/files/media/pomme.png",
            "content://media/external/images/1",
        )
        for (url in blocked) {
            val response = load(url)
            assertEquals(url, 404, response.statusCode)
            assertEquals(url, 0, response.data.readBytes().size)
        }
        assertEquals(404, load("https://appassets.androidplatform.net/media/pomme.png", method = "POST").statusCode)
    }

    @Test
    fun `a tapped play button is handed to the app and the card never navigates`() {
        assertTrue(client.shouldOverrideUrlLoading(webView, request("remember://play/pomme.mp3")))
        assertTrue(client.shouldOverrideUrlLoading(webView, request("remember://tts/fr_FR/la%20pomme")))
        assertEquals(listOf(PlayTap(PlayItem.File("pomme.mp3")), PlayTap(PlayItem.Tts("fr_FR", "la pomme"))), played)

        // Other links go nowhere and play nothing.
        assertTrue(client.shouldOverrideUrlLoading(webView, request("https://example.com/")))
        assertTrue(client.shouldOverrideUrlLoading(webView, request("remember://play/../x.mp3")))
        assertEquals(2, played.size)
    }

    @Test
    fun `the media file name is taken only from allowed addresses`() {
        fun name(url: String) = CardWebViewClient.mediaFileName("GET", Uri.parse(url))
        assertEquals("pomme.png", name("https://appassets.androidplatform.net/media/pomme.png"))
        assertEquals("pomme.png", name("https://appassets.androidplatform.net/media/pomme.png?x=1"))
        assertNull(name("https://appassets.androidplatform.net/other/pomme.png"))
        assertNull(name("https://appassets.androidplatform.net:8080/media/pomme.png"))
    }
}
