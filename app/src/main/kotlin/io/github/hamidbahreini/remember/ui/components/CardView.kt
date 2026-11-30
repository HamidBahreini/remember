package io.github.hamidbahreini.remember.ui.components

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import io.github.hamidbahreini.remember.review.template.CardColors
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.web.CardWebViewClient
import java.io.File

/**
 * Shows one side of a card.
 *
 * @param page the full HTML page, from [CardPage.build]
 * @param mediaDirectory the folder the card's pictures are read from
 * @param onPlay called when I tap a play button on the card
 */
@Composable
fun CardView(
    page: String,
    mediaDirectory: File,
    onPlay: (PlayTap) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnPlay by rememberUpdatedState(onPlay)
    // Raised when Android kills the process that draws the page; a fresh view then replaces the dead one.
    var generation by remember { mutableIntStateOf(0) }
    key(generation, mediaDirectory) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                WebView(context).also { webView ->
                    // Without a fixed height the WebView lays the page out with a viewport height of zero,
                    // and sizes like "max-height: 45vh" make pictures disappear (found on the emulator).
                    webView.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    CardWebViewClient.configure(webView)
                    webView.webViewClient = CardWebViewClient(
                        mediaDirectory = mediaDirectory,
                        webView = webView,
                        onPlay = { currentOnPlay(it) },
                        onRendererGone = { generation++ },
                    )
                }
            },
            update = { webView ->
                if (webView.tag != page) {
                    webView.tag = page
                    webView.loadDataWithBaseURL(CardPage.BaseUrl, page, "text/html", "utf-8", null)
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

/** The card colours for the current theme. The gender colours become a setting in task 1.16. */
@Composable
fun cardColors(): CardColors {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    return CardColors(
        text = scheme.onSurface.rgb(),
        line = scheme.outlineVariant.rgb(),
        accent = scheme.primary.rgb(),
        button = scheme.secondaryContainer.rgb(),
        onButton = scheme.onSecondaryContainer.rgb(),
        // Blue = masculine, red = feminine (SPEC §5.1); lighter shades on the dark background.
        genderMasculine = if (dark) 0x90CAF9 else 0x1565C0,
        genderFeminine = if (dark) 0xEF9A9A else 0xC62828,
    )
}

private fun Color.rgb(): Int = toArgb() and 0xFFFFFF
