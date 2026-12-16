package app.sayso.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.sayso.mobile.engine.TypingEngine
import app.sayso.mobile.engine.createVoiceCore
import app.sayso.mobile.settings.KeyboardSettingsStore
import app.sayso.mobile.telemetry.Telemetry

data class KeyboardStatus(val enabled: Boolean, val selected: Boolean)

internal enum class AppTab(val icon: Glyph) {
    Setup(Glyph.Setup), Voice(Glyph.Mic), Keyboard(Glyph.Keyboard), Dictionary(Glyph.Dictionary),
}

internal fun toolbarTab(value: String?): AppTab? = when (value) {
    "dictionary" -> AppTab.Dictionary
    "keyboard" -> AppTab.Keyboard
    else -> null
}

internal enum class VoicePage { Main, Models, Providers }

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SaysoApp(
    status: KeyboardStatus,
    store: KeyboardSettingsStore,
    engine: TypingEngine,
    requestedTab: AppTab?,
    onTabConsumed: () -> Unit,
    onEnableKeyboard: () -> Unit,
    onSwitchKeyboard: () -> Unit,
) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(store.load()) }
    val telemetry = remember { Telemetry.get(context) }
    var telemetryOn by remember { mutableStateOf(telemetry.enabled) }
    val setTelemetry = { on: Boolean ->
        telemetry.enabled = on
        telemetryOn = on
    }
    val voice = remember { createVoiceCore(context) }
    var tab by rememberSaveable { mutableStateOf(requestedTab ?: AppTab.Setup) }
    var page by rememberSaveable { mutableStateOf(VoicePage.Main) }
    var history by rememberSaveable { mutableStateOf(false) }
    val playground = rememberTextFieldState()
    fun navigate(destination: AppTab) {
        history = false
        page = VoicePage.Main
        tab = destination
    }
    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            navigate(requestedTab)
            onTabConsumed()
        }
    }
    val detail = history || page != VoicePage.Main
    BackHandler(detail) { navigate(tab) }
    SaysoTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding().displayCutoutPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.widthIn(max = 620.dp).weight(1f)) {
                    if (detail) {
                        Row(Modifier.padding(start = 20.dp).clickable { navigate(tab) }.height(52.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconPath(Glyph.Back, 20)
                            Text(tab.name, color = colors.primary, style = typography.titleSmall)
                        }
                    } else Header { history = true }
                    when {
                        history -> HistoryScreen(voice)
                        tab == AppTab.Setup -> SetupScreen(status, onEnableKeyboard, onSwitchKeyboard,
                            telemetryOn, setTelemetry, playground)
                        tab == AppTab.Voice -> VoiceScreen(voice, page) { page = it }
                        tab == AppTab.Dictionary -> DictionaryScreen(engine)
                        else -> SettingsScreen(
                            settings = settings,
                            onChange = { settings = it; store.save(it) },
                            onResetLearned = engine::resetLearnedData,
                            telemetry = telemetryOn,
                            onTelemetry = setTelemetry,
                        )
                    }
                }
                if (!WindowInsets.isImeVisible) Navigation(tab, ::navigate)
            }
        }
    }
}

@Composable
private fun Header(openHistory: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val accent = colors.primary
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(50.dp, 34.dp)) {
            listOf(3, 6, 12, 20, 9, 6, 16, 27, 22, 14).forEachIndexed { i, height ->
                val x = (2 + i * 5).dp.toPx()
                val half = height.dp.toPx() / 2
                drawLine(accent, Offset(x, center.y - half), Offset(x, center.y + half), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        Text("Sayso", Modifier.weight(1f).padding(start = 8.dp), style = typography.titleLarge,
            fontWeight = FontWeight.SemiBold, fontSize = 23.sp, letterSpacing = (-0.04).em)
        Box(Modifier.size(48.dp).clickable { menu = true }, contentAlignment = Alignment.Center) {
            IconPath(Glyph.More, tint = colors.onSurfaceVariant, label = "More options")
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("History") }, onClick = { menu = false; openHistory() })
            }
        }
    }
}

@Composable
private fun Navigation(tab: AppTab, navigate: (AppTab) -> Unit) {
    HorizontalDivider(color = colors.outlineVariant)
    Row(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(horizontal = 11.dp).selectableGroup()) {
        AppTab.entries.forEach { destination ->
            val selected = tab == destination
            val tint = if (selected) colors.primary else colors.onSurfaceVariant
            Column(Modifier.weight(1f).selectable(selected, role = Role.Tab, onClick = { navigate(destination) }).heightIn(min = 71.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                IconPath(destination.icon, tint = tint)
                Text(destination.name, color = tint, style = typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}
