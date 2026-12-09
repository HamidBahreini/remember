package io.github.hamidbahreini.remember.data.interop

/** A note read from text: the line it starts on (counted from 1, as in the pasted text) and its fields. */
data class ParsedNote(val line: Int, val fields: Map<String, String>)

/** Why a line of the text can't become a note. */
sealed interface LineProblem {
    val line: Int

    /** The line has [found] fields; [expected] is what the header line (or, without one, the prompt) has. */
    data class ColumnCount(override val line: Int, val found: Int, val expected: Int) : LineProblem

    /** A field the cards need is empty. */
    data class EmptyField(override val line: Int, val field: String) : LineProblem

    /** A Cloze sentence without a gap `{{c1::…}}`. */
    data class NoGap(override val line: Int) : LineProblem

    /** The header line has no column for a field the cards need, so no line can be added. */
    data class MissingColumn(override val line: Int, val field: String) : LineProblem
}

/** Something worth knowing that doesn't keep a line from being added. */
sealed interface ImportWarning {
    /** A column of the header line that no field takes (for example a "#" column); it is left out. */
    data class UnusedColumn(val name: String) : ImportWarning

    /** A French noun whose article doesn't show its gender (l', les, des), and no gender was given. */
    data class NoGender(val line: Int, val word: String) : ImportWarning
}

/** What the text holds: the notes, in its order, and the lines that can't become one. */
data class ParsedText(val notes: List<ParsedNote>, val problems: List<LineProblem>, val warnings: List<ImportWarning>)

/**
 * Reads cards from text that a chatbot wrote, or from a text file (SPEC §9.2), without any cleaning by hand: a code
 * block (only its inside counts, so the chatbot's other words don't), a Markdown table (outer pipes, the line under the
 * header, `\|`), lines with fields separated by " | ", tab-separated lines, or CSV with quotes (commas, or semicolons
 * as a French spreadsheet writes them). A header line maps the columns by name; without one they must be in the
 * prompt's order. Each field: `**bold**` and `*italic*` become HTML, `<br>` a line break, other text stays as written.
 */
object CardTextParser {

    fun parse(text: String, type: CardImportType): ParsedText {
        val lines = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .mapIndexed { index, line -> NumberedLine(index + 1, line) }
        val considered = insideCodeBlocks(lines) ?: lines
        val rows = when {
            considered.any { hasPipe(it.text) } -> considered.filter { hasPipe(it.text) }.map { Row(it.line, splitPipes(withoutListMarker(it.text))) }.filterNot { isTableRule(it.cells) }
            considered.any { '\t' in it.text } -> considered.filter { '\t' in it.text }.map { Row(it.line, withoutListMarker(it.text).split('\t')) }
            else -> csvRows(considered)
        }.map { row -> row.copy(cells = row.cells.map(String::trim)) }
        return read(rows, type)
    }

    /** What a first field is compared by, to find a note twice: without markup, case or extra spaces. */
    fun sameKey(value: String): String =
        Tag.replace(value, " ").replace("&nbsp;", " ").replace("&amp;", "&").replace('\u2019', '\'').replace('\u00A0', ' ')
            .lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    /** Text without markup, to show a field in a list. */
    fun plain(value: String): String =
        Tag.replace(value.replace("<br>", " "), "").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").trim()

    private data class NumberedLine(val line: Int, val text: String)

    private data class Row(val line: Int, val cells: List<String>)

