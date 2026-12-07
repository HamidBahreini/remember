package io.github.hamidbahreini.remember.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.data.dao.PromptOverrideDao
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A prompt template (SPEC §6.3): Markdown with `{{variables}}`, and a version number in a short header:
 * ```
 * ---
 * version: 1
 * ---
 * The text…
 * ```
 */
data class PromptTemplate(val name: String, val version: Int, val body: String) {

    /** The variables the text uses, in the order they first appear. */
    val variables: List<String> get() = Variable.findAll(body).map { it.groupValues[1] }.distinct().toList()

    /** The text with each `{{name}}` replaced by its value; a variable without a value is an error. */
    fun render(values: Map<String, String>): String {
        val missing = variables - values.keys
        require(missing.isEmpty()) { "template $name needs ${missing.joinToString()}" }
        return Variable.replace(body) { values.getValue(it.groupValues[1]) }.trim()
    }

    companion object {
        private val Variable = Regex("""\{\{\s*([a-z_]+)\s*\}\}""")
        private val Header = Regex("""\A---\s*\n(.*?)\n---\s*\n""", RegexOption.DOT_MATCHES_ALL)
        private val VersionLine = Regex("""(?m)^version:\s*(\d+)\s*$""")

        /** Reads a template file; null if its header has no version. */
        fun parse(name: String, text: String): PromptTemplate? {
            val normalized = text.replace("\r\n", "\n")
            val header = Header.find(normalized) ?: return null
            val version = VersionLine.find(header.groupValues[1])?.groupValues?.get(1)?.toIntOrNull() ?: return null
            return PromptTemplate(name, version, normalized.substring(header.range.last + 1))
        }
    }
}

/**
 * The prompt templates: the app's own in `assets/prompts/`, or my edited version of one where I saved one (Settings →
 * Advanced → Prompts, a later task; kept in the database).
 */
@Singleton
class PromptTemplates(private val read: (String) -> String?, private val overrides: PromptOverrideDao) {

    @Inject
    constructor(@ApplicationContext context: Context, overrides: PromptOverrideDao) : this(
        { path ->
            try {
                context.assets.open(path).bufferedReader().use { it.readText() }
            } catch (_: FileNotFoundException) {
                null
            }
        },
        overrides,
    )

    /** The template [name] to use: my edited version if I saved one, else the app's own. */
    suspend fun get(name: String): PromptTemplate {
        val override = overrides.byName(name)
        if (override != null) return PromptTemplate(name, override.baseVersion, override.content)
        return builtIn(name)
    }

    /** The app's own template [name]. */
    suspend fun builtIn(name: String): PromptTemplate = withContext(Dispatchers.IO) {
        val text = read("$Folder/$name.md") ?: error("no prompt template $name")
        PromptTemplate.parse(name, text) ?: error("prompt template $name has no version")
    }

    companion object {
        const val Folder = "prompts"
    }
}
