package de.obsidianwidget.todo.parser

import de.obsidianwidget.todo.model.CompletionFormat
import de.obsidianwidget.todo.model.DailyNoteItem
import de.obsidianwidget.todo.model.TaskPriority
import de.obsidianwidget.todo.model.TodoDisplayRow
import de.obsidianwidget.todo.model.TodoGroupingMode
import de.obsidianwidget.todo.model.TodoItem
import java.security.MessageDigest
import java.time.LocalDate

object VaultTaskParser {

    private val fenceStartRegex = Regex("""^\s*(`{3,}|~{3,})""")
    private val headingRegex = Regex("""^\s*(#{1,6})\s+(.+?)\s*#*$""")
    private val openTaskRegex = Regex("""^(\s*(?:[-*+]|\d+\.)\s+\[)( )(\]\s+)(.+)$""")

    private val tasksDueRegex = Regex("""📅\s*(\d{4}-\d{2}-\d{2})""")
    private val tasksScheduledRegex = Regex("""⏳\s*(\d{4}-\d{2}-\d{2})""")
    private val dataviewDueRegex = Regex(
        """[\[\(](?:due|fällig)::\s*(\d{4}-\d{2}-\d{2})[\]\)]""",
        RegexOption.IGNORE_CASE
    )
    private val dataviewScheduledRegex = Regex(
        """[\[\(]scheduled::\s*(\d{4}-\d{2}-\d{2})[\]\)]""",
        RegexOption.IGNORE_CASE
    )
    private val dataviewPriorityRegex = Regex(
        """[\[\(]priority::\s*(highest|high|medium|low|lowest)[\]\)]""",
        RegexOption.IGNORE_CASE
    )

    private val dataviewBracketFieldRegex = Regex("""\[[a-zA-ZäöüÄÖÜß_-]+::[^\]]*]""")
    private val dataviewParenFieldRegex = Regex("""\([a-zA-ZäöüÄÖÜß_-]+::[^)]*\)""")
    private val tasksDateMetaRegex = Regex("""[📅⏳🛫➕✅]\s*\d{4}-\d{2}-\d{2}""")
    private val tasksRecurrenceRegex = Regex("""🔁\s*[^📅⏳🛫➕✅🔺⏫🔼🔽⏬\[\]\(\)]+""")
    private val tasksPriorityEmojiRegex = Regex("""[🔺⏫🔼🔽⏬]""")

    private val wikiLinkAliasRegex = Regex("""\[\[([^\]|]+)\|([^\]]+)]]""")
    private val wikiLinkSimpleRegex = Regex("""\[\[([^\]]+)]]""")
    private val markdownLinkRegex = Regex("""\[([^\]]+)]\([^)]+\)""")
    private val multiSpaceRegex = Regex("""\s{2,}""")
    private val previewPrefixRegex = Regex("""^(?:#{1,6}\s*|[-*+]\s+\[[ xX]\]\s*|[-*+]\s+|>\s*)+""")
    private val leadingIsoDateRegex = Regex("""^(\d{4}-\d{2}-\d{2})""")

