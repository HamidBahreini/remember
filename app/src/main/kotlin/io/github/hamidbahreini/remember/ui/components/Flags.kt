package io.github.hamidbahreini.remember.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.CardFlag

/** The colour of a flag; the same in the light and the dark theme. */
val CardFlag.color: Color
    get() = when (this) {
        CardFlag.Red -> Color(0xFFE53935)
        CardFlag.Orange -> Color(0xFFFB8C00)
        CardFlag.Green -> Color(0xFF43A047)
        CardFlag.Blue -> Color(0xFF1E88E5)
    }

/** The name of a flag's colour. */
val CardFlag.label: Int
    get() = when (this) {
        CardFlag.Red -> R.string.browse_flag_red
        CardFlag.Orange -> R.string.browse_flag_orange
        CardFlag.Green -> R.string.browse_flag_green
        CardFlag.Blue -> R.string.browse_flag_blue
    }

/** A small dot in a flag's colour. */
@Composable
fun FlagDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(12.dp).background(color, CircleShape))
}
