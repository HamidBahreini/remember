package io.github.hamidbahreini.remember.settings

import io.github.hamidbahreini.remember.data.backup.BackupFormat
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * The settings as `settings.json` in a backup (SPEC §9), and back.
 *
 * It holds every setting of [AppSettings] with its type, and the app language (which Android keeps, not the
 * settings file). API keys are never in it: they live in a separate, encrypted file (`ApiKeyStore`) that backups don't read.
 */
@Singleton
class SettingsBackup @Inject constructor(
    private val settings: AppSettings,
    private val language: AppLanguageManager,
) {
    suspend fun export(): ByteArray {
        val values = settings.backupValues().entries.sortedBy { it.key }.mapNotNull { (key, value) -> SettingValue.of(key, value) }
        val file = SettingsFile(appLanguage = language.current().tag, settings = values)
        return BackupFormat.json.encodeToString(SettingsFile.serializer(), file).toByteArray()
    }

    /** Replaces the settings with those of a backup. The app language changes too, if the backup has one. */
    suspend fun import(bytes: ByteArray) {
        val file = parse(bytes) ?: throw IllegalArgumentException("settings.json can't be read")
        settings.restoreValues(file.settings.mapNotNull { setting -> setting.value()?.let { setting.key to it } }.toMap())
        AppLanguage.fromTag(file.appLanguage)?.takeIf { it != language.current() }?.let(language::set)
    }

    companion object {
        /** The settings in [bytes], or null if they are not a settings file. */
        fun parse(bytes: ByteArray): SettingsFile? = try {
            BackupFormat.json.decodeFromString(SettingsFile.serializer(), bytes.decodeToString())
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

@Serializable
data class SettingsFile(val appLanguage: String? = null, val settings: List<SettingValue> = emptyList())

/** One setting with its type: "string", "boolean", "int", "long", "float", "double" or "strings" (a set). */
@Serializable
data class SettingValue(val key: String, val type: String, val value: String? = null, val values: List<String>? = null) {
    /** The value as the settings store keeps it, or null if the type is unknown or the value can't be read. */
    fun value(): Any? = when (type) {
        "string" -> value
        "boolean" -> value?.toBooleanStrictOrNull()
        "int" -> value?.toIntOrNull()
        "long" -> value?.toLongOrNull()
        "float" -> value?.toFloatOrNull()
        "double" -> value?.toDoubleOrNull()
        "strings" -> values?.toSet()
        else -> null
    }

    companion object {
        fun of(key: String, value: Any): SettingValue? = when (value) {
            is String -> SettingValue(key, "string", value)
            is Boolean -> SettingValue(key, "boolean", value.toString())
            is Int -> SettingValue(key, "int", value.toString())
            is Long -> SettingValue(key, "long", value.toString())
            is Float -> SettingValue(key, "float", value.toString())
            is Double -> SettingValue(key, "double", value.toString())
            is Set<*> -> SettingValue(key, "strings", values = value.filterIsInstance<String>().sorted())
            else -> null
        }
    }
}
