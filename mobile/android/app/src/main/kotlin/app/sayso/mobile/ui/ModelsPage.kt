package app.sayso.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.sayso.mobile.asr.AsrModel
import app.sayso.mobile.asr.LOCAL_ASR_BUILT
import app.sayso.mobile.asr.ModelManager
import app.sayso.mobile.asr.ModelState

@Composable
internal fun ModelsPage(manager: ModelManager, active: AsrModel?, diskTick: Int, refresh: () -> Unit) {
    val context = LocalContext.current
    val ram = remember { ModelManager.deviceTotalRam(context) }
    Page("On-device models", titleGap = 18) {
        if (!LOCAL_ASR_BUILT) {
            Hint("This build does not include local speech recognition.")
            return@Page
        }
        Hint("Local speech recognition works offline. Larger models use more memory.")
        Gap(28)
        for (model in manager.catalog) {
            val download = ModelDownloads.status[model.id]
            val state = remember(diskTick, download is DownloadStatus.Running, download is DownloadStatus.Failed) { manager.state(model) }
            ModelCard(model, state, download, model == active, ramNote(model, manager.ramAdvisory(model, ram)),
                onDownload = {
                    ModelDownloads.start(manager, model) {
                        if (manager.activeModel() == null) manager.setActive(model)
                    }
                },
                onDelete = {
                    manager.delete(model)
                    ModelDownloads.status.remove(model.id)
                    refresh()
                },
                onSetActive = { manager.setActive(model); refresh() },
            )
            Gap(12)
        }
        Gap(17)
        Hint("Low on RAM? Try Moonshine Tiny before downloading a larger model. Tap a model for details.")
    }
}

@Composable
private fun ModelCard(model: AsrModel, state: ModelState, download: DownloadStatus?, active: Boolean,
                      ramNote: RamNote?, onDownload: () -> Unit, onDelete: () -> Unit, onSetActive: () -> Unit) {
    val badge = modelBadge(state, download, active)
    val running = download as? DownloadStatus.Running
    val percent = running?.let { downloadPercent(it.downloadedBytes, it.totalBytes) }
    var details by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainerLow)
        .border(1.dp, if (active) colors.primary else colors.outlineVariant, shape)
        .clickable(onClickLabel = "Model details") { details = !details }.padding(horizontal = 16.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 90.dp), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(model.name, style = typography.titleMedium)
                    Gap(6)
                    Text(formatSize(model.downloadBytes), style = typography.labelSmall, fontFamily = Mono, color = colors.onSurfaceVariant)
                }
                when (badge) {
                    ModelBadge.DOWNLOADING -> {
                        Text("$percent%", style = typography.labelSmall, fontFamily = Mono, color = colors.primary)
                        Box(Modifier.size(44.dp).clickable(role = Role.Button) { ModelDownloads.cancel(model) }, contentAlignment = Alignment.Center) {
                            IconPath(Glyph.Cancel, 22, label = "Cancel download")
                        }
                    }
                    ModelBadge.ACTIVE -> Row(Modifier.background(colors.primaryContainer, CircleShape)
                        .heightIn(min = 36.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconPath(Glyph.Check, 17)
                        Text("Active", color = colors.primary, style = typography.labelMedium)
                    }
                    ModelBadge.DOWNLOADED -> TextButton(onClick = onSetActive) { Text("Use model") }
                    ModelBadge.PAUSED, ModelBadge.FAILED -> TextButton(onClick = onDownload) {
                        Text(if (state is ModelState.Partial) "Resume" else "Retry")
                    }
                    ModelBadge.NOT_DOWNLOADED -> Box(Modifier.size(44.dp).clip(CircleShape).background(colors.surfaceContainerHigh)
                        .clickable(role = Role.Button, onClick = onDownload), contentAlignment = Alignment.Center) {
                        IconPath(Glyph.Download, 22, label = "Download ${model.name}")
                    }
                }
            }
            if (percent != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 11.dp).fillMaxWidth()
                .height(4.dp).background(colors.outlineVariant, CircleShape)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(percent / 100f, 0f..1f) }) {
                Spacer(Modifier.fillMaxWidth(percent / 100f).height(4.dp).background(colors.primary, CircleShape))
            }
        }
        if (ramNote?.warning == true) Text(ramNote.text, Modifier.padding(bottom = 12.dp), style = typography.bodyMedium, color = colors.error)
        if (download is DownloadStatus.Failed) Text("Download failed: ${download.message}", Modifier.padding(bottom = 12.dp), color = colors.error)
        if (details) {
            Hint(modelLine(model))
            Hint("License: ${model.license}")
            if (ramNote?.warning == false) Hint(ramNote.text)
            if (running != null) Hint("${formatBytes(running.downloadedBytes)} of ${formatBytes(running.totalBytes)}")
            else if (state is ModelState.Partial) Hint("${formatBytes(state.downloadedBytes)} of ${formatBytes(state.totalBytes)} downloaded.")
            if (running == null && state != ModelState.NotInstalled) {
                TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = colors.error) }
            }
            Gap(12)
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${model.name}?") },
        text = { Text("You can download it again later.") },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = colors.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
    )
}
