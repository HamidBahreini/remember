package io.github.hamidbahreini.remember.ui.screens.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.review.template.HtmlSanitizer
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.template.TemplateRenderer
import io.github.hamidbahreini.remember.ui.components.momentText
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.ui.components.CardView
import io.github.hamidbahreini.remember.ui.components.cardColors
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import java.io.File

/**
 * Adding or editing a note (SPEC §5.4): note type (when adding), deck, one text field per field of the type
 * in that field's own text direction, tags, the cards the note makes with a preview, and (when editing)
 * the history of the note.
 *
 * @param previewArea draws a card in the preview. The app uses [CardView]; host screenshot tests pass a
 *   stand-in, because they can't render card content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    state: NoteEditorUiState,
    mediaDirectory: File,
    onSelectNoteType: (Long) -> Unit,
    onSelectDeck: (Long) -> Unit,
    onFieldChange: (String, String) -> Unit,
    onTagsChange: (String) -> Unit,
    onSave: () -> Unit,
    onOpenHistory: () -> Unit,
    onCloseHistory: () -> Unit,
    onUseVersion: (NoteVersionEntity) -> Unit,
    onAddedShown: () -> Unit,
    onRestoredShown: () -> Unit,
    onPlay: (PlayTap) -> Unit,
    onBack: () -> Unit,
    media: EditorMediaActions,
    modifier: Modifier = Modifier,
    onAskAi: () -> Unit = {},
    startWithPreview: Boolean = false,
    previewArea: @Composable (page: String, modifier: Modifier) -> Unit = { page, areaModifier ->
        CardView(page = page, mediaDirectory = mediaDirectory, onPlay = onPlay, modifier = areaModifier)
    },
) {
    var askBeforeLeaving by remember { mutableStateOf(false) }
    var previewOpen by remember { mutableStateOf(startWithPreview) }
    val leave = { if (state.changed) askBeforeLeaving = true else onBack() }
    BackHandler(enabled = state.changed) { askBeforeLeaving = true }

    val snackbar = remember { SnackbarHostState() }
    val scroll = rememberScrollState()
    val firstField = remember { FocusRequester() }
    val added = state.addedCards?.let { pluralStringResource(R.plurals.editor_added, it, localizedNumber(it)) }
    LaunchedEffect(added) {
        if (added != null) {
            // Ready for the next note: back to the top, the cursor in the first field.
            scroll.animateScrollTo(0)
            runCatching { firstField.requestFocus() }
            snackbar.showSnackbar(added)
            onAddedShown()
        }
    }
    val problem = state.mediaProblem?.let { mediaProblemText(it) }
    val settingsLabel = stringResource(R.string.editor_media_open_settings)
    LaunchedEffect(state.mediaProblem) {
        val shown = state.mediaProblem ?: return@LaunchedEffect
        if (shown == MediaProblem.MicrophoneDenied) {
            val result = snackbar.showSnackbar(problem!!, actionLabel = settingsLabel, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) media.openAppSettings()
        } else {
            snackbar.showSnackbar(problem!!, duration = SnackbarDuration.Long)
        }
        media.problemShown()
    }
    val restored = state.restoredVersionAt?.let { stringResource(R.string.editor_restored, momentText(it)) }
    LaunchedEffect(restored) {
        if (restored != null) {
            snackbar.showSnackbar(restored)
            onRestoredShown()
        }
    }

    Scaffold(
        modifier = modifier,
        // The keyboard counts as an inset: the form scrolls above it, and "Added" shows above it.
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (state.isNew) R.string.editor_title_add else R.string.editor_title_edit)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    TextButton(onClick = onSave, enabled = state.canSave) {
                        Text(stringResource(if (state.isNew) R.string.editor_add else R.string.action_save))
                    }
                    if (!state.isNew) EditorMenu(onOpenHistory, onAskAi, askAiReady = !state.changed)
                },
            )
        },
    ) { innerPadding ->
        val type = state.noteType ?: return@Scaffold // still loading
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isNew) {
                Picker(
                    label = stringResource(R.string.editor_note_type),
                    selected = type.name,
                    choices = state.noteTypes.map { it.id to it.name },
                    onSelect = onSelectNoteType,
                )
            } else {
                Text(
                    text = "${stringResource(R.string.editor_note_type)}: ${type.name}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Picker(
                label = stringResource(R.string.editor_deck),
                selected = state.deck?.title.orEmpty(),
                choices = state.decks.map { it.id to it.title },
                onSelect = onSelectDeck,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            val clozeFields = if (type.kind == NoteTypeKind.Cloze) type.templates.firstOrNull()?.let { TemplateRenderer.clozeFields(it.front) }.orEmpty() else emptySet()
            val firstTextField = type.fields.firstOrNull { it.kind == FieldKind.Text }?.name
            for (def in type.fields) {
                val label = fieldLabel(type, def.name)
                if (FieldPresentation.input(type, def) == FieldInput.Gender) {
                    GenderChoice(label, state.fields[def.name].orEmpty(), onChange = { onFieldChange(def.name, it) })
                } else if (def.kind == FieldKind.Text) {
                    FieldEditor(
                        def = def,
                        label = label,
                        value = state.fields[def.name].orEmpty(),
                        version = state.fieldsVersion,
                        withGapButton = def.name in clozeFields,
                        onChange = { onFieldChange(def.name, it) },
                        focusRequester = firstField.takeIf { def.name == firstTextField },
                    )
                } else {
                    MediaField(
                        def = def,
                        label = label,
                        value = state.fields[def.name].orEmpty(),
                        mediaDirectory = mediaDirectory,
                        busy = state.mediaBusy == def.name,
                        recording = state.recording,
                        enabled = state.recording == null && state.mediaBusy == null,
                        actions = media,
                    )
                }
            }
            OutlinedTextField(
                value = state.tags,
                onValueChange = onTagsChange,
                label = { Text(stringResource(R.string.editor_tags)) },
                supportingText = { Text(stringResource(R.string.editor_tags_help)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            CardsLine(state, type, onPreview = { previewOpen = true })
            state.problem?.let { problem ->
                Text(
                    text = stringResource(
                        when {
                            problem == EditorProblem.NoDeck -> R.string.editor_problem_no_deck
                            type.kind == NoteTypeKind.Cloze -> R.string.editor_problem_no_gap
                            else -> R.string.editor_problem_no_cards
                        },
                    ),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }

    if (askBeforeLeaving) {
        AlertDialog(
            onDismissRequest = { askBeforeLeaving = false },
            title = { Text(stringResource(R.string.options_leave_title)) },
            text = { Text(stringResource(R.string.options_leave_body)) },
            confirmButton = {
                TextButton(onClick = { askBeforeLeaving = false; onBack() }) { Text(stringResource(R.string.options_leave_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { askBeforeLeaving = false }) { Text(stringResource(R.string.options_leave_stay)) }
            },
        )
    }
    state.history?.let { versions -> HistoryDialog(state, versions, mediaDirectory, onUseVersion, onCloseHistory) }
    if (previewOpen && state.noteType != null && state.cardOrds.isNotEmpty()) {
        PreviewDialog(state, state.noteType, previewArea, onClose = { previewOpen = false })
    }
}

@Composable
private fun EditorMenu(onOpenHistory: () -> Unit, onAskAi: () -> Unit, askAiReady: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.editor_history)) }, onClick = { open = false; onOpenHistory() })
            // "Save to card" changes the stored note: with unsaved changes here, one of the two would be lost.
            DropdownMenuItem(
                text = {
                    Column {
                        Text(stringResource(R.string.ask_ai_about_card))
                        if (!askAiReady) Text(stringResource(R.string.ask_ai_save_first), style = MaterialTheme.typography.bodySmall)
                    }
                },
                enabled = askAiReady,
                onClick = { open = false; onAskAi() },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker(label: String, selected: String, choices: List<Pair<Long, String>>, onSelect: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            textStyle = LocalTextStyle.current.inOwnDirection,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((id, name) in choices) {
                DropdownMenuItem(
                    text = { Text(name, style = LocalTextStyle.current.inOwnDirection) },
                    onClick = {
                        open = false
                        onSelect(id)
                    },
                )
            }
        }
    }
}

/**
 * One field. Text keeps the field's own direction (French and English left to right, Persian right to left)
 * in both interfaces. The text of a gap sentence gets a […] button that turns the selected words into a gap.
 */
