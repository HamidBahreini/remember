package io.github.hamidbahreini.remember.ui.screens.notetypes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind
import io.github.hamidbahreini.remember.data.repositories.FieldDraft
import io.github.hamidbahreini.remember.data.repositories.NoteTypeDraft
import io.github.hamidbahreini.remember.data.repositories.NoteTypeProblem
import io.github.hamidbahreini.remember.data.repositories.NoteTypeRepository
import io.github.hamidbahreini.remember.data.repositories.TemplateDraft
import io.github.hamidbahreini.remember.data.repositories.TemplateFields
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.review.template.TemplateProblem
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.PlayTap
import io.github.hamidbahreini.remember.review.template.TemplateRenderer
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @property draft the type as edited so far; null while loading
 * @property textVersion goes up when the text of the layouts is changed by something other than typing in them
 *   (a field was renamed, a layout was added or removed), so that their text boxes take the new text
 * @property layout the index of the layout that is being edited and previewed
 * @property sample the fields of my newest note of this type; null if there is none (then sample text is shown)
 * @property problems why the last save was refused
 * @property saved true right after a save
 */
data class NoteTypeEditorUiState(
    val draft: NoteTypeDraft? = null,
    val textVersion: Int = 0,
    val layout: Int = 0,
    val showAnswer: Boolean = false,
    val sample: Map<String, String>? = null,
    val changed: Boolean = false,
    val problems: List<NoteTypeProblem> = emptyList(),
    val saved: Boolean = false,
) {
    /** The card of the chosen layout with the sample content, and what is wrong in its templates. */
    fun preview(): Preview? {
        val draft = draft ?: return null
        val template = draft.templates.getOrNull(layout) ?: return null
        val type = draft.toEntity()
        val fields = sample ?: draft.fields.associate { field ->
            field.name to when {
                field.kind != FieldKind.Text -> ""
                draft.kind == NoteTypeKind.Cloze && field.name in TemplateRenderer.clozeFields(template.front) -> "(${field.name}: a {{c1::gap}} here)"
                else -> "(${field.name})"
            }
        }
        // A gap sentence previews its first gap.
        val ord = if (draft.kind == NoteTypeKind.Cloze) 0 else template.ord
        val faces = CardFaces.render(type, fields, ord) ?: return null
        val side = if (showAnswer) faces.back else faces.front
        return Preview(side.html, draft.css, ord, (faces.front.problems + faces.back.problems).distinct())
    }

    data class Preview(val html: String, val css: String, val ord: Int, val problems: List<TemplateProblem>)
}

