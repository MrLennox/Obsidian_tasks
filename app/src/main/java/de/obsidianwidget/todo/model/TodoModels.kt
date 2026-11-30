package de.obsidianwidget.todo.model

import kotlinx.serialization.Serializable

@Serializable
enum class TaskPriority(
    val rank: Int,
    val symbol: String,
    val labelDe: String
) {
    HIGHEST(0, "🔺", "Höchste"),
    HIGH(1, "⏫", "Hoch"),
    MEDIUM(2, "🔼", "Mittel"),
    NORMAL(3, "", "Normal"),
    LOW(4, "🔽", "Niedrig"),
    LOWEST(5, "⏬", "Niedrigste")
}

@Serializable
enum class CompletionFormat(val labelDe: String) {
    OBSIDIAN_TASKS("Obsidian Tasks (✅ YYYY-MM-DD)"),
    DATAVIEW("Dataview ([completion:: YYYY-MM-DD])"),
    PLAIN("Einfach (nur - [x])")
}

@Serializable
enum class TodoGroupingMode(val labelDe: String) {
    PAGE_AND_HEADING("Seite & Überschrift"),
    PAGE_ONLY("Nur Seite"),
    HEADING_ONLY("Nur Überschrift"),
    FLAT("Flache Liste")
}

@Serializable
data class TodoItem(
    val id: String,
    val cleanTitle: String,
    val rawLine: String,
    val documentUri: String,
    val relativePath: String,
    val noteName: String,
    val lineNumber: Int,
    val dueDate: String? = null,
    val priority: TaskPriority = TaskPriority.NORMAL,
    val heading: String? = null,
    val headingChain: List<String> = emptyList()
)

@Serializable
data class WidgetSnapshot(
    val vaultConfigured: Boolean = false,
    val vaultName: String = "",
    val items: List<TodoItem> = emptyList(),
    val totalOpenCount: Int = 0,
    val lastUpdatedEpochMs: Long = 0L,
    val errorMessage: String? = null,
    val groupingMode: TodoGroupingMode = TodoGroupingMode.PAGE_AND_HEADING
)

@Serializable
data class DailyNoteItem(
    val id: String,
    val title: String,
    val relativePath: String,
    val documentUri: String,
    val lastModifiedEpochMs: Long = 0L,
    val sortDateKey: String = "",
    val previewSnippet: String = ""
)

@Serializable
data class DailyNotesSnapshot(
    val vaultConfigured: Boolean = false,
    val folderPath: String = "Daily Notes",
    val notes: List<DailyNoteItem> = emptyList(),
    val totalCount: Int = 0,
    val lastUpdatedEpochMs: Long = 0L,
    val errorMessage: String? = null,
    val previewLines: Int = 1
)

sealed class TodoDisplayRow {
    data class PageHeader(
        val relativePath: String,
        val noteName: String,
        val count: Int
    ) : TodoDisplayRow()

    data class HeadingHeader(
        val heading: String,
        val scopeKey: String
    ) : TodoDisplayRow()

    data class TaskEntry(
        val item: TodoItem,
        val showNoteInMeta: Boolean,
        val showHeadingInMeta: Boolean
    ) : TodoDisplayRow()
}
