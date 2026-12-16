package app.sayso.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser

internal val colors @Composable get() = MaterialTheme.colorScheme
internal val typography @Composable get() = MaterialTheme.typography

internal enum class Glyph(val path: String) {
    Setup("M3 10v4M7.5 6v12M12 3v18M16.5 7v10M21 10v4"),
    Mic("M8 6a4 4 0 0 1 8 0v6a4 4 0 0 1 -8 0z M5 11v1a7 7 0 0 0 14 0v-1M12 19v3"),
    Keyboard("M2 5h20v14H2zM6 9h.1M10 9h.1M14 9h.1M18 9h.1M6 12h.1M10 12h.1M14 12h.1M18 12h.1M9 15h6"),
    Dictionary("M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14"),
    More("M5 11v2M12 11v2M19 11v2"),
    Back("M20 12H4m7-7-7 7 7 7"),
    Check("M4 12l5 5L20 6"),
    Next("M9 6l6 6-6 6"),
    Edit("M4 16L17 3l4 4-13 13-5 1zM14 6l4 4"),
    Search("M17 10a7 7 0 1 1 -14 0 7 7 0 1 1 14 0M15 15l6 6"),
    Add("M4 12h16M12 4v16"),
    Download("M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4"),
    Cancel("M5 5l14 14M19 5 5 19"),
}

@Composable
internal fun IconPath(icon: Glyph, size: Int = 24, tint: Color = colors.primary, label: String? = null) {
    val path = remember(icon) { PathParser.createPathFromPathData(icon.path).asComposePath() }
    Canvas(Modifier.size(size.dp).semantics { if (label != null) contentDescription = label }) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawPath(path, tint, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun Gap(height: Int) = Spacer(Modifier.height(height.dp))

@Composable
internal fun Page(title: String, titleGap: Int = 16, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        PageTitle(title, titleGap)
        content()
        Gap(32)
    }
}

@Composable
internal fun PageTitle(title: String, titleGap: Int = 16) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(title, style = typography.headlineLarge)
    }
    Gap(titleGap)
}

@Composable
internal fun Heading(title: String) {
    Box(Modifier.heightIn(min = 34.dp), contentAlignment = Alignment.CenterStart) {
        Text(title, style = typography.titleLarge)
    }
}

@Composable
internal fun Hint(text: String) = Text(text, color = colors.onSurfaceVariant, style = typography.bodyMedium)

@Composable
internal fun CheckMark(checked: Boolean) {
    val ring = if (checked) Modifier.background(colors.primary, CircleShape)
        else Modifier.border(2.dp, colors.onSurfaceVariant, CircleShape)
    Box(Modifier.size(24.dp).then(ring), contentAlignment = Alignment.Center) {
        if (checked) IconPath(Glyph.Check, 16, colors.onPrimary)
    }
}

@Composable
internal fun RuleRow(height: Int, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    HorizontalDivider(color = colors.outlineVariant)
    Row(Modifier.fillMaxWidth().then(modifier).heightIn(min = (height - 1).dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun LinkRow(title: String, value: String, height: Int = 50, hint: String? = null, onClick: () -> Unit) {
    RuleRow(height, Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = if (hint == null) typography.titleSmall else typography.titleMedium)
            if (hint != null) {
                Gap(4)
                Hint(hint)
            }
        }
        Text(value, Modifier.widthIn(max = 145.dp), color = colors.primary, style = typography.labelLarge, textAlign = TextAlign.End)
        Spacer(Modifier.width(5.dp))
        IconPath(Glyph.Next, 16)
    }
}

@Composable
internal fun Toggle(title: String, checked: Boolean, height: Int = 50, hint: String? = null, onChange: (Boolean) -> Unit) {
    RuleRow(height, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) {
        Column(Modifier.weight(1f).padding(end = 10.dp, top = 8.dp, bottom = 8.dp)) {
            Text(title, style = typography.titleSmall)
            if (hint != null) Hint(hint)
        }
        Box(Modifier.size(44.dp, 26.dp).background(if (checked) colors.primary else colors.onSurfaceVariant, CircleShape).padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
            Spacer(Modifier.size(20.dp).background(colors.surface, CircleShape))
        }
    }
}

@Composable
internal fun <T> Segments(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainerHigh, RoundedCornerShape(12.dp))
        .padding(4.dp).heightIn(min = 38.dp).height(IntrinsicSize.Min)) {
        options.forEach { option ->
            val active = option == selected
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 38.dp).clip(RoundedCornerShape(8.dp))
                .background(if (active) colors.primary else Color.Transparent)
                .selectable(active, role = Role.RadioButton, onClick = { onSelect(option) }), contentAlignment = Alignment.Center) {
                Text(label(option), color = if (active) colors.onPrimary else colors.onSurface,
                    style = typography.labelLarge, textAlign = TextAlign.Center)
            }
        }
    }
}
