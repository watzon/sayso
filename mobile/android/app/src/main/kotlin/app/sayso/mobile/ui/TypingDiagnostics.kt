package app.sayso.mobile.ui

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.sayso.mobile.diagnostics.TypingLogs
import kotlinx.coroutines.isActive

internal val TypingLogs.Stats.canExport get() = events > 0 && bytes > 0

internal fun TypingLogs.Stats.label(): String {
    val eventCount = if (events == 1) "1 event" else "$events events"
    val sessionCount = if (sessions == 1) "1 session" else "$sessions sessions"
    val size = if (bytes < 1000) "$bytes B" else formatBytes(bytes)
    return "$eventCount · $sessionCount · $size"
}

@Composable
internal fun TypingDiagnostics(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<TypingLogs.Stats?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    fun refresh() {
        loading = true
        TypingLogs.stats(context) { stats ->
            summary = stats
            loading = false
        }
    }
    OnResume { refresh() }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-ndjson")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (uri.scheme != "content") {
            message = "Choose a file in Files to save the log."
            return@rememberLauncherForActivityResult
        }
        busy = true
        TypingLogs.save(context, uri) { saved ->
            busy = false
            message = if (saved) "Log saved." else "Could not save the log. Try another location."
        }
    }

    Heading("Typing diagnostics")
    Gap(10)
    Toggle("Log typing diagnostics", enabled,
        hint = "To improve typing accuracy, Sayso logs typed text, voice transcripts, taps, swipes, suggestions and backspaces on this device. It never logs password or private fields. Logs stay here unless you share or save them.",
        onChange = onChange)
    Gap(8)
    Hint(if (loading) "Checking logs…" else summary?.label() ?: "Could not read the logs.")
    message?.let { Hint(it) }
    Gap(8)
    val canExport = !busy && !loading && summary?.canExport == true
    LogAction("Share / Export log", canExport) {
        busy = true
        message = null
        TypingLogs.export(context) { file ->
            busy = false
            if (!scope.isActive || lifecycle.currentState != Lifecycle.State.RESUMED) return@export
            if (file == null) {
                message = "Could not prepare the log. Try again."
                return@export
            }
            try {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.typing-exports", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("Typing diagnostics", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Share typing log"))
            } catch (_: RuntimeException) {
                message = "Could not share the log. Try Save to Files."
            }
        }
    }
    LogAction("Save to Files", canExport) {
        message = null
        try {
            save.launch(TypingLogs.filename())
        } catch (_: RuntimeException) {
            message = "Could not open Files. Try sharing the log instead."
        }
    }
    LogAction("Clear logs", !busy && !loading, destructive = true) { confirmClear = true }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear typing logs?") },
        text = { Text("This permanently deletes Sayso’s local typing logs. Copies you saved or shared are not affected.") },
        confirmButton = {
            TextButton(
                onClick = {
                    confirmClear = false
                    busy = true
                    message = null
                    TypingLogs.clear(context) { cleared ->
                        busy = false
                        message = if (cleared) "Logs cleared." else "Could not clear all logs. Try again."
                        refresh()
                    }
                },
                colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
            ) { Text("Clear logs") }
        },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

@Composable
private fun LogAction(label: String, enabled: Boolean, destructive: Boolean = false, onClick: () -> Unit) {
    val tint = when {
        !enabled -> colors.onSurfaceVariant
        destructive -> colors.error
        else -> colors.primary
    }
    RuleRow(50, Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        Text(label, Modifier.weight(1f), style = typography.titleSmall, color = tint)
        IconPath(Glyph.Next, 16, tint)
    }
}