    private fun read(rows: List<Row>, type: CardImportType): ParsedText {
        if (rows.isEmpty()) return ParsedText(emptyList(), emptyList(), emptyList())
        val warnings = mutableListOf<ImportWarning>()
        val problems = mutableListOf<LineProblem>()

        // The header line is the first that names columns: a chatbot may write a line or two before its table.
        val headerIndex = rows.indexOfFirst { isHeader(it.cells, type) }
        val headerRow = rows.getOrNull(headerIndex)
        val mapping: List<ImportColumn?> = if (headerRow == null) type.columns else headerMapping(headerRow.cells, type, warnings)
        if (headerRow != null) {
            val missing = type.columns.filter { it.required && it !in mapping }
            if (missing.isNotEmpty()) {
                return ParsedText(emptyList(), missing.map { LineProblem.MissingColumn(headerRow.line, it.field) }, warnings)
            }
        }

        val notes = mutableListOf<ParsedNote>()
        val headerKeys = headerRow?.cells?.map(ImportColumn::key)
        rows.forEachIndexed { index, row ->
            if (index == headerIndex) return@forEachIndexed
            // Lines before the header line are read as lines without one.
            val underHeader = headerRow != null && index > headerIndex
            // A chatbot repeats the header line when it writes the cards as several tables.
            if (underHeader && row.cells.map(ImportColumn::key) == headerKeys) return@forEachIndexed
            val columns = if (underHeader) mapping else type.columns
            val cells = row.cells.toMutableList()
            while (cells.size > columns.size && cells.last().isEmpty()) cells.removeAt(cells.lastIndex)
            // Without a header line a missing field can't be told from a missing column, so the count must fit. Under
            // one, a line may leave out its last field (an empty one), no more: a line with a "|" in a sentence is no card.
            val fewest = if (underHeader) maxOf(1, columns.size - 1) else type.minColumns
            if (cells.size > columns.size || cells.size < fewest) {
                problems += LineProblem.ColumnCount(row.line, cells.size, if (underHeader) columns.size else type.minColumns)
                return@forEachIndexed
            }
            while (cells.size < columns.size) cells += ""
            val fields = linkedMapOf<String, String>()
            columns.forEachIndexed { column, field -> if (field != null) fields[field.field] = clean(cells[column]) }
            val problem = checked(row.line, fields, type, warnings)
            if (problem != null) problems += problem else notes += ParsedNote(row.line, fields)
        }
        return ParsedText(notes, problems, warnings)
    }

    /** A header line names at least two of the type's columns (a line of cards names none). */
    private fun isHeader(cells: List<String>, type: CardImportType): Boolean =
        cells.count { cell -> type.columns.any { ImportColumn.key(cell) in it.keys } } >= 2

    private fun headerMapping(cells: List<String>, type: CardImportType, warnings: MutableList<ImportWarning>): List<ImportColumn?> {
        val taken = mutableSetOf<ImportColumn>()
        return cells.map { cell ->
            val column = type.columns.firstOrNull { ImportColumn.key(cell) in it.keys && it !in taken }
            if (column != null) taken += column else if (ImportColumn.key(cell).isNotEmpty()) warnings += ImportWarning.UnusedColumn(cell)
            column
        }
    }

    /** The problem that keeps the note from being added, if any; fills in what the type can tell by itself. */
    private fun checked(line: Int, fields: MutableMap<String, String>, type: CardImportType, warnings: MutableList<ImportWarning>): LineProblem? {
        type.columns.firstOrNull { it.required && fields[it.field].isNullOrBlank() }?.let { return LineProblem.EmptyField(line, it.field) }
        when (type) {
            CardImportType.Cloze -> if (!Gap.containsMatchIn(fields.getValue("Text"))) return LineProblem.NoGap(line)
            CardImportType.FrenchWord -> {
                val word = fields.getValue("Word")
                val gender = gender(fields["Gender"].orEmpty()).ifEmpty { genderFromArticle(word) }
                fields["Gender"] = gender
                if (gender.isEmpty() && hidesGender(word)) warnings += ImportWarning.NoGender(line, plain(word))
            }
            else -> Unit
        }
        return null
    }

    private fun gender(raw: String): String = when (raw.lowercase().replace(".", "").trim()) {
        "m", "masc", "masculin", "masculine", "male" -> "m"
        "f", "fem", "fém", "feminin", "féminin", "feminine", "féminine", "female" -> "f"
        "", "-", "–", "—", "/", "n/a", "na", "none", "aucun" -> ""
        else -> raw.trim()
    }

    private fun genderFromArticle(word: String): String {
        val text = sameKey(word)
        return when {
            text.startsWith("le ") || text.startsWith("un ") -> "m"
            text.startsWith("la ") || text.startsWith("une ") -> "f"
            else -> ""
        }
    }

    private fun hidesGender(word: String): Boolean = sameKey(word).let { it.startsWith("l'") || it.startsWith("les ") || it.startsWith("des ") }

