package de.obsidianwidget.todo.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import de.obsidianwidget.todo.model.CompletionFormat
import de.obsidianwidget.todo.model.TodoGroupingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.appSettingsDataStore by preferencesDataStore(name = "obsidian_todo_settings")

data class UserSettings(
    val vaultTreeUri: String? = null,
    val vaultDisplayName: String = "",
    val quickAddFile: String = DEFAULT_QUICK_ADD_FILE,
    val completionFormat: CompletionFormat = CompletionFormat.OBSIDIAN_TASKS,
    val groupingMode: TodoGroupingMode = TodoGroupingMode.PAGE_AND_HEADING,
    val excludedFiles: List<String> = emptyList(),
    val excludedHeadings: List<String> = emptyList(),
    val dailyNotesFolder: String = DEFAULT_DAILY_NOTES_FOLDER,
    val dailyNotePreviewLines: Int = DEFAULT_DAILY_NOTE_PREVIEW_LINES
) {
    companion object {
        const val DEFAULT_QUICK_ADD_FILE = "Inbox.md"
        const val DEFAULT_DAILY_NOTES_FOLDER = "Daily Notes"
        const val DEFAULT_DAILY_NOTE_PREVIEW_LINES = 1
        const val MAX_DAILY_NOTE_PREVIEW_LINES = 15
    }
}

object AppSettings {

    private val KEY_VAULT_TREE_URI = stringPreferencesKey("vault_tree_uri")
    private val KEY_VAULT_DISPLAY_NAME = stringPreferencesKey("vault_display_name")
    private val KEY_QUICK_ADD_FILE = stringPreferencesKey("quick_add_file")
    private val KEY_COMPLETION_FORMAT = stringPreferencesKey("completion_format")
    private val KEY_GROUPING_MODE = stringPreferencesKey("grouping_mode")
    private val KEY_EXCLUDED_FILES = stringPreferencesKey("excluded_files")
    private val KEY_EXCLUDED_HEADINGS = stringPreferencesKey("excluded_headings")
    private val KEY_DAILY_NOTES_FOLDER = stringPreferencesKey("daily_notes_folder")
    private val KEY_DAILY_NOTE_PREVIEW_LINES = intPreferencesKey("daily_note_preview_lines")

    fun observe(context: Context): Flow<UserSettings> {
        return context.applicationContext.appSettingsDataStore.data.map { prefs ->
            val formatName = prefs[KEY_COMPLETION_FORMAT]
            val format = CompletionFormat.entries.firstOrNull { it.name == formatName }
                ?: CompletionFormat.OBSIDIAN_TASKS

            val groupingName = prefs[KEY_GROUPING_MODE]
            val grouping = TodoGroupingMode.entries.firstOrNull { it.name == groupingName }
                ?: TodoGroupingMode.PAGE_AND_HEADING

            val dailyFolder = prefs[KEY_DAILY_NOTES_FOLDER] ?: UserSettings.DEFAULT_DAILY_NOTES_FOLDER
            val previewLines = (prefs[KEY_DAILY_NOTE_PREVIEW_LINES]
                ?: UserSettings.DEFAULT_DAILY_NOTE_PREVIEW_LINES)
                .coerceIn(0, UserSettings.MAX_DAILY_NOTE_PREVIEW_LINES)

            UserSettings(
                vaultTreeUri = prefs[KEY_VAULT_TREE_URI],
                vaultDisplayName = prefs[KEY_VAULT_DISPLAY_NAME].orEmpty(),
                quickAddFile = prefs[KEY_QUICK_ADD_FILE]?.takeIf { it.isNotBlank() }
                    ?: UserSettings.DEFAULT_QUICK_ADD_FILE,
                completionFormat = format,
                groupingMode = grouping,
                excludedFiles = decodeList(prefs[KEY_EXCLUDED_FILES]),
                excludedHeadings = decodeList(prefs[KEY_EXCLUDED_HEADINGS]),
                dailyNotesFolder = dailyFolder,
                dailyNotePreviewLines = previewLines
            )
        }
    }

    suspend fun getSnapshot(context: Context): UserSettings {
        return observe(context).first()
    }

    suspend fun setVault(context: Context, treeUri: String, displayName: String) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_VAULT_TREE_URI] = treeUri
            prefs[KEY_VAULT_DISPLAY_NAME] = displayName
        }
    }

    suspend fun clearVault(context: Context) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs.remove(KEY_VAULT_TREE_URI)
            prefs.remove(KEY_VAULT_DISPLAY_NAME)
        }
    }

    suspend fun setQuickAddFile(context: Context, relativePath: String) {
        val cleaned = relativePath.trim().ifEmpty { UserSettings.DEFAULT_QUICK_ADD_FILE }
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_QUICK_ADD_FILE] = cleaned
        }
    }

    suspend fun setCompletionFormat(context: Context, format: CompletionFormat) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_COMPLETION_FORMAT] = format.name
        }
    }

    suspend fun setGroupingMode(context: Context, mode: TodoGroupingMode) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_GROUPING_MODE] = mode.name
        }
    }

    suspend fun addExcludedFile(context: Context, pattern: String) {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty()) return
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            val current = decodeList(prefs[KEY_EXCLUDED_FILES])
            if (current.none { it.equals(trimmed, ignoreCase = true) }) {
                prefs[KEY_EXCLUDED_FILES] = encodeList(current + trimmed)
            }
        }
    }

    suspend fun removeExcludedFile(context: Context, pattern: String) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            val current = decodeList(prefs[KEY_EXCLUDED_FILES])
            prefs[KEY_EXCLUDED_FILES] = encodeList(current.filterNot { it.equals(pattern, ignoreCase = true) })
        }
    }

    suspend fun addExcludedHeading(context: Context, pattern: String) {
        val trimmed = pattern.trim().trimStart('#').trim()
        if (trimmed.isEmpty()) return
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            val current = decodeList(prefs[KEY_EXCLUDED_HEADINGS])
            if (current.none { it.equals(trimmed, ignoreCase = true) }) {
                prefs[KEY_EXCLUDED_HEADINGS] = encodeList(current + trimmed)
            }
        }
    }

    suspend fun removeExcludedHeading(context: Context, pattern: String) {
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            val current = decodeList(prefs[KEY_EXCLUDED_HEADINGS])
            prefs[KEY_EXCLUDED_HEADINGS] = encodeList(current.filterNot { it.equals(pattern, ignoreCase = true) })
        }
    }

    suspend fun setDailyNotesFolder(context: Context, folderPath: String) {
        val cleaned = folderPath.trim().replace('\\', '/').trim('/')
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_DAILY_NOTES_FOLDER] = cleaned
        }
    }

    suspend fun setDailyNotePreviewLines(context: Context, lines: Int) {
        val clamped = lines.coerceIn(0, UserSettings.MAX_DAILY_NOTE_PREVIEW_LINES)
        context.applicationContext.appSettingsDataStore.edit { prefs ->
            prefs[KEY_DAILY_NOTE_PREVIEW_LINES] = clamped
        }
    }

    private fun decodeList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun encodeList(items: List<String>): String {
        return items.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }
}
