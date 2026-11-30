package de.obsidianwidget.todo.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import de.obsidianwidget.todo.R
import de.obsidianwidget.todo.data.AppSettings
import de.obsidianwidget.todo.data.TaskRepository
import de.obsidianwidget.todo.data.UserSettings
import de.obsidianwidget.todo.model.DailyNoteItem
import de.obsidianwidget.todo.model.DailyNotesSnapshot
import de.obsidianwidget.todo.ui.MainActivity
import de.obsidianwidget.todo.ui.OpenNoteActivity
import de.obsidianwidget.todo.ui.QuickNoteActivity
import de.obsidianwidget.todo.ui.theme.ObsidianGlanceColorScheme
import de.obsidianwidget.todo.worker.VaultSyncWorker
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.time.LocalDate

class DailyNotesGlanceWidget : GlanceAppWidget() {

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val fallbackSnapshot = TaskRepository.getCachedDailyNotesSnapshot(context)

        provideContent {
            val prefs = currentState<Preferences>()
            val rawJson = prefs[DAILY_NOTES_JSON_KEY]
            val snapshot = if (!rawJson.isNullOrBlank()) {
                runCatching {
                    TaskRepository.json.decodeFromString<DailyNotesSnapshot>(rawJson)
                }.getOrDefault(fallbackSnapshot)
            } else {
                fallbackSnapshot
            }

            GlanceTheme(colors = ObsidianGlanceColorScheme.colors) {
                DailyNotesWidgetRoot(context = context, snapshot = snapshot)
            }
        }
    }

    companion object {
        const val MAX_NOTES = 40
        val DAILY_NOTES_JSON_KEY = stringPreferencesKey("daily_notes_json")
        val DAILY_REVISION_KEY = longPreferencesKey("daily_revision")

        suspend fun pushSnapshotToAllWidgets(context: Context, snapshot: DailyNotesSnapshot) {
            val appContext = context.applicationContext
            val manager = GlanceAppWidgetManager(appContext)
            val glanceIds = manager.getGlanceIds(DailyNotesGlanceWidget::class.java)
            if (glanceIds.isEmpty()) return

            val trimmed = snapshot.copy(notes = snapshot.notes.take(MAX_NOTES))
            val encoded = TaskRepository.json.encodeToString(trimmed)
            val now = System.currentTimeMillis()
            val widget = DailyNotesGlanceWidget()

            for (glanceId in glanceIds) {
                updateAppWidgetState(appContext, glanceId) { prefs ->
                    prefs[DAILY_NOTES_JSON_KEY] = encoded
                    prefs[DAILY_REVISION_KEY] = now
                }
                widget.update(appContext, glanceId)
            }
        }
    }
}

class DailyNotesWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DailyNotesGlanceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val pendingResult = goAsync()
        MainScope().launch {
            try {
                val settings = AppSettings.getSnapshot(context)
                if (!settings.vaultTreeUri.isNullOrBlank()) {
                    VaultSyncWorker.schedule(context)
                    TaskRepository.syncVault(context)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

@Composable
private fun DailyNotesWidgetRoot(context: Context, snapshot: DailyNotesSnapshot) {
    val todayIso = LocalDate.now().toString()

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp)
            .padding(12.dp)
    ) {
        DailyNotesHeader(snapshot = snapshot)

        if (!snapshot.errorMessage.isNullOrBlank()) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            Text(
                text = snapshot.errorMessage,
                style = TextStyle(
                    color = GlanceTheme.colors.error,
                    fontSize = 11.sp
                ),
                maxLines = 2
            )
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        when {
            !snapshot.vaultConfigured -> {
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                        .background(GlanceTheme.colors.surfaceVariant)
                        .cornerRadius(14.dp)
                        .padding(14.dp)
                        .clickable(actionStartActivity<MainActivity>()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Tippe hier, um deinen Obsidian-Vault auszuwählen",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                }
            }

            snapshot.notes.isEmpty() -> {
                val folderLabel = snapshot.folderPath.ifBlank { "Vault-Stammordner" }
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                        .clickable(actionStartActivity<QuickNoteActivity>()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Noch keine Notizen in \"$folderLabel\". Tippe auf +, um eine anzulegen.",
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    )
                }
            }

            else -> {
                val displayed = snapshot.notes.take(DailyNotesGlanceWidget.MAX_NOTES)
                val previewLines = snapshot.previewLines.coerceIn(
                    0,
                    UserSettings.MAX_DAILY_NOTE_PREVIEW_LINES
                )
                LazyColumn(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                ) {
                    items(
                        items = displayed,
                        itemId = { note ->
                            val baseId = note.id.take(12).toLongOrNull(16)
                                ?: note.id.hashCode().toLong()
                            (baseId shl 5) xor previewLines.toLong()
                        }
                    ) { note ->
                        DailyNoteWidgetRow(
                            context = context,
                            note = note,
                            todayIso = todayIso,
                            previewLines = previewLines
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyNotesHeader(snapshot: DailyNotesSnapshot) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = GlanceModifier
                .defaultWeight()
                .clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Notizen",
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            if (snapshot.vaultConfigured) {
                Spacer(modifier = GlanceModifier.width(8.dp))
                Box(
                    modifier = GlanceModifier
                        .background(GlanceTheme.colors.primaryContainer)
                        .cornerRadius(10.dp)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = snapshot.totalCount.toString(),
                        style = TextStyle(
                            color = GlanceTheme.colors.onPrimaryContainer,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }

        Box(
            modifier = GlanceModifier
                .size(32.dp)
                .background(GlanceTheme.colors.secondaryContainer)
                .cornerRadius(16.dp)
                .clickable(actionRunCallback<RefreshVaultAction>()),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_refresh),
                contentDescription = "Aktualisieren",
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer),
                modifier = GlanceModifier.size(18.dp)
            )
        }

        Spacer(modifier = GlanceModifier.width(6.dp))

        Box(
            modifier = GlanceModifier
                .size(32.dp)
                .background(GlanceTheme.colors.primary)
                .cornerRadius(16.dp)
                .clickable(actionStartActivity<QuickNoteActivity>()),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_add),
                contentDescription = "Neue tägliche Notiz",
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimary),
                modifier = GlanceModifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun DailyNoteWidgetRow(
    context: Context,
    note: DailyNoteItem,
    todayIso: String,
    previewLines: Int
) {
    val openIntent = Intent(context, OpenNoteActivity::class.java).apply {
        putExtra(OpenNoteActivity.EXTRA_REL_PATH, note.relativePath)
        data = Uri.parse("obsidian-todo://daily/${Uri.encode(note.id)}")
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }

    val isToday = note.title.startsWith(todayIso)

    // Outer transparent wrapper + explicit bottom Spacer so Jetpack Glance does not merge
    // outer item spacing into the card's internal padding/background.
    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(top = 2.dp)
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(
                    if (isToday) GlanceTheme.colors.primaryContainer else GlanceTheme.colors.surfaceVariant
                )
                .cornerRadius(12.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clickable(actionStartActivity(openIntent))
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "📄 ${note.title}",
                    style = TextStyle(
                        color = if (isToday) {
                            GlanceTheme.colors.onPrimaryContainer
                        } else {
                            GlanceTheme.colors.onSurface
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight()
                )
                if (isToday) {
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = "Heute",
                        style = TextStyle(
                            color = GlanceTheme.colors.primary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }

            if (previewLines > 0 && note.previewSnippet.isNotBlank()) {
                Spacer(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .height(4.dp)
                )
                Text(
                    text = note.previewSnippet,
                    style = TextStyle(
                        color = if (isToday) {
                            GlanceTheme.colors.onPrimaryContainer
                        } else {
                            GlanceTheme.colors.onSurfaceVariant
                        },
                        fontSize = 11.sp
                    ),
                    maxLines = previewLines,
                    modifier = GlanceModifier.fillMaxWidth()
                )
            }
        }

        Spacer(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(6.dp)
        )
    }
}
