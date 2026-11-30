package io.github.hamidbahreini.remember.ui.screens.startup

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.db.DatabaseStartup

/**
 * Shown instead of the app when an update needs to change the database but the safety copy
 * of my data could not be made. Says what happened, that nothing is lost, and what to do.
 */
@Composable
fun DatabaseProblemScreen(
    problem: DatabaseStartup.SafetyCopyFailed,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val needed = Formatter.formatShortFileSize(context, problem.neededBytes)
    val free = Formatter.formatShortFileSize(context, problem.freeBytes)

    Scaffold(modifier = modifier) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.db_problem_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.db_problem_what_happened), style = MaterialTheme.typography.bodyLarge)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Text(
                    text = stringResource(R.string.db_problem_data_is_safe),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(16.dp),
                )
            }
            Text(stringResource(R.string.db_problem_what_to_do_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.db_problem_step_free_space, needed, free), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.db_problem_step_retry), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.db_problem_step_do_not_uninstall), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.db_problem_retry))
            }
            if (problem.detail.isNotBlank()) {
                Text(
                    text = stringResource(R.string.db_problem_detail, problem.detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