@Composable
private fun FieldEditor(
    def: FieldDef,
    label: String,
    value: String,
    version: Int,
    withGapButton: Boolean,
    onChange: (String) -> Unit,
    focusRequester: FocusRequester? = null,
) {
    // The text and the selection live here while I type; the view model gets the text.
    var text by remember(version, def.name) { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val direction = when (def.dir) {
        FieldDirection.Ltr -> TextDirection.Ltr
        FieldDirection.Rtl -> TextDirection.Rtl
        FieldDirection.Auto -> TextDirection.Content
    }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it.text)
        },
        label = { Text(label) },
        textStyle = LocalTextStyle.current.copy(textDirection = direction),
        trailingIcon = if (withGapButton) {
            {
                val description = stringResource(R.string.editor_cloze_button)
                TextButton(onClick = {
                    val (newText, cursor) = ClozeEdit.wrap(text.text, text.selection.start, text.selection.end)
                    text = TextFieldValue(newText, TextRange(cursor))
                    onChange(newText)
                }) { Text("[…]", modifier = Modifier.semantics { contentDescription = description }) }
            }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth().then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
    )
}

private fun genderLabel(gender: String): Int = when (gender) {
    FrenchGender.Masculine -> R.string.editor_gender_masculine
    FrenchGender.Feminine -> R.string.editor_gender_feminine
    else -> R.string.editor_gender_none
}