    /** The lines inside code blocks (```), or null if the text has none. */
    private fun insideCodeBlocks(lines: List<NumberedLine>): List<NumberedLine>? {
        if (lines.none { it.text.trimStart().startsWith("```") }) return null
        val inside = mutableListOf<NumberedLine>()
        var open = false
        for (line in lines) {
            if (line.text.trimStart().startsWith("```")) open = !open else if (open) inside += line
        }
        return inside
    }

    private fun hasPipe(line: String): Boolean = line.replace("\\|", "").contains('|')

    /** A line written as a list item ("- ", "1. "), as a chatbot sometimes does outside a code block. */
    private fun withoutListMarker(line: String): String = if (line.trimStart().startsWith("|")) line else ListMarker.replaceFirst(line, "")

    /**
     * The fields of a " | " line. A line that starts with "|" is a Markdown table row, whose outer pipes are no
     * separators; otherwise a "|" at the end separates an empty last field.
     */
    private fun splitPipes(line: String): List<String> {
        var text = line.trim()
        if (text.startsWith("|")) {
            text = text.substring(1)
            if (text.endsWith("|") && !text.endsWith("\\|")) text = text.dropLast(1)
        }
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length && text[i + 1] == '|' -> {
                    cell.append('|')
                    i++
                }
                c == '|' -> {
                    cells += cell.toString()
                    cell.clear()
                }
                else -> cell.append(c)
            }
            i++
        }
        cells += cell.toString()
        return cells
    }

    /** The line under a Markdown table's header: `|---|:---:|`. */
    private fun isTableRule(cells: List<String>): Boolean = cells.isNotEmpty() && cells.all { TableRule.matches(it.trim()) }

    /** CSV (RFC 4180): quotes around a field may hold the separator, `""` and line breaks. */
    private fun csvRows(lines: List<NumberedLine>): List<Row> {
        val first = lines.firstOrNull { it.text.isNotBlank() }?.text ?: return emptyList()
        val separator = if (first.count { it == ';' } > first.count { it == ',' }) ';' else ','
        val rows = mutableListOf<Row>()
        var cells = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var start = 0
        for (line in lines) {
            if (!quoted) {
                if (line.text.isBlank()) continue
                start = line.line
            }
            val text = line.text
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (quoted) {
                    if (c == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            quoted = false
                        }
                    } else {
                        cell.append(c)
                    }
                } else {
                    when (c) {
                        '"' -> if (cell.isBlank()) {
                            cell.clear()
                            quoted = true
                        } else {
                            cell.append(c)
                        }
                        separator -> {
                            cells += cell.toString()
                            cell.clear()
                        }
                        else -> cell.append(c)
                    }
                }
                i++
            }
            if (quoted) {
                cell.append('\n')
            } else {
                cells += cell.toString()
                cell.clear()
                rows += Row(start, cells)
                cells = mutableListOf()
            }
        }
        if (quoted) {
            cells += cell.toString()
            rows += Row(start, cells)
        }
        return rows
    }

    /** One field as the note keeps it: HTML, with the chatbot's Markdown turned into it. */
    internal fun clean(cell: String): String {
        var text = cell.trim()
        if (text.length >= 2 && text.startsWith('`') && text.endsWith('`')) text = text.trim('`').trim()
        text = LineBreak.replace(text, "\n")
        text = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        text = Bold.replace(text) { "<b>${it.groupValues[1]}</b>" }
        text = Italic.replace(text) { "<i>${it.groupValues[1]}</i>" }
        // French typography: a space before ? ! : ; that never breaks the line (SPEC §5.7).
        text = SpaceBeforePunctuation.replace(text, "\u00A0$1")
        return text.split('\n').map(String::trim).filter { it.isNotEmpty() }.joinToString("<br>")
    }

    private val Tag = Regex("<[^>]*>")
    private val SpaceBeforePunctuation = Regex(""" ([?!:;])""")
    private val Gap = Regex("""\{\{c\d+::""")
    private val TableRule = Regex("""^:?-+:?$""")
    private val ListMarker = Regex("""^\s*(?:[-*•]|\d{1,3}[.)])\s+""")
    private val LineBreak = Regex("""(?i)<br\s*/?>""")
    private val Bold = Regex("""\*\*(?!\s)(.+?)(?<!\s)\*\*""")
    private val Italic = Regex("""(?<![*\w])\*(?![\s*])([^*\n]+?)(?<![\s*])\*(?![*\w])""")
}
