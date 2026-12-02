package io.github.hamidbahreini.remember.ui.components

import android.text.BidiFormatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * [text] made safe to put inside a sentence of the app's language: a French sentence, a deck name or a
 * piece of a template keeps its own direction, and its punctuation stays with it. Without this, in Persian
 * "Je mange une pomme." is drawn with its full stop in front of "Je".
 */
@Composable
fun embedded(text: String): String {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(text, rtl) { BidiFormatter.getInstance(rtl).unicodeWrap(text) }
}
