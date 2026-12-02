package io.github.hamidbahreini.remember.review.template

import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind

enum class CardSide { Front, Back }

/** Something a card side can play, in the order it appears. Used for the play buttons and for autoplay. */
sealed interface PlayItem {
    /** An audio file in the media folder. */
    data class File(val fileName: String) : PlayItem

    /** Text read aloud by the phone, in the language [locale] (for example "fr_FR"; [DefaultLocale] = the phone's own voice). */
    data class Tts(val locale: String, val text: String) : PlayItem {
        companion object {
            /** "Undetermined": no language is asked for, the phone's default voice reads the text. */
            const val DefaultLocale = "und"
        }
    }
}

/**
 * One rendered side of a card.
 *
 * @property html an HTML fragment, safe to show
 * @property playItems the audio on this side
 * @property problems mistakes in the template (unknown field, unclosed section), for the template editor
 */
data class RenderedSide(val html: String, val playItems: List<PlayItem>, val problems: List<TemplateProblem>)

/** A mistake in a template. Each one carries the piece of the template it is about, as it is written there. */
sealed interface TemplateProblem {
    /** `{{Nope}}`, `{{#Nope}}` or `{{tts fr_FR:Nope}}`: the note type has no such field. */
    data class UnknownField(val placeholder: String) : TemplateProblem

    /** `{{#Word}}` (or `{{^Word}}`) without its `{{/Word}}`. */
    data class SectionNotClosed(val opening: String, val closing: String) : TemplateProblem

    /** `{{/Word}}` where no section of that name is open. */
    data class NothingToClose(val closing: String) : TemplateProblem
}

/**
 * Turns a card template and the fields of a note into HTML.
 *
 * Supported, as a subset of Anki's syntax (SPEC §5.1):
 * - `{{Field}}`: the content of a field. A text field is wrapped in a `<span>` with its writing direction;
 *   an image field becomes an `<img>`, an audio field a play button.
 * - `{{#Field}}…{{/Field}}` shows the part only if the field has content, `{{^Field}}…{{/Field}}` only if it is empty.
 * - `{{FrontSide}}` (on the back): the rendered front.
 * - `{{cloze:Field}}`: the field with its `{{c1::answer::hint}}` parts hidden or revealed.
 * - `{{tts fr_FR:Field}}`: a button that reads the field aloud in French. `{{tts:Field}}` reads it in the
 *   language of the deck (see `defaultTtsLocale`). Cloze marks are left out: the full sentence is read.
 * - `{{text:Field}}`: the field as plain text.
 * - `[sound:file.mp3]` in a field: a play button.
 *
 * Play buttons are links (see [PlayLinks]). The card view handles them itself, so cards need no JavaScript.
 */
class TemplateRenderer(fieldDefs: List<FieldDef>, private val defaultTtsLocale: String = PlayItem.Tts.DefaultLocale) {
    private val defs: Map<String, FieldDef> = fieldDefs.associateBy { it.name }

    fun render(
        template: String,
        fields: Map<String, String>,
        side: CardSide,
        clozeNumber: Int? = null,
        frontSide: RenderedSide? = null,
    ): RenderedSide = Rendering(fields, side, clozeNumber, frontSide).run(template)

    /** True if [field] has something to show: text, an image or a sound. */
    fun hasContent(field: String, fields: Map<String, String>): Boolean {
        val value = fields[field].orEmpty()
        return HtmlSanitizer.plainText(value).isNotEmpty() || HtmlSanitizer.sanitize(value).contains("<img")
    }