    /**
     * Parses open Markdown tasks from a note's contents, skipping fenced code blocks,
     * tracking the active heading hierarchy, and extracting Obsidian Tasks / Dataview metadata.
     */
    fun parseMarkdown(
        content: String,
        documentUri: String,
        relativePath: String
    ): List<TodoItem> {
        if (content.isBlank()) return emptyList()

        val noteName = relativePath
            .substringAfterLast('/')
            .removeSuffix(".md")
            .removeSuffix(".MD")
        val lines = content.split('\n')
        val result = mutableListOf<TodoItem>()

        var activeFenceChar: Char? = null
        var activeFenceLen = 0
        val headingStack = mutableListOf<Pair<Int, String>>()

        for ((index, rawLineWithCr) in lines.withIndex()) {
            val line = rawLineWithCr.trimEnd('\r')

            val fenceMatch = fenceStartRegex.find(line)
            if (fenceMatch != null) {
                val marker = fenceMatch.groupValues[1]
                val markerChar = marker[0]
                if (activeFenceChar == null) {
                    activeFenceChar = markerChar
                    activeFenceLen = marker.length
                    continue
                } else if (markerChar == activeFenceChar &&
                    marker.length >= activeFenceLen &&
                    line.trim().all { it == markerChar }
                ) {
                    activeFenceChar = null
                    activeFenceLen = 0
                    continue
                }
            }
            if (activeFenceChar != null) continue

            val headingMatch = headingRegex.matchEntire(line)
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val cleanedHeading = cleanTaskTitle(headingMatch.groupValues[2])
                headingStack.removeAll { it.first >= level }
                if (cleanedHeading.isNotBlank()) {
                    headingStack.add(level to cleanedHeading)
                }
                continue
            }

            val taskMatch = openTaskRegex.matchEntire(line) ?: continue
            val rawBody = taskMatch.groupValues[4]
            val dueDate = extractDueDate(rawBody)
            val priority = extractPriority(rawBody)
            val cleanTitle = cleanTaskTitle(rawBody)

            result.add(
                TodoItem(
                    id = computeStableId(relativePath, index, line),
                    cleanTitle = cleanTitle,
                    rawLine = line,
                    documentUri = documentUri,
                    relativePath = relativePath,
                    noteName = noteName,
                    lineNumber = index,
                    dueDate = dueDate,
                    priority = priority,
                    heading = headingStack.lastOrNull()?.second,
                    headingChain = headingStack.map { it.second }
                )
            )
        }
        return result
    }

    fun sortTasks(items: List<TodoItem>): List<TodoItem> {
        return items.sortedWith(
            compareBy<TodoItem>(
                { it.dueDate == null },
                { it.dueDate ?: "9999-12-31" },
                { it.priority.rank },
                { it.relativePath.lowercase() },
                { it.lineNumber }
            )
        )
    }

    fun isPathExcluded(relativePath: String, excludedFiles: List<String>): Boolean {
        if (excludedFiles.isEmpty()) return false
        val normRel = relativePath.replace('\\', '/').trim().trimStart('/')
        if (normRel.isEmpty()) return false

        val fileName = normRel.substringAfterLast('/')
        val noteName = fileName.removeSuffix(".md").removeSuffix(".MD")
        val dirSegments = normRel.split('/').dropLast(1)

        for (rawPattern in excludedFiles) {
            val pattern = rawPattern.replace('\\', '/').trim().trimStart('/')
            if (pattern.isEmpty()) continue

            if (pattern.endsWith("/")) {
                val folderPrefix = pattern.trimEnd('/')
                if (normRel.equals(folderPrefix, ignoreCase = true) ||
                    normRel.startsWith("$folderPrefix/", ignoreCase = true)
                ) {
                    return true
                }
            } else if (pattern.contains('/')) {
                val pNoMd = pattern.removeSuffix(".md").removeSuffix(".MD")
                val relNoMd = normRel.removeSuffix(".md").removeSuffix(".MD")
                if (normRel.equals(pattern, ignoreCase = true) ||
                    relNoMd.equals(pNoMd, ignoreCase = true) ||
                    normRel.startsWith("$pattern/", ignoreCase = true)
                ) {
                    return true
                }
            } else {
                val pNoMd = pattern.removeSuffix(".md").removeSuffix(".MD")
                if (fileName.equals(pattern, ignoreCase = true) ||
                    noteName.equals(pNoMd, ignoreCase = true) ||
                    dirSegments.any { it.equals(pattern, ignoreCase = true) }
                ) {
                    return true
                }
            }
        }
        return false
    }

    fun isHeadingExcluded(headingChain: List<String>, excludedHeadings: List<String>): Boolean {
        if (excludedHeadings.isEmpty() || headingChain.isEmpty()) return false
        val normalizedPatterns = excludedHeadings
            .map { it.trim().trimStart('#').trim() }
            .filter { it.isNotEmpty() }
        if (normalizedPatterns.isEmpty()) return false

        return headingChain.any { heading ->
            normalizedPatterns.any { pattern -> heading.equals(pattern, ignoreCase = true) }
        }
    }

    fun filterExcludedTasks(
        items: List<TodoItem>,
        excludedFiles: List<String>,
        excludedHeadings: List<String>
    ): List<TodoItem> {
        if (excludedFiles.isEmpty() && excludedHeadings.isEmpty()) return items
        return items.filterNot { item ->
            isPathExcluded(item.relativePath, excludedFiles) ||
                isHeadingExcluded(item.headingChain, excludedHeadings)
        }
    }

    fun buildDisplayRows(
        items: List<TodoItem>,
        mode: TodoGroupingMode
    ): List<TodoDisplayRow> {
        if (items.isEmpty()) return emptyList()

        return when (mode) {
            TodoGroupingMode.FLAT -> {
                items.map { item ->
                    TodoDisplayRow.TaskEntry(
                        item = item,
                        showNoteInMeta = true,
                        showHeadingInMeta = true
                    )
                }
            }

            TodoGroupingMode.PAGE_ONLY -> {
                val rows = mutableListOf<TodoDisplayRow>()
                val byPage = items.groupBy { it.relativePath }
                for ((relPath, pageItems) in byPage) {
                    val noteName = pageItems.first().noteName
                    rows.add(TodoDisplayRow.PageHeader(relPath, noteName, pageItems.size))
                    for (item in pageItems) {
                        rows.add(
                            TodoDisplayRow.TaskEntry(
                                item = item,
                                showNoteInMeta = false,
                                showHeadingInMeta = true
                            )
                        )
                    }
                }
                rows
            }

            TodoGroupingMode.HEADING_ONLY -> {
                val rows = mutableListOf<TodoDisplayRow>()
                val byHeading = items.groupBy { it.heading?.takeIf { h -> h.isNotBlank() } ?: "Ohne Überschrift" }
                for ((headingTitle, groupItems) in byHeading) {
                    rows.add(TodoDisplayRow.HeadingHeader(headingTitle, "heading:$headingTitle"))
                    for (item in groupItems) {
                        rows.add(
                            TodoDisplayRow.TaskEntry(
                                item = item,
                                showNoteInMeta = true,
                                showHeadingInMeta = false
                            )
                        )
                    }
                }
                rows
            }

            TodoGroupingMode.PAGE_AND_HEADING -> {
                val rows = mutableListOf<TodoDisplayRow>()
                val byPage = items.groupBy { it.relativePath }
                for ((relPath, pageItems) in byPage) {
                    val noteName = pageItems.first().noteName
                    rows.add(TodoDisplayRow.PageHeader(relPath, noteName, pageItems.size))

                    val withoutHeading = pageItems.filter { it.heading.isNullOrBlank() }
                    for (item in withoutHeading) {
                        rows.add(
                            TodoDisplayRow.TaskEntry(
                                item = item,
                                showNoteInMeta = false,
                                showHeadingInMeta = false
                            )
                        )
                    }

                    val withHeading = pageItems
                        .filter { !it.heading.isNullOrBlank() }
                        .groupBy { it.heading!! }
                    for ((headingTitle, headingItems) in withHeading) {
                        rows.add(
                            TodoDisplayRow.HeadingHeader(
                                heading = headingTitle,
                                scopeKey = "$relPath#$headingTitle"
                            )
                        )
                        for (item in headingItems) {
                            rows.add(
                                TodoDisplayRow.TaskEntry(
                                    item = item,
                                    showNoteInMeta = false,
                                    showHeadingInMeta = false
                                )
                            )
                        }
                    }
                }
                rows
            }
        }
    }

    fun extractNotePreview(content: String, maxLines: Int = 1): String {
        if (content.isBlank() || maxLines <= 0) return ""
        val lines = content.split('\n').map { it.trimEnd('\r') }
        var index = 0
        if (lines.firstOrNull()?.trim() == "---") {
            index = 1
            while (index < lines.size) {
                val trimmed = lines[index].trim()
                if (trimmed == "---" || trimmed == "...") {
                    index++
                    break
                }
                index++
            }
        }

        val perLineCharLimit = if (maxLines == 1) 90 else (maxLines * 100).coerceAtMost(1000)
        val totalCharLimit = if (maxLines == 1) 90 else (maxLines * 110).coerceAtMost(1200)
        val collectedLines = mutableListOf<String>()
        var activeFenceChar: Char? = null
        var activeFenceLen = 0

        while (index < lines.size && collectedLines.size < maxLines) {
            val rawLineUntrimmed = lines[index]
            index++

            val fenceMatch = fenceStartRegex.find(rawLineUntrimmed)
            if (fenceMatch != null) {
                val marker = fenceMatch.groupValues[1]
                val markerChar = marker[0]
                if (activeFenceChar == null) {
                    activeFenceChar = markerChar
                    activeFenceLen = marker.length
                    continue
                } else if (markerChar == activeFenceChar &&
                    marker.length >= activeFenceLen &&
                    rawLineUntrimmed.trim().all { it == markerChar }
                ) {
                    activeFenceChar = null
                    activeFenceLen = 0
                    continue
                }
            }
            if (activeFenceChar != null) continue

            val rawLine = rawLineUntrimmed.trim()
            if (rawLine.isEmpty() || rawLine == "---" || rawLine == "***" || rawLine == "___") continue

            var cleaned = previewPrefixRegex.replace(rawLine, "")
            cleaned = cleanTaskTitle(cleaned)
            if (cleaned.isNotEmpty()) {
                val truncatedLine = if (cleaned.length > perLineCharLimit) {
                    cleaned.take(perLineCharLimit - 1).trimEnd() + "…"
                } else {
                    cleaned
                }
                collectedLines.add(truncatedLine)
            }
        }

        if (collectedLines.isEmpty()) return ""
        val joined = collectedLines.joinToString("\n")
        return if (joined.length > totalCharLimit) {
            joined.take(totalCharLimit - 1).trimEnd() + "…"
        } else {
            joined
        }
    }

    fun extractSortDateFromTitle(title: String): String? {
        return leadingIsoDateRegex.find(title.trim())?.groupValues?.get(1)
    }

    fun sortDailyNotes(notes: List<DailyNoteItem>): List<DailyNoteItem> {
        return notes.sortedWith(
            compareByDescending<DailyNoteItem> { it.sortDateKey }
                .thenByDescending { it.lastModifiedEpochMs }
                .thenByDescending { it.title.lowercase() }
        )
    }

    /**
     * Marks a single open task line as completed and appends the configured completion metadata.
     * Returns null if the target line could not be matched or is already completed.
     */
    fun markLineCompleted(
        fileContent: String,
        lineNumber: Int,
        expectedRawLine: String,
        format: CompletionFormat,
        completionDate: LocalDate = LocalDate.now()
    ): String? {
        val lineEnding = if (fileContent.contains("\r\n")) "\r\n" else "\n"
        val normalizedExpected = expectedRawLine.trimEnd('\r')
        val lines = fileContent.split('\n').map { it.trimEnd('\r') }.toMutableList()

        val targetIndex = when {
            lines.getOrNull(lineNumber) == normalizedExpected -> lineNumber
            else -> lines.indexOfFirst { it == normalizedExpected }
        }
        if (targetIndex < 0) return null

        val targetLine = lines[targetIndex]
        val match = openTaskRegex.matchEntire(targetLine) ?: return null
        val prefix = match.groupValues[1]
        val suffixBracket = match.groupValues[3]
        val body = match.groupValues[4].trimEnd()

        val alreadyHasCompletion = body.contains("✅") ||
            body.contains("completion::", ignoreCase = true)

        val completionSuffix = if (alreadyHasCompletion) {
            ""
        } else {
            when (format) {
                CompletionFormat.OBSIDIAN_TASKS -> " ✅ $completionDate"
                CompletionFormat.DATAVIEW -> " [completion:: $completionDate]"
                CompletionFormat.PLAIN -> ""
            }
        }

        lines[targetIndex] = "$prefix" + "x" + "$suffixBracket$body$completionSuffix"
        return lines.joinToString(lineEnding)
    }

    /**
     * Appends a new open Markdown task cleanly to the end of an existing note.
     */
    fun appendNewTask(
        existingContent: String,
        taskText: String,
        dueDate: String? = null,
        priority: TaskPriority = TaskPriority.NORMAL
    ): String {
        val trimmedText = taskText.trim()
        require(trimmedText.isNotEmpty()) { "Task text must not be empty" }

        val lineEnding = if (existingContent.contains("\r\n")) "\r\n" else "\n"
        val taskLine = buildString {
            append("- [ ] ")
            append(trimmedText)
            if (priority != TaskPriority.NORMAL && priority.symbol.isNotEmpty()) {
                append(' ')
                append(priority.symbol)
            }
            if (!dueDate.isNullOrBlank()) {
                append(" 📅 ")
                append(dueDate.trim())
            }
        }

        if (existingContent.isBlank()) {
            return taskLine + lineEnding
        }

        val cleanedExisting = existingContent.trimEnd('\r', '\n')
        return cleanedExisting + lineEnding + taskLine + lineEnding
    }

    internal fun extractDueDate(rawBody: String): String? {
        return tasksDueRegex.find(rawBody)?.groupValues?.get(1)
            ?: dataviewDueRegex.find(rawBody)?.groupValues?.get(1)
            ?: tasksScheduledRegex.find(rawBody)?.groupValues?.get(1)
            ?: dataviewScheduledRegex.find(rawBody)?.groupValues?.get(1)
    }

    internal fun extractPriority(rawBody: String): TaskPriority {
        for (priority in TaskPriority.entries) {
            if (priority.symbol.isNotEmpty() && rawBody.contains(priority.symbol)) {
                return priority
            }
        }
        val dvMatch = dataviewPriorityRegex.find(rawBody)?.groupValues?.get(1)?.lowercase()
        return when (dvMatch) {
            "highest" -> TaskPriority.HIGHEST
            "high" -> TaskPriority.HIGH
            "medium" -> TaskPriority.MEDIUM
            "low" -> TaskPriority.LOW
            "lowest" -> TaskPriority.LOWEST
            else -> TaskPriority.NORMAL
        }
    }

    internal fun cleanTaskTitle(rawBody: String): String {
        var cleaned = rawBody
        cleaned = dataviewBracketFieldRegex.replace(cleaned, " ")
        cleaned = dataviewParenFieldRegex.replace(cleaned, " ")
        cleaned = tasksDateMetaRegex.replace(cleaned, " ")
        cleaned = tasksRecurrenceRegex.replace(cleaned, " ")
        cleaned = tasksPriorityEmojiRegex.replace(cleaned, " ")
        cleaned = wikiLinkAliasRegex.replace(cleaned, "$2")
        cleaned = wikiLinkSimpleRegex.replace(cleaned, "$1")
        cleaned = markdownLinkRegex.replace(cleaned, "$1")
        cleaned = multiSpaceRegex.replace(cleaned, " ").trim()
        return cleaned.ifEmpty { rawBody.trim() }
    }

    fun computeStableId(relativePath: String, lineNumber: Int, rawLine: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$relativePath:$lineNumber:$rawLine".toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
