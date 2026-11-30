package de.obsidianwidget.todo.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import de.obsidianwidget.todo.model.DailyNoteItem
import de.obsidianwidget.todo.model.TodoItem
import de.obsidianwidget.todo.parser.VaultTaskParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object SafVaultScanner {

    private val childProjection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE
    )

    private val dailyNoteProjection = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )

    private val invalidFilenameCharsRegex = Regex("""[\\/:*?"<>|]""")

    fun resolveVaultDisplayName(context: Context, treeUri: Uri): String {
        return runCatching {
            DocumentFile.fromTreeUri(context, treeUri)?.name
        }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: "Obsidian Vault"
    }

    /**
     * Recursively scans all non-hidden Markdown files in the SAF tree URI and returns sorted,
     * exclusion-filtered open tasks.
     */
    fun scanVault(
        context: Context,
        treeUri: Uri,
        excludedFiles: List<String> = emptyList(),
        excludedHeadings: List<String> = emptyList()
    ): List<TodoItem> {
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(rootDocId to "")

        val collected = mutableListOf<TodoItem>()

        while (queue.isNotEmpty()) {
            val (dirDocId, prefix) = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)

            resolver.query(childrenUri, childProjection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext()) {
                    val childId = if (idCol >= 0) cursor.getString(idCol) else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) else continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else ""

                    if (shouldSkipEntry(name)) continue

                    val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!VaultTaskParser.isPathExcluded("$relPath/__dir__", excludedFiles)) {
                            queue.add(childId to relPath)
                        }
                    } else if (name.endsWith(".md", ignoreCase = true)) {
                        if (VaultTaskParser.isPathExcluded(relPath, excludedFiles)) continue
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val content = readDocumentText(context, docUri) ?: continue
                        val parsed = VaultTaskParser.parseMarkdown(
                            content = content,
                            documentUri = docUri.toString(),
                            relativePath = relPath
                        )
                        collected.addAll(
                            VaultTaskParser.filterExcludedTasks(
                                items = parsed,
                                excludedFiles = excludedFiles,
                                excludedHeadings = excludedHeadings
                            )
                        )
                    }
                }
            }
        }

        return VaultTaskParser.sortTasks(collected)
    }

    /**
     * Scans all Markdown notes directly inside [folderRelativePath], sorted newest first.
     */
    fun scanDailyNotesFolder(
        context: Context,
        treeUri: Uri,
        folderRelativePath: String,
        previewLines: Int = 1
    ): List<DailyNoteItem> {
        val resolver = context.contentResolver
        val segments = sanitizeFolderSegments(folderRelativePath)

        var currentDocId = DocumentsContract.getTreeDocumentId(treeUri)
        for (segment in segments) {
            currentDocId = findChildDocumentId(
                context = context,
                treeUri = treeUri,
                parentDocId = currentDocId,
                targetName = segment,
                expectDir = true
            ) ?: return emptyList()
        }

        val prefix = segments.joinToString("/")
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
        val notes = mutableListOf<DailyNoteItem>()

        resolver.query(childrenUri, dailyNoteProjection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val childId = if (idCol >= 0) cursor.getString(idCol) else continue
                val name = if (nameCol >= 0) cursor.getString(nameCol) else continue
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else ""
                val lastMod = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L

                if (shouldSkipEntry(name)) continue
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                if (!name.endsWith(".md", ignoreCase = true)) continue

                val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                val title = name.removeSuffix(".md").removeSuffix(".MD")
                val preview = if (previewLines > 0) {
                    val content = readDocumentText(context, docUri).orEmpty()
                    VaultTaskParser.extractNotePreview(content, maxLines = previewLines)
                } else {
                    ""
                }
                val sortDate = VaultTaskParser.extractSortDateFromTitle(title)
                    ?: if (lastMod > 0L) {
                        Instant.ofEpochMilli(lastMod)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                            .toString()
                    } else {
                        "0000-00-00"
                    }

                notes.add(
                    DailyNoteItem(
                        id = VaultTaskParser.computeStableId(relPath, 0, title),
                        title = title,
                        relativePath = relPath,
                        documentUri = docUri.toString(),
                        lastModifiedEpochMs = lastMod,
                        sortDateKey = sortDate,
                        previewSnippet = preview
                    )
                )
            }
        }

        return VaultTaskParser.sortDailyNotes(notes)
    }

    /**
     * Creates or appends to a Markdown note inside [folderRelativePath].
     * Returns the target document URI and relative vault path, or null on failure.
     */
    fun saveOrAppendDailyNote(
        context: Context,
        treeUri: Uri,
        folderRelativePath: String,
        noteFileName: String,
        contentToWriteOrAppend: String
    ): Pair<Uri, String>? {
        val folderSegments = sanitizeFolderSegments(folderRelativePath)
        val rawName = noteFileName.trim().let { invalidFilenameCharsRegex.replace(it, "_") }
        val baseName = rawName.ifBlank { LocalDate.now().toString() }
        val finalFileName = ensureMdExtension(baseName)
        val relPath = if (folderSegments.isEmpty()) {
            finalFileName
        } else {
            "${folderSegments.joinToString("/")}/$finalFileName"
        }

        val docUri = resolveOrCreateMarkdownFile(context, treeUri, relPath) ?: return null
        val trimmedBody = contentToWriteOrAppend.trim()
        if (trimmedBody.isNotEmpty()) {
            val existing = readDocumentText(context, docUri).orEmpty()
            val lineEnding = if (existing.contains("\r\n")) "\r\n" else "\n"
            val updated = if (existing.isBlank()) {
                trimmedBody + lineEnding
            } else {
                existing.trimEnd('\r', '\n') + lineEnding + trimmedBody + lineEnding
            }
            if (!writeDocumentText(context, docUri, updated)) {
                return null
            }
        }

        return docUri to relPath
    }

    fun readDocumentText(context: Context, docUri: Uri): String? {
        return runCatching {
            context.contentResolver.openInputStream(docUri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrNull()
    }

    fun writeDocumentText(context: Context, docUri: Uri, content: String): Boolean {
        val resolver = context.contentResolver
        val modes = listOf("wt", "rwt")
        for (mode in modes) {
            val success = runCatching {
                resolver.openOutputStream(docUri, mode)?.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                    stream.flush()
                    true
                } ?: false
            }.getOrDefault(false)
            if (success) return true
        }
        return false
    }

    /**
     * Finds or creates a Markdown file inside the Vault tree URI at [relativePath] (e.g. "Inbox.md").
     */
    fun resolveOrCreateMarkdownFile(
        context: Context,
        treeUri: Uri,
        relativePath: String
    ): Uri? {
        val resolver = context.contentResolver
        val rawSegments = relativePath
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }

        val segments = if (rawSegments.isEmpty()) {
            listOf("Inbox.md")
        } else {
            rawSegments.dropLast(1) + ensureMdExtension(rawSegments.last())
        }

        var currentDirDocId = DocumentsContract.getTreeDocumentId(treeUri)

        for (folderName in segments.dropLast(1)) {
            val existingDirId = findChildDocumentId(
                context = context,
                treeUri = treeUri,
                parentDocId = currentDirDocId,
                targetName = folderName,
                expectDir = true
            )
            currentDirDocId = existingDirId ?: run {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDirDocId)
                val createdUri = DocumentsContract.createDocument(
                    resolver,
                    parentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    folderName
                ) ?: return null
                DocumentsContract.getDocumentId(createdUri)
            }
        }

        val targetFileName = segments.last()
        val existingFileId = findChildDocumentId(
            context = context,
            treeUri = treeUri,
            parentDocId = currentDirDocId,
            targetName = targetFileName,
            expectDir = false
        )
        if (existingFileId != null) {
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, existingFileId)
        }

        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDirDocId)
        return DocumentsContract.createDocument(
            resolver,
            parentUri,
            "text/markdown",
            targetFileName
        )
    }

    private fun findChildDocumentId(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        targetName: String,
        expectDir: Boolean
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        context.contentResolver.query(childrenUri, childProjection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

            while (cursor.moveToNext()) {
                val id = if (idCol >= 0) cursor.getString(idCol) else continue
                val name = if (nameCol >= 0) cursor.getString(nameCol) else continue
                val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else ""
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (isDir == expectDir && name.equals(targetName, ignoreCase = true)) {
                    return id
                }
            }
        }
        return null
    }

    private fun sanitizeFolderSegments(folderRelativePath: String): List<String> {
        return folderRelativePath
            .replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
    }

    private fun ensureMdExtension(fileName: String): String {
        return if (fileName.endsWith(".md", ignoreCase = true)) fileName else "$fileName.md"
    }

    private fun shouldSkipEntry(name: String): Boolean {
        return name.startsWith(".") || name == "node_modules"
    }
}
