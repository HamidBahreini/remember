package io.github.hamidbahreini.remember.ui.screens.editor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.CardGenerator
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.media.MediaLibrary
import io.github.hamidbahreini.remember.media.sound.VoiceRecorder
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.review.template.PlayTap
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A deck the note can go into, with its full name shown as "Français › Grammaire". */
data class DeckChoice(val id: Long, val title: String, val language: DeckLanguage)

/** Something about a picture or a recording that the screen says once. */
enum class MediaProblem {
    /** The file is not a picture the phone can read (or it could not be opened). */
    NotAPicture,

    /** "Paste", but the clipboard holds no picture. */
    NothingToPaste,

    /** No camera app on the phone. */
    NoCamera,

    /** The microphone permission was refused. */
    MicrophoneDenied,

    /** The microphone could not be used, or nothing was recorded. */
    RecordingFailed,
}

/** A recording in progress into [field], [seconds] long so far. */
data class Recording(val field: String, val seconds: Int = 0)

/** Why a note can't be saved. */
enum class EditorProblem {
    /** The content makes no card: the fields a card shows on its front are empty, or a gap sentence has no gap. */
    NoCards,

    /** There is no deck to put the note in. */
    NoDeck,
}

/**
 * @property noteId the note being edited; null while adding a new one
 * @property fields the content as typed, by field name
 * @property fieldsVersion goes up whenever [fields] are replaced as a whole (loading, another note type, an old
 *   version, a cleared form after adding), so that the text fields take the new values
 * @property cardOrds the cards the content makes right now (template `ord`, or gap number minus 1)
 * @property problem shown after a save that could not be done
 * @property addedCards the number of cards of the note that was just added (for a short message); null otherwise
 * @property saved true once an edited note is stored: the screen closes
 * @property history the note's versions, newest first, while the history is open
 * @property mediaBusy the field whose picture or recording is being stored
 */
data class NoteEditorUiState(
    val loading: Boolean = true,
    val noteId: Long? = null,
    val noteTypes: List<NoteTypeEntity> = emptyList(),
    val noteType: NoteTypeEntity? = null,
    val decks: List<DeckChoice> = emptyList(),
    val deckId: Long? = null,
    val fields: Map<String, String> = emptyMap(),
    val tags: String = "",
    val fieldsVersion: Int = 0,
    val changed: Boolean = false,
    val cardOrds: List<Int> = emptyList(),
    val problem: EditorProblem? = null,
    val addedCards: Int? = null,
    val saved: Boolean = false,
    val history: List<NoteVersionEntity>? = null,
    val restoredVersionAt: Instant? = null,
    val mediaBusy: String? = null,
    val recording: Recording? = null,
    val mediaProblem: MediaProblem? = null,
) {
    val isNew: Boolean get() = noteId == null

    /** Saving waits until a picture or recording is stored. */
    val canSave: Boolean get() = !loading && recording == null && mediaBusy == null && (isNew || changed)
    val deck: DeckChoice? get() = decks.firstOrNull { it.id == deckId }
}

/**
 * Adding and editing notes (SPEC §5.4). Every save of an edited note adds a version to its history;
 * an older version can be loaded back into the editor and saved again.
 *
 * Picture fields take a photo from the camera, the gallery or the clipboard; audio fields take a recording
 * (SPEC §5.5). The files are stored at once; a note that is then not saved leaves them unused, and the
 * cleanup in Settings removes them.
 */
