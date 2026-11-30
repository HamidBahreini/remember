package io.github.hamidbahreini.remember.review.web

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.WebViewAssetLoader
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.review.template.HtmlSanitizer
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.template.PlayLinks
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The rules of the card view (SPEC §5.1):
 * - a card can load pictures from the media folder and nothing else; every other request gets an empty answer;
 * - a card can never navigate away: a tapped play button is handed to [onPlay], any other link is ignored.
 *
 * @param onRendererGone called when Android has killed the process that draws the page (for example
 *   to free memory). The view is then unusable and must be replaced.
 */
class CardWebViewClient(
    mediaDirectory: File,
    webView: WebView,
    private val onPlay: (PlayTap) -> Unit,
    private val onRendererGone: () -> Unit,
) : WebViewClient() {
    private val media = WebViewAssetLoader.InternalStoragePathHandler(webView.context, mediaDirectory)

    // Runs on a background thread of the WebView.
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        // The card page itself: the WebView asks for the HTML it was given as a "data:" address.
        // Null lets it use that HTML. Nothing else can open a page here: navigation is refused below.
        if (request.isForMainFrame && request.url.scheme == "data") return null
        val fileName = mediaFileName(request.method, request.url) ?: return blocked()
        return media.handle(fileName).takeIf { it.data != null } ?: blocked()
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        PlayLinks.parse(request.url.toString())?.let(onPlay)
        return true
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onRendererGone()
        return true // handled: without this the whole app would be closed
    }

    companion object {
        private val BaseUri: Uri = CardPage.BaseUrl.toUri()

        /** The media file a request asks for, or null if the request is not allowed. */
        internal fun mediaFileName(method: String?, url: Uri): String? {
            if (!"GET".equals(method, ignoreCase = true)) return null
            if (url.scheme != BaseUri.scheme || url.authority != BaseUri.authority) return null
            val path = url.path ?: return null // already %-decoded
            if (!path.startsWith(CardPage.MediaPath)) return null
            // Only a plain file name: no sub-folders and no "..".
            return path.removePrefix(CardPage.MediaPath).takeIf { HtmlSanitizer.mediaUrl(it) != null }
        }

        private fun blocked() =
            WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

        /** Locks a WebView down for showing cards. Called once, before anything is loaded. */
        @SuppressLint("SetJavaScriptEnabled") // it is being turned off here
        fun configure(webView: WebView) {
            webView.settings.apply {
                javaScriptEnabled = false
                blockNetworkLoads = true
                allowFileAccess = false
                allowContentAccess = false
                domStorageEnabled = false
                safeBrowsingEnabled = false
                mediaPlaybackRequiresUserGesture = true
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false)
                setGeolocationEnabled(false)
            }
            // The app's own surface colour shows through, so there is no white flash in the dark theme.
            webView.setBackgroundColor(Color.TRANSPARENT)
        }
    }
}