/** Editing one of my own note types: its name, fields, card layouts and style, with a live preview (SPEC §5.1). */
@HiltViewModel
class NoteTypeEditorViewModel @Inject constructor(
    private val types: NoteTypeRepository,
    private val player: CardAudioPlayer,
    savedStateHandle: SavedStateHandle,
) : ViewModel(), NoteTypeEditorActions {
    private val typeId: Long = checkNotNull(savedStateHandle["typeId"]) { "typeId is missing" }

    private val mutableState = MutableStateFlow(NoteTypeEditorUiState())
    val state: StateFlow<NoteTypeEditorUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val type = types.type(typeId) ?: return@launch
            mutableState.value = NoteTypeEditorUiState(draft = NoteTypeDraft.of(type), sample = types.sampleFields(typeId))
        }
    }

    private fun change(structural: Boolean = false, edit: (NoteTypeDraft) -> NoteTypeDraft) = mutableState.update { state ->
        val draft = state.draft ?: return@update state
        val next = edit(draft)
        state.copy(
            draft = next,
            textVersion = state.textVersion + if (structural) 1 else 0,
            layout = state.layout.coerceIn(0, (next.templates.size - 1).coerceAtLeast(0)),
            changed = true, problems = emptyList(), saved = false,
        )
    }

    override fun setName(name: String) = change { it.copy(name = name) }

    override fun setCss(css: String) = change { it.copy(css = css) }

    /** True if [name] can be the name of a field: valid, and not used by another field (the one at [except] aside). */
    override fun fieldNameIsFree(name: String, except: Int?): Boolean {
        val fields = mutableState.value.draft?.fields ?: return false
        return TemplateFields.isValidName(name) && fields.withIndex().none { (index, field) -> index != except && field.name.trim() == name.trim() }
    }

    override fun addField(name: String, kind: FieldKind) {
        if (!fieldNameIsFree(name)) return
        change { it.copy(fields = it.fields + FieldDraft(original = null, name = name.trim(), kind = kind)) }
    }

    /** Renames a field; the layouts follow, and so do my notes when the type is saved. */
    override fun renameField(index: Int, name: String) {
        if (!fieldNameIsFree(name, except = index)) return
        change(structural = true) { it.renameField(index, name.trim()) }
    }

    override fun setFieldDirection(index: Int, direction: FieldDirection) =
        change { draft -> draft.copy(fields = draft.fields.mapIndexed { i, field -> if (i == index) field.copy(dir = direction) else field }) }

    override fun moveField(index: Int, by: Int) = change { draft ->
        val target = index + by
        if (target !in draft.fields.indices) return@change draft
        draft.copy(fields = draft.fields.toMutableList().apply { add(target, removeAt(index)) })
    }

    override fun removeField(index: Int) = change { draft -> draft.copy(fields = draft.fields.filterIndexed { i, _ -> i != index }) }

    override fun selectLayout(index: Int) = mutableState.update { it.copy(layout = index, showAnswer = false) }

    override fun showAnswer(show: Boolean) = mutableState.update { it.copy(showAnswer = show) }

    private fun changeLayout(edit: (TemplateDraft) -> TemplateDraft) {
        val index = mutableState.value.layout
        change { draft -> draft.copy(templates = draft.templates.mapIndexed { i, template -> if (i == index) edit(template) else template }) }
    }

    override fun setLayoutName(name: String) = changeLayout { it.copy(name = name) }
    override fun setLayoutEnabled(enabled: Boolean) = changeLayout { it.copy(enabled = enabled) }
    override fun setLayoutFront(front: String) = changeLayout { it.copy(front = front) }
    override fun setLayoutBack(back: String) = changeLayout { it.copy(back = back) }

    /** A new layout that shows the first field and answers with the second. Not for gap sentences: they have one. */
    override fun addLayout(name: String) {
        val draft = mutableState.value.draft ?: return
        if (draft.kind != NoteTypeKind.Standard) return
        val first = draft.fields.getOrNull(0)?.name.orEmpty()
        val second = draft.fields.getOrNull(1)?.name ?: first
        val layout = TemplateDraft(
            ord = (draft.templates.maxOfOrNull { it.ord } ?: -1) + 1, name = name,
            front = "{{$first}}", back = "{{FrontSide}}<hr class=\"answer\">{{$second}}", stored = false,
        )
        change(structural = true) { it.copy(templates = it.templates + layout) }
        mutableState.update { it.copy(layout = it.draft!!.templates.lastIndex, showAnswer = false) }
    }

    override fun removeLayout() {
        val index = mutableState.value.layout
        if ((mutableState.value.draft?.templates?.size ?: 0) <= 1) return
        change(structural = true) { draft -> draft.copy(templates = draft.templates.filterIndexed { i, _ -> i != index }) }
    }

    override fun save() {
        val draft = mutableState.value.draft ?: return
        viewModelScope.launch {
            val problems = types.save(draft)
            if (problems.isEmpty()) {
                val stored = types.type(typeId)!!
                mutableState.update { it.copy(draft = NoteTypeDraft.of(stored), textVersion = it.textVersion + 1, changed = false, problems = emptyList(), saved = true, sample = types.sampleFields(typeId)) }
            } else {
                mutableState.update { it.copy(problems = problems) }
            }
        }
    }

    override fun savedShown() = mutableState.update { it.copy(saved = false) }

    fun play(tap: PlayTap) = player.play(listOf(tap.item), slow = tap.slow)

    override fun onCleared() = player.stop()
}
