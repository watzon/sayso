package app.sayso.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.sayso.mobile.engine.AutocorrectMode
import app.sayso.mobile.settings.KeyboardSettings

@Composable
fun SettingsScreen(
    settings: KeyboardSettings,
    onChange: (KeyboardSettings) -> Unit,
    onResetLearned: () -> Unit,
    telemetry: Boolean,
    onTelemetry: (Boolean) -> Unit,
) {
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var resetDone by rememberSaveable { mutableStateOf(false) }

    Page("Keyboard", titleGap = 12) {
        Heading("Typing")
        Gap(5)
        Choice("Autocorrect", AutocorrectMode.entries, settings.autocorrect, {
            when (it) {
                AutocorrectMode.OFF -> "Off"
                AutocorrectMode.NORMAL -> "Balanced"
                AutocorrectMode.STRICT -> "Strict"
            }
        }, "Strict corrects only when one word is a clear winner.") { onChange(settings.copy(autocorrect = it)) }
        Toggle("Next-word prediction", settings.nextWordPrediction) { onChange(settings.copy(nextWordPrediction = it)) }
        Toggle("Emoji suggestions", settings.emojiSuggestionsEnabled) { onChange(settings.copy(emojiSuggestionsEnabled = it)) }
        Toggle("Swipe typing", settings.swipeTypingEnabled) { onChange(settings.copy(swipeTypingEnabled = it)) }
        Toggle("Number row", settings.numberRowEnabled) { onChange(settings.copy(numberRowEnabled = it)) }
        Toggle("Double-space inserts a period", settings.doubleSpacePeriod) { onChange(settings.copy(doubleSpacePeriod = it)) }
        Gap(23)
        Heading("Keys & feedback")
        Gap(8)
        Choice("Key height", listOf(40, 44, 48, 52, 56), settings.keyHeightDp, {
            when (it) {
                40 -> "Compact"
                48 -> "Standard"
                56 -> "Tall"
                else -> "$it dp"
            }
        }) { onChange(settings.copy(keyHeightDp = it)) }
        Toggle("Haptics", settings.haptics, 48) { onChange(settings.copy(haptics = it)) }
        Toggle("Key sounds", settings.sound, 48) { onChange(settings.copy(sound = it)) }
        RuleRow(58, Modifier.clickable { confirmReset = true }) {
            Text("Reset learned data", Modifier.weight(1f), style = typography.titleSmall, color = colors.error)
            IconPath(Glyph.Next, 18, colors.error)
        }
        if (resetDone) Hint("Learned data cleared.")
        Gap(32)
        Heading("Privacy & diagnostics")
        Gap(10)
        Toggle("Developer diagnostics", settings.diagnostics,
            hint = "Show hit targets, learned offsets and candidate scores on the keyboard.") {
            onChange(settings.copy(diagnostics = it))
        }
        TelemetryToggle(telemetry, onTelemetry)
        Gap(32)
        TypingDiagnostics(settings.typingDiagnosticsEnabled) { onChange(settings.copy(typingDiagnosticsEnabled = it)) }
        Gap(20)
        Acknowledgements()
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset learned data?") },
            text = { Text("The keyboard forgets your touch offsets and typing history. Personal words and replacements stay. This cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetLearned()
                        confirmReset = false
                        resetDone = true
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

/** The telemetry switch, the same in Setup and Settings. */
@Composable
fun TelemetryToggle(checked: Boolean, onChange: (Boolean) -> Unit) = Toggle(
    "Anonymous usage telemetry", checked,
    hint = "Tells TelemetryDeck when Sayso starts and when a dictation finishes, with the version, system, model, and kind of style. Never your words, audio, or prompts.",
    onChange = onChange,
)

@Composable
private fun <T> Choice(title: String, options: List<T>, selected: T, label: (T) -> String,
                       hint: String? = null, onSelect: (T) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    LinkRow(title, label(selected), if (hint != null) 52 else 50) { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column {
                options.forEach { option ->
                    RuleRow(50, Modifier.clickable { onSelect(option); open = false }) {
                        Text(label(option), Modifier.weight(1f))
                        CheckMark(option == selected)
                    }
                }
                if (hint != null) Hint(hint)
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
    )
}
