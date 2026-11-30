package io.github.hamidbahreini.remember.ui.screens.deck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.review.template.DeckIntro
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.ui.components.CardView
import io.github.hamidbahreini.remember.ui.components.VoiceWarning
import io.github.hamidbahreini.remember.ui.components.cardColors
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.screens.home.CountColors
import java.io.File

/**
 * The introduction of a deck (its description, shown like a card, with play buttons) and the button
 * that starts studying.
 *
 * @param introArea draws the introduction; host screenshot tests pass a stand-in (see `ReviewScreen`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckIntroScreen(
    state: DeckIntroUiState,
    mediaDirectory: File,
    onPlay: (PlayTap) -> Unit,
    onStudy: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    introArea: @Composable (page: String, modifier: Modifier) -> Unit = { page, areaModifier ->
        CardView(page = page, mediaDirectory = mediaDirectory, onPlay = onPlay, modifier = areaModifier)
    },
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(state.deckTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.inOwnDirection) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            VoiceWarning(state.voice, state.language, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            val intro = state.intro
            if (intro == null) {
                Column(Modifier.weight(1f)) {}
            } else {
                introArea(CardPage.build(intro.html, DeckIntro.Css, cardColors()), Modifier.weight(1f).fillMaxWidth())
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Count(state.counts.newCards, R.string.count_new, CountColors.new)
                Count(state.counts.learning, R.string.count_learning, CountColors.learning)
                Count(state.counts.reviews, R.string.count_review, CountColors.review)
            }
            val somethingDue = state.counts.dueToday > 0
            Button(
                onClick = onStudy,
                enabled = somethingDue,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp),
            ) {
                Text(
                    text = stringResource(if (somethingDue) R.string.deck_intro_start else R.string.deck_intro_nothing_due),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun Count(count: Int, label: Int, color: Color) {
    Text(
        text = stringResource(R.string.review_remaining, stringResource(label), localizedNumber(count)),
        style = MaterialTheme.typography.labelLarge,
        color = if (count == 0) MaterialTheme.colorScheme.outline else color,
    )
}
