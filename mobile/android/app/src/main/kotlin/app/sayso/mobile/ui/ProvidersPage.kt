package app.sayso.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.sayso.mobile.engine.CloudAsrProvider
import app.sayso.mobile.engine.CloudStyleProvider
import app.sayso.mobile.engine.VoiceCore
import app.sayso.mobile.engine.VoiceStyle
import app.sayso.mobile.settings.VoiceSettings
import app.sayso.mobile.voice.ramblerStyle

internal fun visibleStyles(settings: VoiceSettings, styles: List<VoiceStyle>): List<VoiceStyle> =
    if (settings.stylesConfigured) styles.filter { it.id != "raw" && it.prompt.isNotBlank() } else emptyList()

private enum class Editor { Speech, Styles }

@Composable
internal fun ProvidersPage(voice: VoiceCore, settings: VoiceSettings, update: ((VoiceSettings) -> VoiceSettings) -> Unit) {
    var editor by remember { mutableStateOf<Editor?>(null) }
    var menu by remember { mutableStateOf(false) }
    val cloud = settings.cloud
    val asr = asrProviderName(cloud.asrProvider)
    val style = styleProviderName(cloud.styleProvider)
    val styles = visibleStyles(settings, remember { voice.styles() })
    Page("Cloud providers", titleGap = 22) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Heading("Providers")
            Box {
                Row(Modifier.clickable { menu = true }.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Add", color = colors.primary, style = typography.labelLarge)
                    IconPath(Glyph.Next, 16)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Speech recognition") }, { menu = false; editor = Editor.Speech })
                    DropdownMenuItem({ Text("Voice styles") }, { menu = false; editor = Editor.Styles })
                }
            }
        }
        Gap(16)
        LinkRow("Speech recognition", if (settings.cloudAsrConfigured) asr else "Set up", 82,
            if (settings.cloudAsrConfigured) "Audio goes to $asr." else "Choose a speech provider.") { editor = Editor.Speech }
        LinkRow(if (settings.stylesConfigured) "Voice styles" else "Set up voice styles",
            if (settings.stylesConfigured) style else "Set up", 82,
            if (settings.stylesConfigured) "Text goes to $style." else "Connect a text provider for Rambler.") { editor = Editor.Styles }
        Gap(44)
        if (styles.isNotEmpty()) {
            val selected = ramblerStyle(styles, settings.styleId)
            Heading("Voice styles")
            Gap(14)
            Column(Modifier.selectableGroup()) {
                styles.forEach { option ->
                    val active = option.id == selected?.id
                    RuleRow(56, Modifier.selectable(active, role = Role.RadioButton, onClick = {
                        update { it.copy(styleId = option.id) }
                    })) {
                        Text(option.name, Modifier.weight(1f), style = typography.titleSmall)
                        CheckMark(active)
                    }
                }
            }
            Gap(18)
            Hint("Only Rambler sends transcripts to your text provider. Turn voice styles off for local cleanup.")
            Gap(10)
        }
        Hint("Keys stay on this phone and are never backed up. Private fields never use cloud providers.")
    }
    val close = { editor = null }
    when (editor) {
        Editor.Speech -> ProviderEditor("Speech recognition", CloudAsrProvider.entries, cloud.asrProvider, ::asrProviderName,
            ::asrHints, CloudAsrProvider.OFF, cloud.asrApiKey, cloud.asrBaseUrl, cloud.asrModel, close) { p, key, url, model ->
            update { it.copy(cloud = it.cloud.copy(asrProvider = p, asrApiKey = key, asrBaseUrl = url, asrModel = model)) }
        }
        Editor.Styles -> ProviderEditor("Voice styles", CloudStyleProvider.entries, cloud.styleProvider, ::styleProviderName,
            ::styleHints, CloudStyleProvider.OFF, cloud.styleApiKey, cloud.styleBaseUrl, cloud.styleModel, close) { p, key, url, model ->
            update { it.copy(cloud = it.cloud.copy(styleProvider = p, styleApiKey = key, styleBaseUrl = url, styleModel = model)) }
        }
        null -> Unit
    }
}

@Composable
private fun <P> ProviderEditor(title: String, providers: List<P>, initial: P, providerName: (P) -> String,
                               fieldHints: (P) -> CloudFieldHints, off: P, initialKey: String, initialUrl: String,
                               initialModel: String, close: () -> Unit, save: (P, String, String, String) -> Unit) {
    var provider by remember { mutableStateOf(initial) }
    // Do not carry credentials to a different provider, or save drafts in an activity bundle.
    var apiKey by remember(provider) { mutableStateOf(if (provider == initial) initialKey else "") }
    var baseUrl by remember(provider) { mutableStateOf(if (provider == initial) initialUrl else "") }
    var model by remember(provider) { mutableStateOf(if (provider == initial) initialModel else "") }
    var showKey by remember(provider) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val hints = fieldHints(provider)
    val ready = provider == off || if (hints.needsBaseUrl) baseUrl.isNotBlank() && model.isNotBlank() else apiKey.isNotBlank()
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box {
                    OutlinedButton(onClick = { menu = true }) { Text(providerName(provider)) }
                    DropdownMenu(menu, { menu = false }) {
                        for (p in providers) DropdownMenuItem({ Text(providerName(p)) }, { menu = false; provider = p })
                    }
                }
                if (provider != off) {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it.trim() },
                        label = { Text(if (hints.needsBaseUrl) "API key (if the server needs one)" else "API key") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        trailingIcon = { TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Hide" else "Show") } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it.trim() },
                        label = { Text(if (hints.needsBaseUrl) "Server URL" else "Server URL (optional)") },
                        placeholder = { Text(hints.baseUrl, color = MaterialTheme.colorScheme.outline) },
                        supportingText = if (hints.needsBaseUrl) null else ({ Text("Empty: ${hints.baseUrl}") }),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it.trim() },
                        label = { Text(if (hints.needsModel) "Model" else "Model (optional)") },
                        placeholder = { Text(hints.model, color = MaterialTheme.colorScheme.outline) },
                        supportingText = if (hints.needsModel) null else ({ Text("Empty: ${hints.model}") }),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = { TextButton(enabled = ready, onClick = { save(provider, apiKey, baseUrl, model); close() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