/**
 * The gender of a French word: masculine, feminine or none (a verb, an adjective). The editor fills it in
 * from the article of the word (le, un → masculine; la, une → feminine); after l' or les I choose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GenderChoice(label: String, value: String, onChange: (String) -> Unit) {
    val current = FrenchGender.of(value)
    val choices = listOf(FrenchGender.Masculine, FrenchGender.Feminine, FrenchGender.None)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            choices.forEachIndexed { index, gender ->
                SegmentedButton(
                    selected = current == gender,
                    onClick = { onChange(gender) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = choices.size),
                ) { Text(stringResource(genderLabel(gender)), maxLines = 1) }
            }
        }
        Text(
            text = stringResource(R.string.editor_gender_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun mediaProblemText(problem: MediaProblem): String = stringResource(
    when (problem) {
        MediaProblem.NotAPicture -> R.string.editor_media_not_a_picture
        MediaProblem.NothingToPaste -> R.string.editor_media_nothing_to_paste
        MediaProblem.NoCamera -> R.string.editor_media_no_camera
        MediaProblem.MicrophoneDenied -> R.string.editor_media_mic_denied
        MediaProblem.RecordingFailed -> R.string.editor_media_recording_failed
    },
)

/** "This note makes 2 cards: Picture → Word, Audio → Meaning", with a Preview button. */
@Composable
private fun CardsLine(state: NoteEditorUiState, type: NoteTypeEntity, onPreview: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val names = state.cardOrds.map { cardName(type, it) }
        Text(
            text = if (names.isEmpty()) stringResource(R.string.editor_no_cards)
            else pluralStringResource(R.plurals.editor_cards, names.size, localizedNumber(names.size), names.joinToString(stringResource(R.string.list_separator))),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onPreview, enabled = names.isNotEmpty()) { Text(stringResource(R.string.editor_preview)) }
    }
}

@Composable
private fun cardName(type: NoteTypeEntity, ord: Int): String =
    if (type.kind == NoteTypeKind.Cloze) stringResource(R.string.editor_gap_card, localizedNumber(ord + 1))
    else type.templates.firstOrNull { it.ord == ord }?.name ?: "#${ord + 1}"

