package app.sayso.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.sayso.mobile.engine.Replacement
import app.sayso.mobile.engine.TypingEngine

@Composable
fun DictionaryScreen(engine: TypingEngine) {
    var words by remember { mutableStateOf(engine.personalWords()) }
    var replacements by remember { mutableStateOf(engine.replacements()) }
    fun refresh() {
        words = engine.personalWords()
        replacements = engine.replacements()
    }
    OnResume { refresh() }
    var shortcuts by rememberSaveable { mutableStateOf(false) }
    val search = rememberTextFieldState()
    val query = search.text.toString()
    // null closes the editor, an empty string adds an entry.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val entries = remember(words, replacements, shortcuts, query) {
        val all = if (shortcuts) replacements else words.map { Replacement(it, "") }
        all.filter { it.shortcut.contains(query, true) || it.expansion.contains(query, true) }
            .sortedBy { it.shortcut.lowercase() }
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        item {
            PageTitle("Dictionary", titleGap = 24)
            Segments(listOf(false, true), shortcuts, { if (it) "Replacements" else "Personal dictionary" }) {
                if (shortcuts != it) search.clearText()
                shortcuts = it
            }
            Gap(23)
            Box(Modifier.heightIn(min = 52.dp)) {
                Hint(if (shortcuts) "Turn a shortcut or a spoken phrase into the text you want."
                    else "Add names and words you want Sayso to recognize when you type or dictate.")
            }
            Gap(19)
            Search(search, shortcuts) { editing = "" }
            Gap(if (shortcuts) 16 else 31)
            if (shortcuts) Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Shortcut", Modifier.weight(1f), style = typography.labelSmall, color = colors.onSurfaceVariant)
                Text("Replacement", Modifier.weight(1.06f), style = typography.labelSmall, color = colors.onSurfaceVariant)
            }
            if (entries.isEmpty()) Hint(when {
                query.isNotEmpty() -> "No matches."
                shortcuts -> "No replacements yet."
                else -> "No personal words yet."
            })
        }
        items(entries, key = { it.shortcut }) { entry ->
            RuleRow(59, Modifier.clickable(onClickLabel = "Edit") { editing = entry.shortcut }) {
                Text(entry.shortcut, Modifier.weight(1f), style = typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (shortcuts) {
                    IconPath(Glyph.Next, 16, colors.onSurfaceVariant)
                    Text(entry.expansion, Modifier.weight(1.23f).padding(horizontal = 12.dp),
                        style = typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconPath(Glyph.Edit, 18, colors.onSurfaceVariant)
            }
        }
    }
    editing?.let { key ->
        val old = key.takeIf { it.isNotEmpty() }
        EntryEditor(shortcuts, old, replacements.find { it.shortcut == old }?.expansion.orEmpty(),
            dismiss = { editing = null },
            remove = {
                if (shortcuts) engine.removeReplacement(key) else engine.removePersonalWord(key)
                refresh()
                editing = null
            },
            save = { name, text ->
                val error = saveEntry(engine, old, name.trim(), if (shortcuts) text.trim() else null)
                refresh()
                if (error == null) {
                    editing = null
                    search.clearText()
                }
                error
            },
        )
    }
}

/** Engines may reject a write. Never remove the original before checking the new entry. */
internal fun saveEntry(engine: TypingEngine, old: String?, name: String, text: String?): String? {
    if (name.isBlank()) return "Enter a word or shortcut."
    if (text != null) {
        if (text.isBlank() || validateReplacement(name, text).any) return "Check the shortcut and replacement."
        val renamed = !name.equals(old, true)
        if (renamed && engine.replacements().any { it.shortcut.equals(name, true) }) return "That shortcut already exists."
        engine.putReplacement(Replacement(name, text))
        if (!replacementKept(engine.replacements(), name, text)) return "The keyboard did not save this replacement."
        if (old != null && renamed) engine.removeReplacement(old)
    } else {
        if (old == name) return null
        if (engine.personalWords().any { it != old && it.equals(name, true) }) return "That word already exists."
        engine.addPersonalWord(name)
        val saved = engine.personalWords()
        if (!saved.any { it.equals(name, true) && it != old }) return "The keyboard did not save this word."
        if (old != null && old in saved) engine.removePersonalWord(old)
    }
    return null
}

@Composable
private fun Search(search: TextFieldState, shortcuts: Boolean, add: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(12.dp)
        BasicTextField(search, Modifier.weight(1f).background(colors.surfaceContainerLow, shape)
            .border(1.dp, colors.onSurfaceVariant, shape), lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
            decorator = { field ->
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconPath(Glyph.Search, 20, colors.onSurfaceVariant)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (search.text.isEmpty()) Text(if (shortcuts) "Search replacements" else "Search words", color = colors.onSurfaceVariant)
                        field()
                    }
                }
            })
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(colors.primary)
            .clickable(role = Role.Button, onClick = add), contentAlignment = Alignment.Center) {
            IconPath(Glyph.Add, 22, colors.onPrimary, if (shortcuts) "Add replacement" else "Add word")
        }
    }
}

@Composable
private fun EntryEditor(shortcuts: Boolean, old: String?, initialText: String, dismiss: () -> Unit,
                        remove: () -> Unit, save: (String, String) -> String?) {
    var name by rememberSaveable { mutableStateOf(old.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(initialText) }
    var refused by remember { mutableStateOf<String?>(null) }
    val errors = if (shortcuts) validateReplacement(name, text) else ReplacementErrors(null, null)
    val noun = if (shortcuts) "replacement" else "word"
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (old == null) "Add $noun" else "Edit $noun") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it; refused = null }, singleLine = true, isError = errors.shortcut != null,
                    label = { Text(if (shortcuts) "Shortcut" else "Word") })
                if (shortcuts) OutlinedTextField(text, { text = it; refused = null }, singleLine = true,
                    isError = errors.text != null, label = { Text("Replacement") })
                (errors.shortcut ?: errors.text ?: refused)?.let { Text(it, color = colors.error) }
                if (old != null) TextButton(onClick = remove) { Text("Remove $noun", color = colors.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { refused = save(name, text) },
                enabled = name.isNotBlank() && (!shortcuts || text.isNotBlank()) && !errors.any) {
                Text(if (old == null) "Add" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