@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    private val notes: NoteRepository,
    private val decks: DeckRepository,
    private val player: CardAudioPlayer,
    private val media: MediaLibrary,
    private val recorder: VoiceRecorder,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val noteId: Long? = savedStateHandle.get<Long>("noteId")?.takeIf { it > 0 }
    private val startDeckId: Long? = savedStateHandle.get<Long>("deckId")?.takeIf { it > 0 }

    private val mutableState = MutableStateFlow(NoteEditorUiState(noteId = noteId))
    val state: StateFlow<NoteEditorUiState> = mutableState.asStateFlow()

    /** The deck and content as they were stored, to know whether anything changed. */
    private var original: Triple<Long?, Map<String, String>, String>? = null

    private var recordingFile: File? = null
    private var recordingTimer: Job? = null

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val types = notes.noteTypes().sortedBy { it.id }
        val deckChoices = decks.observeDecks().first().map { DeckChoice(it.id, it.name.replace("::", " › "), it.language) }
        if (noteId != null) {
            val note = notes.note(noteId) ?: return
            val type = types.first { it.id == note.noteTypeId }
            val deckId = notes.deckOf(noteId)
            val tags = Tags.decode(note.tags).joinToString(" ")
            original = Triple(deckId, note.fields, tags)
            mutableState.value = NoteEditorUiState(
                loading = false, noteId = noteId, noteTypes = types, noteType = type, decks = deckChoices, deckId = deckId,
                fields = note.fields, tags = tags, cardOrds = CardGenerator.cardOrds(type, note.fields),
            )
        } else {
            val deck = deckChoices.firstOrNull { it.id == startDeckId } ?: deckChoices.firstOrNull()
            val type = defaultType(types, deck?.language)
            mutableState.value = NoteEditorUiState(
                loading = false, noteTypes = types, noteType = type, decks = deckChoices, deckId = deck?.id,
                fields = emptyFields(type),
            )
        }
    }

    /** A new note in a French deck starts as a French word; anything else as a basic card. */
    private fun defaultType(types: List<NoteTypeEntity>, language: DeckLanguage?): NoteTypeEntity? {
        val key = if (language == DeckLanguage.French) "french-word" else "basic"
        return types.firstOrNull { it.builtInKey == key } ?: types.firstOrNull()
    }

    private fun emptyFields(type: NoteTypeEntity?): Map<String, String> = type?.fields?.associate { it.name to "" }.orEmpty()

    /** Another note type for a new note. Fields with the same name keep their text. */
    fun selectNoteType(typeId: Long) {
        if (noteId != null) return
        mutableState.update { state ->
            val type = state.noteTypes.firstOrNull { it.id == typeId } ?: return@update state
            val fields = type.fields.associate { it.name to state.fields[it.name].orEmpty() }
            state.copy(noteType = type, fields = fields, fieldsVersion = state.fieldsVersion + 1, problem = null).recomputed()
        }
    }

    fun selectDeck(deckId: Long) = mutableState.update { it.copy(deckId = deckId, problem = null).recomputed() }

    fun setField(name: String, value: String) = mutableState.update { state ->
        if (state.fields[name] == value) return@update state
        var fields = state.fields + (name to value)
        // A French word: le or un makes it masculine, la or une feminine. Only when the article changes,
        // so a choice I made myself stays while I go on typing.
        if (name == FieldPresentation.WordField && state.noteType?.let(FieldPresentation::hasFrenchGender) == true) {
            val gender = FrenchGender.fromArticle(value)
            if (gender != null && gender != FrenchGender.fromArticle(state.fields[name].orEmpty())) {
                fields = fields + (FieldPresentation.GenderField to gender)
            }
        }
        state.copy(fields = fields, problem = null).recomputed()
    }

    fun setTags(text: String) = mutableState.update { it.copy(tags = text).recomputed() }

    /** Adds the new note, or stores the edited one. Nothing is stored if the content makes no card. */
    fun save() {
        val state = mutableState.value
        val type = state.noteType ?: return
        val deckId = state.deckId
        when {
            deckId == null -> { mutableState.update { it.copy(problem = EditorProblem.NoDeck) }; return }
            state.cardOrds.isEmpty() -> { mutableState.update { it.copy(problem = EditorProblem.NoCards) }; return }
        }
        if (state.recording != null || state.mediaBusy != null) return
        val tags = state.tags.split(Regex("\\s+")).filter { it.isNotBlank() }
        viewModelScope.launch {
            if (state.noteId == null) {
                notes.addNote(type.id, deckId, state.fields.filterValues { it.isNotEmpty() }, tags, NoteSource.Manual)
                // Ready for the next note: same type, deck and tags, empty fields.
                mutableState.update {
                    it.copy(
                        fields = emptyFields(type), fieldsVersion = it.fieldsVersion + 1, addedCards = state.cardOrds.size,
                        cardOrds = emptyList(), changed = false, problem = null,
                    )
                }
            } else {
                notes.updateNote(state.noteId, state.fields, tags, ChangedBy.User)
                if (deckId != original?.first) notes.moveNote(state.noteId, deckId)
                mutableState.update { it.copy(saved = true, changed = false) }
            }
        }
    }

    /** The "added" message was shown. */
    fun addedShown() = mutableState.update { it.copy(addedCards = null) }

    fun openHistory() {
        val id = noteId ?: return
        viewModelScope.launch { mutableState.update { it.copy(history = notes.history(id)) } }
    }

    fun closeHistory() = mutableState.update { it.copy(history = null) }

    /**
     * Back from Ask AI: if the stored note changed meanwhile ("Save to card"), shows it. Only when nothing is edited
     * here (the menu offers Ask AI only then), so no change of mine is replaced.
     */
    fun refresh() {
        val id = noteId ?: return
        val current = mutableState.value
        if (current.loading || current.changed || current.saved) return
        viewModelScope.launch {
            val note = notes.note(id) ?: return@launch
            val stored = original ?: return@launch
            if (note.fields == stored.second || mutableState.value.changed) return@launch
            original = stored.copy(second = note.fields)
            mutableState.update { state ->
                val type = state.noteType ?: return@update state
                val fields = type.fields.associate { it.name to note.fields[it.name].orEmpty() }
                state.copy(fields = fields, fieldsVersion = state.fieldsVersion + 1).recomputed()
            }
        }
    }

    /** Puts an older version into the editor. It becomes the current content only when I save. */
    fun useVersion(version: NoteVersionEntity) = mutableState.update { state ->
        val type = state.noteType ?: return@update state
        val fields = type.fields.associate { it.name to version.fields[it.name].orEmpty() }
        state.copy(fields = fields, fieldsVersion = state.fieldsVersion + 1, history = null, restoredVersionAt = version.at).recomputed()
    }

    fun restoredShown() = mutableState.update { it.copy(restoredVersionAt = null) }

    fun play(tap: PlayTap) = player.play(listOf(tap.item), slow = tap.slow)

    /** Stores the picture behind [uri] (gallery or clipboard) in [field]. */
    fun addPicture(field: String, uri: Uri, origin: MediaOrigin) = storeMedia(field, MediaProblem.NotAPicture) { media.addImage(uri, origin) }

    /** Stores the photo the camera app wrote into [photo] in [field]; [photo] is deleted afterwards. */
    fun addCameraPhoto(field: String, photo: File) = storeMedia(field, MediaProblem.NotAPicture) {
        try {
            media.addImage(withContext(Dispatchers.IO) { photo.readBytes() }, MediaOrigin.Camera)
        } finally {
            photo.delete()
        }
    }

    /** An empty file for the camera app to write a photo into. */
    fun newCameraFile(): File = media.incomingFile("jpg")

    fun mediaProblem(problem: MediaProblem) = mutableState.update { it.copy(mediaProblem = problem) }

    fun mediaProblemShown() = mutableState.update { it.copy(mediaProblem = null) }

    /** Starts recording into [field]. The screen has made sure the app may use the microphone. */
    fun startRecording(field: String) {
        if (mutableState.value.recording != null || mutableState.value.mediaBusy != null) return
        player.stop()
        val file = media.incomingFile("m4a")
        try {
            recorder.start(file)
        } catch (_: IOException) {
            file.delete()
            mediaProblem(MediaProblem.RecordingFailed)
            return
        }
        recordingFile = file
        mutableState.update { it.copy(recording = Recording(field)) }
        recordingTimer = viewModelScope.launch {
            while (true) {
                delay(1_000)
                val seconds = (mutableState.value.recording?.seconds ?: return@launch) + 1
                mutableState.update { it.copy(recording = it.recording?.copy(seconds = seconds)) }
                if (seconds >= MaxRecordingSeconds) {
                    stopRecording()
                    return@launch
                }
            }
        }
    }

    /** Stops recording and stores the recording in its field. */
    fun stopRecording() {
        val recording = mutableState.value.recording ?: return
        val file = recordingFile ?: return
        recordingTimer?.cancel()
        recordingFile = null
        val length = recorder.stop()
        mutableState.update { it.copy(recording = null) }
        if (length == null) {
            file.delete()
            mediaProblem(MediaProblem.RecordingFailed)
            return
        }
        storeMedia(recording.field, MediaProblem.RecordingFailed) {
            try {
                media.addRecording(file)
            } finally {
                file.delete()
            }
        }
    }

    /** Empties a picture or audio field. The file stays until the cleanup in Settings (the history may need it). */
    fun removeMedia(field: String) = setField(field, "")

    /** Plays the recording in [field]; [slow] is the 🐢 button. */
    fun playMedia(field: String, slow: Boolean) {
        val name = mutableState.value.fields[field]?.trim().orEmpty()
        if (name.isNotEmpty()) player.play(listOf(PlayItem.File(name)), slow)
    }

    private fun storeMedia(field: String, problem: MediaProblem, store: suspend () -> String) {
        mutableState.update { it.copy(mediaBusy = field) }
        viewModelScope.launch {
            val name = try {
                store()
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null // a link the app may not read any more
            }
            mutableState.update { it.copy(mediaBusy = null, mediaProblem = if (name == null) problem else it.mediaProblem) }
            if (name != null) setField(field, name)
        }
    }

    override fun onCleared() {
        player.stop()
        if (recordingFile != null) {
            recordingTimer?.cancel()
            recorder.cancel()
            recordingFile?.delete()
        }
    }

    /** Updates what depends on the content: the cards it makes and whether it differs from what is stored. */
    private companion object {
        /** A recording stops by itself after two minutes: card audio is short. */
        const val MaxRecordingSeconds = 120
    }

    private fun NoteEditorUiState.recomputed(): NoteEditorUiState {
        val type = noteType ?: return this
        val stored = original
        // A new note has changed as soon as any field (text, picture or recording) has something in it.
        val textChanged = if (stored == null) fields.any { (name, value) -> value.isNotBlank() && type.fields.any { it.name == name } }
        else stored.second != fields || stored.third != tags.trim() || stored.first != deckId
        return copy(cardOrds = CardGenerator.cardOrds(type, fields), changed = textChanged)
    }
}
