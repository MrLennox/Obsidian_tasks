package de.obsidianwidget.todo.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.glance.appwidget.GlanceAppWidgetManager
import de.obsidianwidget.todo.data.AppSettings
import de.obsidianwidget.todo.data.SafVaultScanner
import de.obsidianwidget.todo.data.TaskRepository
import de.obsidianwidget.todo.data.UserSettings
import de.obsidianwidget.todo.model.CompletionFormat
import de.obsidianwidget.todo.model.DailyNotesSnapshot
import de.obsidianwidget.todo.model.TaskPriority
import de.obsidianwidget.todo.model.TodoDisplayRow
import de.obsidianwidget.todo.model.TodoGroupingMode
import de.obsidianwidget.todo.model.TodoItem
import de.obsidianwidget.todo.model.WidgetSnapshot
import de.obsidianwidget.todo.parser.VaultTaskParser
import de.obsidianwidget.todo.ui.theme.ObsidianTodoTheme
import de.obsidianwidget.todo.widget.DailyNotesGlanceWidget
import de.obsidianwidget.todo.widget.DailyNotesWidgetReceiver
import de.obsidianwidget.todo.widget.TodoGlanceWidget
import de.obsidianwidget.todo.widget.TodoWidgetReceiver
import de.obsidianwidget.todo.worker.VaultSyncWorker
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            ObsidianTodoTheme {
                MainScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val settings by AppSettings.observe(context).collectAsState(initial = UserSettings())
    var snapshot by remember { mutableStateOf(TaskRepository.getCachedSnapshot(context)) }
    var dailySnapshot by remember { mutableStateOf(TaskRepository.getCachedDailyNotesSnapshot(context)) }
    var isSyncing by remember { mutableStateOf(false) }

    var quickAddPathInput by remember(settings.quickAddFile) {
        mutableStateOf(settings.quickAddFile)
    }
    var dailyFolderInput by remember(settings.dailyNotesFolder) {
        mutableStateOf(settings.dailyNotesFolder)
    }
    var newExcludedFileInput by remember { mutableStateOf("") }
    var newExcludedHeadingInput by remember { mutableStateOf("") }

    var showQuickAddDialog by remember { mutableStateOf(false) }
    var quickAddSaving by remember { mutableStateOf(false) }
    var quickAddError by remember { mutableStateOf<String?>(null) }

    var showQuickNoteDialog by remember { mutableStateOf(false) }
    var quickNoteSaving by remember { mutableStateOf(false) }
    var quickNoteError by remember { mutableStateOf<String?>(null) }

    fun refreshNow() {
        if (isSyncing) return
        isSyncing = true
        scope.launch {
            snapshot = TaskRepository.syncVault(context)
            dailySnapshot = TaskRepository.getCachedDailyNotesSnapshot(context)
            isSyncing = false
        }
    }

    LaunchedEffect(Unit) {
        val currentSettings = AppSettings.getSnapshot(context)
        if (!currentSettings.vaultTreeUri.isNullOrBlank()) {
            VaultSyncWorker.schedule(context)
            refreshNow()
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }
        val displayName = SafVaultScanner.resolveVaultDisplayName(context, uri)
        scope.launch {
            AppSettings.setVault(context, uri.toString(), displayName)
            VaultSyncWorker.schedule(context)
            isSyncing = true
            snapshot = TaskRepository.syncVault(context)
            dailySnapshot = TaskRepository.getCachedDailyNotesSnapshot(context)
            isSyncing = false
        }
    }

    fun openRelativePathInObsidian(relativePath: String) {
        context.startActivity(
            Intent(context, OpenNoteActivity::class.java).apply {
                putExtra(OpenNoteActivity.EXTRA_REL_PATH, relativePath)
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Obsidian Todos") },
                actions = {
                    if (snapshot.vaultConfigured) {
                        IconButton(onClick = { refreshNow() }, enabled = !isSyncing) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Vault synchronisieren"
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (snapshot.vaultConfigured) {
                FloatingActionButton(
                    onClick = {
                        quickAddError = null
                        showQuickAddDialog = true
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Neues Todo hinzufügen"
                    )
                }
            }
        }
    ) { innerPadding ->
        val todayIso = remember { LocalDate.now().toString() }
        val displayRows = remember(snapshot.items, settings.groupingMode) {
            VaultTaskParser.buildDisplayRows(snapshot.items, settings.groupingMode)
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isSyncing) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            item {
                VaultConnectionCard(
                    snapshot = snapshot,
                    onPickVault = { folderPickerLauncher.launch(null) }
                )
            }

            item {
                WidgetAndSettingsCard(
                    quickAddPathInput = quickAddPathInput,
                    onQuickAddPathChange = { quickAddPathInput = it },
                    onSaveQuickAddPath = {
                        scope.launch {
                            AppSettings.setQuickAddFile(context, quickAddPathInput)
                            Toast.makeText(context, "Zieldatei gespeichert", Toast.LENGTH_SHORT).show()
                        }
                    },
                    selectedFormat = settings.completionFormat,
                    onSelectFormat = { format ->
                        scope.launch { AppSettings.setCompletionFormat(context, format) }
                    },
                    selectedGrouping = settings.groupingMode,
                    onSelectGrouping = { mode ->
                        scope.launch {
                            AppSettings.setGroupingMode(context, mode)
                            refreshNow()
                        }
                    },
                    onPinTodoWidget = {
                        scope.launch {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                val manager = GlanceAppWidgetManager(context)
                                val pinned = manager.requestPinGlanceAppWidget(
                                    receiver = TodoWidgetReceiver::class.java,
                                    preview = TodoGlanceWidget()
                                )
                                if (!pinned) {
                                    Toast.makeText(
                                        context,
                                        "Bitte Widget über den Startbildschirm hinzufügen.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            } else {
                                Toast.makeText(
                                    context,
                                    "Bitte Widget über den Startbildschirm hinzufügen.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                )
            }

            item {
                ExclusionsCard(
                    excludedFiles = settings.excludedFiles,
                    newFileInput = newExcludedFileInput,
                    onNewFileInputChange = { newExcludedFileInput = it },
                    onAddFile = {
                        val value = newExcludedFileInput.trim()
                        if (value.isNotEmpty()) {
                            newExcludedFileInput = ""
                            scope.launch {
                                AppSettings.addExcludedFile(context, value)
                                refreshNow()
                            }
                        }
                    },
                    onRemoveFile = { pattern ->
                        scope.launch {
                            AppSettings.removeExcludedFile(context, pattern)
                            refreshNow()
                        }
                    },
                    excludedHeadings = settings.excludedHeadings,
                    newHeadingInput = newExcludedHeadingInput,
                    onNewHeadingInputChange = { newExcludedHeadingInput = it },
                    onAddHeading = {
                        val value = newExcludedHeadingInput.trim()
                        if (value.isNotEmpty()) {
                            newExcludedHeadingInput = ""
                            scope.launch {
                                AppSettings.addExcludedHeading(context, value)
                                refreshNow()
                            }
                        }
                    },
                    onRemoveHeading = { pattern ->
                        scope.launch {
                            AppSettings.removeExcludedHeading(context, pattern)
                            refreshNow()
                        }
                    }
                )
            }

            item {
                DailyNotesCard(
                    folderInput = dailyFolderInput,
                    onFolderInputChange = { dailyFolderInput = it },
                    onSaveFolder = {
                        scope.launch {
                            AppSettings.setDailyNotesFolder(context, dailyFolderInput)
                            Toast.makeText(context, "Notizen-Ordner gespeichert", Toast.LENGTH_SHORT).show()
                            refreshNow()
                        }
                    },
                    previewLines = settings.dailyNotePreviewLines,
                    onSelectPreviewLines = { lines ->
                        scope.launch {
                            AppSettings.setDailyNotePreviewLines(context, lines)
                            refreshNow()
                        }
                    },
                    dailySnapshot = dailySnapshot,
                    vaultConfigured = snapshot.vaultConfigured,
                    onPinDailyWidget = {
                        scope.launch {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                val manager = GlanceAppWidgetManager(context)
                                val pinned = manager.requestPinGlanceAppWidget(
                                    receiver = DailyNotesWidgetReceiver::class.java,
                                    preview = DailyNotesGlanceWidget()
                                )
                                if (!pinned) {
                                    Toast.makeText(
                                        context,
                                        "Bitte Widget über den Startbildschirm hinzufügen.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            } else {
                                Toast.makeText(
                                    context,
                                    "Bitte Widget über den Startbildschirm hinzufügen.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    onCreateNote = {
                        quickNoteError = null
                        showQuickNoteDialog = true
                    },
                    onOpenNote = { relPath -> openRelativePathInObsidian(relPath) }
                )
            }

            if (snapshot.vaultConfigured) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Offene Todos (${snapshot.totalOpenCount})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (!snapshot.errorMessage.isNullOrBlank()) {
                    item {
                        Text(
                            text = snapshot.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (displayRows.isEmpty() && !isSyncing) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Text(
                                text = "Keine offenen Todos gefunden 🎉",
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else {
                    items(
                        items = displayRows,
                        key = { row ->
                            when (row) {
                                is TodoDisplayRow.PageHeader -> "page:${row.relativePath}"
                                is TodoDisplayRow.HeadingHeader -> "heading:${row.scopeKey}"
                                is TodoDisplayRow.TaskEntry -> "task:${row.item.id}"
                            }
                        }
                    ) { row ->
                        when (row) {
                            is TodoDisplayRow.PageHeader -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { openRelativePathInObsidian(row.relativePath) }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "📄 ${row.noteName} (${row.count})",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    AppSettings.addExcludedFile(context, row.relativePath)
                                                    Toast.makeText(
                                                        context,
                                                        "${row.noteName} ausgeschlossen",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                    refreshNow()
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.VisibilityOff,
                                                contentDescription = "Datei ausschließen",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            is TodoDisplayRow.HeadingHeader -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "# ${row.heading}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (row.heading != "Ohne Überschrift") {
                                        IconButton(
                                            onClick = {
                                                scope.launch {
                                                    AppSettings.addExcludedHeading(context, row.heading)
                                                    Toast.makeText(
                                                        context,
                                                        "Überschrift \"${row.heading}\" ausgeschlossen",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                    refreshNow()
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.VisibilityOff,
                                                contentDescription = "Überschrift ausschließen",
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            is TodoDisplayRow.TaskEntry -> {
                                TodoListRow(
                                    item = row.item,
                                    showNoteInMeta = row.showNoteInMeta,
                                    showHeadingInMeta = row.showHeadingInMeta,
                                    todayIso = todayIso,
                                    onComplete = {
                                        scope.launch {
                                            TaskRepository.completeTask(context, row.item.id)
                                            snapshot = TaskRepository.getCachedSnapshot(context)
                                        }
                                    },
                                    onOpenInObsidian = {
                                        openRelativePathInObsidian(row.item.relativePath)
                                    }
                                )
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQuickAddDialog) {
        Dialog(onDismissRequest = { if (!quickAddSaving) showQuickAddDialog = false }) {
            QuickAddDialogCard(
                targetFileLabel = settings.quickAddFile,
                isSaving = quickAddSaving,
                errorText = quickAddError,
                onDismiss = { showQuickAddDialog = false },
                onSubmit = { text, dueDate, priority ->
                    quickAddSaving = true
                    quickAddError = null
                    scope.launch {
                        val result = TaskRepository.quickAddTask(
                            context = context,
                            taskText = text,
                            dueDate = dueDate,
                            priority = priority
                        )
                        quickAddSaving = false
                        result.onSuccess { updated ->
                            snapshot = updated
                            showQuickAddDialog = false
                            Toast.makeText(context, "Todo gespeichert", Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            quickAddError = err.localizedMessage ?: "Speichern fehlgeschlagen."
                        }
                    }
                }
            )
        }
    }

    if (showQuickNoteDialog) {
        Dialog(onDismissRequest = { if (!quickNoteSaving) showQuickNoteDialog = false }) {
            QuickNoteDialogCard(
                targetFolderLabel = settings.dailyNotesFolder,
                isSaving = quickNoteSaving,
                errorText = quickNoteError,
                onDismiss = { showQuickNoteDialog = false },
                onSave = { fileName, body, openInObsidian ->
                    quickNoteSaving = true
                    quickNoteError = null
                    scope.launch {
                        val result = TaskRepository.createOrAppendDailyNote(
                            context = context,
                            noteFileName = fileName,
                            noteBody = body
                        )
                        quickNoteSaving = false
                        result.onSuccess { relPath ->
                            dailySnapshot = TaskRepository.getCachedDailyNotesSnapshot(context)
                            showQuickNoteDialog = false
                            if (openInObsidian) {
                                openRelativePathInObsidian(relPath)
                            } else {
                                Toast.makeText(context, "Notiz gespeichert", Toast.LENGTH_SHORT).show()
                            }
                        }.onFailure { err ->
                            quickNoteError = err.localizedMessage ?: "Speichern fehlgeschlagen."
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun VaultConnectionCard(
    snapshot: WidgetSnapshot,
    onPickVault: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Obsidian Vault",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            if (snapshot.vaultConfigured) {
                Text(
                    text = "Verbunden mit: ${snapshot.vaultName}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Alle .md-Dateien im Vault werden lokal gelesen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(onClick = onPickVault) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Vault-Ordner wechseln")
                }
            } else {
                Text(
                    text = "Wähle deinen lokalen Obsidian-Vault-Ordner auf dem Smartphone aus.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = onPickVault) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Obsidian-Vault auswählen")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetAndSettingsCard(
    quickAddPathInput: String,
    onQuickAddPathChange: (String) -> Unit,
    onSaveQuickAddPath: () -> Unit,
    selectedFormat: CompletionFormat,
    onSelectFormat: (CompletionFormat) -> Unit,
    selectedGrouping: TodoGroupingMode,
    onSelectGrouping: (TodoGroupingMode) -> Unit,
    onPinTodoWidget: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Todo-Widget & Gliederung",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedButton(
                onClick = onPinTodoWidget,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Widgets, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Todo-Widget zum Startbildschirm hinzufügen")
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Gliederung im Widget & in der App",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TodoGroupingMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedGrouping == mode,
                        onClick = { onSelectGrouping(mode) },
                        label = { Text(mode.labelDe) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = quickAddPathInput,
                    onValueChange = onQuickAddPathChange,
                    label = { Text("Quick-Add Zieldatei") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onSaveQuickAddPath) {
                    Text("OK")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Format beim Abhaken",
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CompletionFormat.entries.forEach { format ->
                    FilterChip(
                        selected = selectedFormat == format,
                        onClick = { onSelectFormat(format) },
                        label = { Text(format.labelDe) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExclusionsCard(
    excludedFiles: List<String>,
    newFileInput: String,
    onNewFileInputChange: (String) -> Unit,
    onAddFile: () -> Unit,
    onRemoveFile: (String) -> Unit,
    excludedHeadings: List<String>,
    newHeadingInput: String,
    onNewHeadingInputChange: (String) -> Unit,
    onAddHeading: () -> Unit,
    onRemoveHeading: (String) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Ausschlüsse",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Dateien, Ordner oder Überschriften aus der Todo-Liste ausblenden.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newFileInput,
                    onValueChange = onNewFileInputChange,
                    label = { Text("Datei / Ordner (z. B. Templates/)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onAddFile, enabled = newFileInput.isNotBlank()) {
                    Text("+")
                }
            }

            if (excludedFiles.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    excludedFiles.forEach { pattern ->
                        InputChip(
                            selected = false,
                            onClick = { onRemoveFile(pattern) },
                            label = { Text(pattern) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Entfernen",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newHeadingInput,
                    onValueChange = onNewHeadingInputChange,
                    label = { Text("Überschrift (z. B. Archiv)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onAddHeading, enabled = newHeadingInput.isNotBlank()) {
                    Text("+")
                }
            }

            if (excludedHeadings.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    excludedHeadings.forEach { pattern ->
                        InputChip(
                            selected = false,
                            onClick = { onRemoveHeading(pattern) },
                            label = { Text("# $pattern") },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Entfernen",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

private val DAILY_PREVIEW_LINE_OPTIONS = listOf(0, 1, 2, 3, 4, 5, 8, 10)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DailyNotesCard(
    folderInput: String,
    onFolderInputChange: (String) -> Unit,
    onSaveFolder: () -> Unit,
    previewLines: Int,
    onSelectPreviewLines: (Int) -> Unit,
    dailySnapshot: DailyNotesSnapshot,
    vaultConfigured: Boolean,
    onPinDailyWidget: () -> Unit,
    onCreateNote: () -> Unit,
    onOpenNote: (String) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Tägliche Notizen (2. Widget)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = folderInput,
                    onValueChange = onFolderInputChange,
                    label = { Text("Ordner im Vault (z. B. Daily Notes)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onSaveFolder) {
                    Text("OK")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Angezeigte Zeilen pro Notiz im Widget",
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                text = when (previewLines) {
                    0 -> "Nur Notiz-Titel anzeigen (keine Textvorschau)"
                    1 -> "Titel + bis zu 1 Zeile Notizinhalt"
                    else -> "Titel + bis zu $previewLines Zeilen Notizinhalt"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DAILY_PREVIEW_LINE_OPTIONS.forEach { count ->
                    FilterChip(
                        selected = previewLines == count,
                        onClick = { onSelectPreviewLines(count) },
                        label = {
                            Text(if (count == 0) "0 (Nur Titel)" else "$count")
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onPinDailyWidget,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Widgets, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Notizen-Widget zum Startbildschirm hinzufügen")
            }

            if (vaultConfigured) {
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onCreateNote,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.NoteAdd, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Neue tägliche Notiz erstellen")
                }

                if (dailySnapshot.notes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Neueste Notizen (${dailySnapshot.totalCount})",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    dailySnapshot.notes.take(5).forEach { note ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenNote(note.relativePath) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "📄 ${note.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (previewLines > 0 && note.previewSnippet.isNotBlank()) {
                                    Text(
                                        text = note.previewSnippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = previewLines,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoListRow(
    item: TodoItem,
    showNoteInMeta: Boolean,
    showHeadingInMeta: Boolean,
    todayIso: String,
    onComplete: () -> Unit,
    onOpenInObsidian: () -> Unit
) {
    val isOverdueOrToday = item.dueDate != null && item.dueDate <= todayIso

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenInObsidian)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(
            checked = false,
            onCheckedChange = { onComplete() }
        )
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.cleanTitle,
                style = MaterialTheme.typography.bodyLarge
            )
            val metaParts = buildList {
                if (item.priority != TaskPriority.NORMAL && item.priority.symbol.isNotEmpty()) {
                    add(item.priority.symbol)
                }
                if (item.dueDate != null) {
                    add("📅 ${item.dueDate}")
                }
                if (showNoteInMeta) {
                    add(item.relativePath)
                }
                if (showHeadingInMeta && !item.heading.isNullOrBlank()) {
                    add("# ${item.heading}")
                }
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOverdueOrToday) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}
