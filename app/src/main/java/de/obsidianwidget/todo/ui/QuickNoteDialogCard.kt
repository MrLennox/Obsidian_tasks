package de.obsidianwidget.todo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import java.time.LocalDate

@Composable
fun QuickNoteDialogCard(
    targetFolderLabel: String,
    isSaving: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onSave: (fileName: String, body: String, openInObsidian: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val todayIso = remember { LocalDate.now().toString() }
    var fileName by remember { mutableStateOf(todayIso) }
    var bodyText by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    val folderDisplay = targetFolderLabel.ifBlank { "Vault-Stammordner" }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 12.dp
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Neue tägliche Notiz",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Ordner: $folderDisplay (bestehende Notizen werden ergänzt)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("Dateiname") },
                placeholder = { Text(todayIso) },
                singleLine = true,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = bodyText,
                onValueChange = { bodyText = it },
                label = { Text("Notiz / Eintrag (optional)") },
                placeholder = { Text("Gedanken, Tagesnotiz oder Stichpunkte…") },
                minLines = 3,
                maxLines = 6,
                enabled = !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
            )

            if (!errorText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !isSaving
                ) {
                    Text("Abbrechen")
                }
                Spacer(modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = { onSave(fileName, bodyText, true) },
                    enabled = !isSaving && fileName.isNotBlank()
                ) {
                    Text("In Obsidian")
                }
                Button(
                    onClick = { onSave(fileName, bodyText, false) },
                    enabled = !isSaving && fileName.isNotBlank()
                ) {
                    Text(if (isSaving) "…" else "Speichern")
                }
            }
        }
    }
}