/** Each card of the note as it will look, question and answer, read aloud with the deck's language. */
@Composable
private fun PreviewDialog(
    state: NoteEditorUiState,
    type: NoteTypeEntity,
    previewArea: @Composable (page: String, modifier: Modifier) -> Unit,
    onClose: () -> Unit,
) {
    var cardIndex by remember { mutableIntStateOf(0) }
    var showAnswer by remember { mutableStateOf(false) }
    val ord = state.cardOrds.getOrElse(cardIndex) { state.cardOrds.first() }
    val faces = CardFaces.render(type, state.fields, ord, state.deck?.language?.ttsLocale ?: PlayItem.Tts.DefaultLocale)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_preview), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.editor_close)) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.cardOrds.forEachIndexed { index, cardOrd ->
                        FilterChip(selected = index == cardIndex, onClick = { cardIndex = index; showAnswer = false }, label = {
                            Text(cardName(type, cardOrd), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !showAnswer, onClick = { showAnswer = false }, label = { Text(stringResource(R.string.editor_preview_question)) })
                    FilterChip(selected = showAnswer, onClick = { showAnswer = true }, label = { Text(stringResource(R.string.editor_preview_answer)) })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (faces != null) {
                    previewArea(
                        CardPage.build((if (showAnswer) faces.back else faces.front).html, type.css, cardColors(), ord),
                        Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** The versions of the note, newest first. An older one can be put back into the editor. */
@Composable
private fun HistoryDialog(
    state: NoteEditorUiState,
    versions: List<NoteVersionEntity>,
    mediaDirectory: File,
    onUseVersion: (NoteVersionEntity) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_history), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.editor_close)) }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(versions, key = { it.id }) { version ->
                        VersionCard(state, version, mediaDirectory, isCurrent = version == versions.first(), onUse = { onUseVersion(version) })
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionCard(state: NoteEditorUiState, version: NoteVersionEntity, mediaDirectory: File, isCurrent: Boolean, onUse: () -> Unit) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val who = when (version.changedBy) {
                ChangedBy.User -> stringResource(R.string.editor_history_by_user)
                // The model's name is Latin: isolated, so it keeps its order in Persian text.
                ChangedBy.Ai -> version.aiModel?.let { stringResource(R.string.editor_history_by_ai_model, "\u2066$it\u2069") }
                    ?: stringResource(R.string.editor_history_by_ai)
                ChangedBy.Import -> stringResource(R.string.editor_history_by_import)
            }
            Text("${momentText(version.at)} · $who", style = MaterialTheme.typography.titleSmall)
            val type = state.noteType
            for (def in type?.fields.orEmpty()) {
                var value = HtmlSanitizer.plainText(version.fields[def.name].orEmpty())
                if (value.isEmpty()) continue
                if (FieldPresentation.input(type!!, def) == FieldInput.Gender) value = stringResource(genderLabel(FrenchGender.of(value)))
                // A picture is shown, not named: this is where a replaced picture can be found again.
                val picture = if (def.kind == FieldKind.Image) remember(value) { thumbnail(File(mediaDirectory, value.trim())) } else null
                if (picture != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${fieldLabel(type, def.name)}:", style = MaterialTheme.typography.bodySmall)
                        Image(
                            bitmap = picture,
                            contentDescription = fieldLabel(type, def.name),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.height(72.dp).clip(RoundedCornerShape(8.dp)),
                        )
                    }
                    continue
                }
                if (def.kind == FieldKind.Audio) value = stringResource(R.string.editor_history_recording)
                Text(
                    text = "${fieldLabel(type, def.name)}: ${embedded(value)}",
                    style = MaterialTheme.typography.bodySmall.inOwnDirection,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isCurrent) {
                Text(stringResource(R.string.editor_history_current), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            } else {
                TextButton(onClick = onUse, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.editor_history_use)) }
            }
        }
    }
}
