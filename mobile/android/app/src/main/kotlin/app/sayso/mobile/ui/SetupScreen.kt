package app.sayso.mobile.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SetupScreen(
    status: KeyboardStatus,
    onEnableKeyboard: () -> Unit,
    onSwitchKeyboard: () -> Unit,
    telemetry: Boolean,
    onTelemetry: (Boolean) -> Unit,
    playground: TextFieldState,
) {
    val context = LocalContext.current
    var micGranted by remember { mutableStateOf(hasMic(context)) }
    // Survives rotation, not process death: after a restart one more tap asks Android again,
    // which answers at once when the denial is permanent.
    var micAsked by rememberSaveable { mutableStateOf(false) }
    var micRationale by remember { mutableStateOf(false) }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        micAsked = true
        micRationale = context.findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true
    }
    OnResume {
        micGranted = hasMic(context)
        micRationale = context.findActivity()?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true
    }
    val mic = micStep(micGranted, micAsked, micRationale)
    val completed = listOf(status.enabled, status.selected, micGranted).count { it }
    Page("Set up Sayso") {
        Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$completed of 3 steps complete", Modifier.weight(1f), style = typography.labelLarge, color = colors.onSurfaceVariant)
            Box(Modifier.size(112.dp, 6.dp).background(colors.outlineVariant, CircleShape)) {
                Spacer(Modifier.fillMaxWidth(completed / 3f).height(6.dp).background(colors.primary, CircleShape))
            }
        }
        Gap(16)
        Step(1, "Enable keyboard", status.enabled, "Enable", onEnableKeyboard)
        Step(2, "Switch to Sayso", status.selected, "Switch", onSwitchKeyboard, enabled = status.enabled)
        Step(3, "Allow microphone", micGranted, if (mic == MicStep.BLOCKED) "Settings" else "Allow", {
            if (mic == MicStep.BLOCKED) {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            } else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        })
        Gap(3)
        Hint(when {
            mic == MicStep.BLOCKED -> "Open Settings, choose Permissions, and allow microphone access for dictation."
            !status.enabled -> "Turn on Sayso Keyboard in Android’s keyboard settings. Only dictation needs the microphone."
            !status.selected -> "Choose Sayso Keyboard in the keyboard picker to start typing."
            micGranted -> "You’re ready to type, swipe and dictate with Sayso."
            else -> "Only dictation needs the microphone. You can already type and swipe."
        })
        Gap(39)
        Heading("Try the keyboard")
        Gap(15)
        var focused by remember { mutableStateOf(false) }
        val reveal = remember { BringIntoViewRequester() }
        val keyboardHeight = WindowInsets.ime.getBottom(LocalDensity.current)
        LaunchedEffect(focused, keyboardHeight) {
            if (focused && keyboardHeight > 0) reveal.bringIntoView()
        }
        val shape = RoundedCornerShape(14.dp)
        val style = typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 23.sp, color = colors.onSurface)
        BasicTextField(
            state = playground,
            textStyle = style,
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.fillMaxWidth().bringIntoViewRequester(reveal).onFocusChanged { focused = it.isFocused }
                .background(colors.surfaceContainerLow, shape)
                .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.onSurfaceVariant, shape),
            decorator = { field ->
                Box(Modifier.fillMaxWidth().heightIn(min = 112.dp).padding(16.dp)) {
                    if (playground.text.isEmpty()) Text("Type or swipe here", style = style, color = colors.onSurfaceVariant)
                    field()
                }
            },
        )
        Gap(10)
        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            IconPath(Glyph.Mic, 19)
            Spacer(Modifier.width(8.dp))
            Hint(if (micGranted) "Tap the mic on the keyboard to dictate." else "Allow mic access to try dictation.")
        }
        Gap(32)
        TelemetryToggle(telemetry, onTelemetry)
    }
}

@Composable
private fun Step(number: Int, title: String, done: Boolean, action: String, onAction: () -> Unit, enabled: Boolean = true) {
    RuleRow(64) {
        if (done) CheckMark(true) else {
            Box(Modifier.size(24.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Text(number.toString(), color = colors.primary, style = typography.labelLarge)
            }
        }
        Text(title, Modifier.weight(1f).padding(horizontal = 12.dp), style = typography.titleMedium)
        if (done) Hint("Done") else Button(onClick = onAction, enabled = enabled,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) { Text(action) }
    }
}

enum class MicStep {
    GRANTED,

    /** Not granted, and asking shows Android's prompt. */
    ASK,

    /** Denied for good: Android shows no prompt any more, only app settings can grant it. */
    BLOCKED,
}

/**
 * Before the first request Android reports no rationale, the same as after a
 * permanent denial, so only a denial seen in this session counts as blocked.
 */
fun micStep(granted: Boolean, askedBefore: Boolean, showRationale: Boolean): MicStep = when {
    granted -> MicStep.GRANTED
    askedBefore && !showRationale -> MicStep.BLOCKED
    else -> MicStep.ASK
}

private fun hasMic(context: Context) =
    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