    private inner class Rendering(
        private val fields: Map<String, String>,
        private val side: CardSide,
        private val clozeNumber: Int?,
        private val frontSide: RenderedSide?,
    ) {
        private val out = StringBuilder()
        private val playItems = ArrayList<PlayItem>()
        private val problems = ArrayList<TemplateProblem>()

        /** True while the output is inside an HTML tag of the template, e.g. in `class="gender-{{Gender}}"`. */
        private var insideTag = false

        /** Open sections, innermost last: the field name and whether its content is shown. */
        private val sections = ArrayDeque<Pair<String, Boolean>>()
        private val visible get() = sections.all { it.second }

        fun run(template: String): RenderedSide {
            var position = 0
            for (match in Placeholder.findAll(template)) {
                staticText(template.substring(position, match.range.first))
                placeholder(match.groupValues[1].trim())
                position = match.range.last + 1
            }
            staticText(template.substring(position))
            sections.forEach { problems += TemplateProblem.SectionNotClosed("{{#${it.first}}}", "{{/${it.first}}}") }
            return RenderedSide(out.toString(), playItems, problems)
        }

        private fun staticText(text: String) {
            if (!visible) return
            out.append(text)
            for (c in text) {
                if (c == '<') insideTag = true else if (c == '>') insideTag = false
            }
        }

        private fun placeholder(content: String) {
            when {
                content.startsWith("#") || content.startsWith("^") -> {
                    val name = content.drop(1).trim()
                    if (name !in defs) problems += TemplateProblem.UnknownField("{{$content}}")
                    val show = hasContent(name, fields) == content.startsWith("#")
                    sections.addLast(name to show)
                }
                content.startsWith("/") -> {
                    val name = content.drop(1).trim()
                    if (sections.lastOrNull()?.first == name) sections.removeLast() else problems += TemplateProblem.NothingToClose("{{/$name}}")
                }
                !visible -> Unit
                content == "FrontSide" -> out.append(frontSide?.html.orEmpty())
                content.startsWith("cloze:") -> field(content.removePrefix("cloze:").trim(), content) { cloze(HtmlSanitizer.sanitize(it)) }
                content.startsWith("text:") -> field(content.removePrefix("text:").trim(), content) { escapeText(HtmlSanitizer.plainText(it)) }
                content.startsWith("type:") -> Unit // typing the answer comes in a later phase
                content.startsWith("tts ") || content.startsWith("tts:") -> {
                    val locale = content.removePrefix("tts").substringBefore(':').trim().ifEmpty { defaultTtsLocale }
                    field(content.substringAfter(':', "").trim(), content) { value ->
                        // The whole sentence is read: "Je {{c1::suis}} là." is spoken as "Je suis là."
                        val text = HtmlSanitizer.plainText(ClozeDeletion.replace(removeSounds(value)) { it.groupValues[2] })
                        if (text.isEmpty()) "" else playButton(PlayItem.Tts(locale, text), "play tts")
                    }
                }
                else -> plainField(content)
            }
        }

        /** Looks up the field [name] and appends what [render] makes of its value. */
        private fun field(name: String, placeholder: String, render: (String) -> String) {
            if (name !in defs) {
                problems += TemplateProblem.UnknownField("{{$placeholder}}")
                if (!insideTag) out.append("<span class=\"template-error\">{unknown field: ${escapeText(name)}}</span>")
                return
            }
            out.append(render(fields[name].orEmpty()))
        }

        private fun plainField(name: String) = field(name, name) { value ->
            val def = defs.getValue(name)
            when {
                // Inside a tag only plain text is safe: `<img src="{{Picture}}">`, `class="gender-{{Gender}}"`.
                insideTag -> when (def.kind) {
                    FieldKind.Image -> HtmlSanitizer.mediaUrl(value).orEmpty()
                    else -> HtmlSanitizer.escapeAttribute(HtmlSanitizer.plainText(value))
                }
                def.kind == FieldKind.Image -> HtmlSanitizer.mediaUrl(value)?.let { "<img class=\"${cssClass(name)}\" src=\"$it\" alt=\"\">" }.orEmpty()
                def.kind == FieldKind.Audio -> value.trim().takeIf { HtmlSanitizer.mediaUrl(it) != null }?.let { playButton(PlayItem.File(it), "play") }.orEmpty()
                !hasContent(name, fields) && !SoundTag.containsMatchIn(value) -> ""
                else -> "<span class=\"${cssClass(name)}\" dir=\"${direction(def)}\">${sounds(HtmlSanitizer.sanitize(value))}</span>"
            }
        }

        private fun cloze(html: String): String = sounds(
            ClozeDeletion.replace(html) { match ->
                val number = match.groupValues[1].toInt()
                val answer = match.groupValues[2]
                val hint = match.groupValues[3]
                when {
                    number != clozeNumber -> answer
                    side == CardSide.Front -> "<span class=\"cloze\">[${hint.ifEmpty { "..." }}]</span>"
                    else -> "<span class=\"cloze\">$answer</span>"
                }
            },
        )

        /** Replaces every `[sound:file]` with a play button. */
        private fun sounds(html: String): String = SoundTag.replace(html) { match ->
            val file = match.groupValues[1].trim()
            if (HtmlSanitizer.mediaUrl(file) == null) "" else playButton(PlayItem.File(file), "play")
        }

        private fun removeSounds(html: String): String = SoundTag.replace(html, "")

        private fun playButton(item: PlayItem, cssClasses: String): String {
            playItems += item
            return PlayLinks.buttons(item, cssClasses)
        }
    }

    private fun cssClass(fieldName: String) = "field field-" + fieldName.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun direction(def: FieldDef) = when (def.dir) {
        FieldDirection.Ltr -> "ltr"
        FieldDirection.Rtl -> "rtl"
        FieldDirection.Auto -> "auto"
    }

    private fun escapeText(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    companion object {
        // A placeholder never contains braces, which keeps cloze text like {{c1::x}} in a template out of the way.
        private val Placeholder = Regex("""\{\{([^{}]+)\}\}""")
        private val SoundTag = Regex("""\[sound:([^\]]+)\]""")
        internal val ClozeDeletion = Regex("""\{\{c(\d+)::(.*?)(?:::(.*?))?\}\}""", RegexOption.DOT_MATCHES_ALL)

        /** The cloze numbers used in [text], in ascending order: "{{c2::a}} {{c1::b}}" gives 1, 2. */
        fun clozeNumbers(text: String): List<Int> =
            ClozeDeletion.findAll(text).map { it.groupValues[1].toInt() }.filter { it >= 1 }.distinct().sorted().toList()

        /** The fields that a template shows with `{{cloze:Field}}`. */
        fun clozeFields(template: String): List<String> =
            Placeholder.findAll(template).map { it.groupValues[1].trim() }.filter { it.startsWith("cloze:") }.map { it.removePrefix("cloze:").trim() }.distinct().toList()
    }
}
