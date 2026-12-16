package app.sayso.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.sayso.mobile.asr.LOCAL_ASR_BUILT
import app.sayso.mobile.asr.ModelManager
import app.sayso.mobile.engine.DictationMode
import app.sayso.mobile.engine.VoiceCore
import app.sayso.mobile.settings.VoiceEngineChoice
import app.sayso.mobile.settings.VoiceSettings
import app.sayso.mobile.settings.VoiceSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun VoiceScreen(voice: VoiceCore, page: VoicePage, navigate: (VoicePage) -> Unit) {
    val context = LocalContext.current
    val store = remember { VoiceSettingsStore(context) }
    val manager = remember { ModelManager.forApp(context) }
    var settings by remember { mutableStateOf(store.load()) }
    var diskTick by remember { mutableIntStateOf(0) }
    fun refresh() {
        settings = store.load()
        diskTick++
    }
    fun update(change: (VoiceSettings) -> VoiceSettings) {
        // A background download may have changed the active model since composition.
        settings = change(store.load())
        store.save(settings)
    }
    OnResume { refresh() }
    LaunchedEffect(manager) {
        withContext(Dispatchers.IO) { manager.deleteRetired() }
    }
    // Also observe downloads started by an earlier activity instance.
    val running = ModelDownloads.status.filterValues { it is DownloadStatus.Running }.keys
    val active = remember(diskTick, running) { manager.activeModel() }
    when (page) {
        VoicePage.Models -> ModelsPage(manager, active, diskTick, ::refresh)
        VoicePage.Providers -> ProvidersPage(voice, settings, ::update)
        VoicePage.Main -> Page("Voice", titleGap = 17) {
            Heading("Default mode")
            Gap(13)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ModeCard("Standard", "Keep your words. Say “comma”, “period”, “new line” or name an emoji.",
                    settings.dictationMode == DictationMode.STANDARD) {
                    update { it.copy(dictationMode = DictationMode.STANDARD) }
                }
                ModeCard("Rambler", "Speak freely. Say “Thursday, no, Friday” and Sayso keeps only Friday.",
                    settings.dictationMode == DictationMode.RAMBLER) {
                    update { it.copy(dictationMode = DictationMode.RAMBLER) }
                }
            }
            Gap(26)
            Heading("Speech engine")
            Gap(14)
            Segments(VoiceEngineChoice.entries, settings.engine, { it.name.lowercase().replaceFirstChar(Char::uppercaseChar) }) { engine ->
                update { it.copy(engine = engine) }
            }
            Gap(16)
            LinkRow("On-device models", active?.name ?: "Set up", 58) { navigate(VoicePage.Models) }
            val connected = settings.stylesConfigured || settings.cloudAsrConfigured
            LinkRow("Cloud providers", if (connected) "Connected" else "Set up", 54) { navigate(VoicePage.Providers) }
            Gap(3)
            Box(Modifier.fillMaxWidth().clickable { navigate(VoicePage.Providers) }.heightIn(min = 32.dp)) {
                Hint(if (settings.stylesConfigured) "Manage your providers and voice styles." else "Connect a provider to use voice styles.")
            }
            Gap(18)
            Toggle("Hands-free", settings.handsFree, hint = "Stop also sends the message and starts listening again.") { enabled ->
                update { it.copy(handsFree = enabled) }
            }
            Gap(12)
            Hint(when (settings.engine) {
                VoiceEngineChoice.AUTO -> "Auto uses a local model first, then Android speech recognition, which may send audio to its provider."
                VoiceEngineChoice.LOCAL -> if (LOCAL_ASR_BUILT && active != null) "Local runs offline without fallback."
                    else "Local needs an active on-device model. It won’t fall back to another engine."
                VoiceEngineChoice.SYSTEM -> "Android speech recognition may send audio to its provider."
                VoiceEngineChoice.CLOUD -> if (settings.cloudAsrConfigured) "Cloud sends audio to ${asrProviderName(settings.cloud.asrProvider)}, except in private fields."
                    else "Set up a speech provider first. Until then, Sayso tries local and system recognition."
            })
        }
    }
}

@Composable
private fun ModeCard(title: String, description: String, selected: Boolean, onSelect: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 104.dp).clip(shape)
        .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
        .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
        .selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 20.dp)) {
            Text(title, style = typography.titleMedium)
            Gap(4)
            Text(description, style = typography.bodyMedium, color = if (selected) colors.onSurface else colors.onSurfaceVariant)
        }
        CheckMark(selected)
    }
}
