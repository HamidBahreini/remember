package io.github.hamidbahreini.remember.ui.components

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection

/**
 * For text I wrote myself, such as a deck name: it is laid out in its own writing direction, not the
 * direction of the app's language. Without this, "01 être & avoir" turns into "être & avoir 01"
 * when the app is in Persian.
 */
val TextStyle.inOwnDirection: TextStyle get() = copy(textDirection = TextDirection.Content)
