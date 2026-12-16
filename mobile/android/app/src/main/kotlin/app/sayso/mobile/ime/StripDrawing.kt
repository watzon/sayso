package app.sayso.mobile.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.PathParser
import app.sayso.mobile.R
import app.sayso.mobile.engine.DictationMode

internal enum class StripIcon(data: String) {
    GRID("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z"),
    CLOSE("M5 5l14 14M5 19L19 5"),
    CHEVRON("M6 9l6 6 6-6"),
    MIC("M8 6a4 4 0 0 1 8 0v6a4 4 0 0 1 -8 0z M5 11v1a7 7 0 0 0 14 0v-1M12 19v3"),
    EMOJI("M22 12a10 10 0 1 1 -20 0 10 10 0 1 1 20 0M8 14q4 5 8 0M9 9v1M15 9v1"),
    DICTIONARY("M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14"),
    KEYBOARD("M2 5h20v14H2zM6 9h.1M10 9h.1M14 9h.1M18 9h.1M6 12h.1M10 12h.1M14 12h.1M18 12h.1M9 15h6"),
    CHECK("M4 12l5 5L20 6"),
    UNDO("M4 10h10a6 6 0 0 1 0 12M9 5l-5 5 5 5");

    val path = PathParser.createPathFromPathData(data)
}

/** Both strips draw in dp, with the same center line and type metrics. */
internal class StripDrawing(context: Context) {
    val medium = context.resources.getFont(R.font.instrumentsans_medium)
    val semibold = context.resources.getFont(R.font.instrumentsans_semibold)
    val regular = context.resources.getFont(R.font.instrumentsans_regular)
    val mono = context.resources.getFont(R.font.ibmplexmono_medium)
    private val scale = context.resources.configuration.fontScale.coerceIn(0.85f, 1.2f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    var palette = KeyboardPalette.LIGHT

    fun Canvas.box(x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float = h / 2) {
        paint.style = Paint.Style.FILL
        paint.color = color
        drawRoundRect(x - w / 2, y - h / 2, x + w / 2, y + h / 2, radius, radius, paint)
    }

    fun Canvas.icon(icon: StripIcon, x: Float, y: Float, size: Float = 22f, color: Int = palette.ink) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.8f
        paint.color = color
        save()
        translate(x - size / 2, y - size / 2)
        scale(size / 24, size / 24)
        drawPath(icon.path, paint)
        restore()
    }

    fun Canvas.label(value: String, x: Float, y: Float, max: Float, size: Float = 15f,
                     face: Typeface = semibold, color: Int = palette.ink, align: Paint.Align = Paint.Align.CENTER) {
        if (max <= 0) return
        text.typeface = face
        text.textSize = size * scale
        text.color = color
        text.textAlign = align
        val shown = TextUtils.ellipsize(value, text, max, TextUtils.TruncateAt.END)
        drawText(shown, 0, shown.length, x, y - (text.ascent() + text.descent()) / 2, text)
    }

    fun Canvas.modePill(mode: DictationMode, x: Float, w: Float, pressed: Boolean) {
        box(x, 29f, w, 38f, if (pressed) palette.pressedKey else palette.key)
        label(if (mode == DictationMode.STANDARD) "Standard" else "Rambler", x - 10f, 29f, w - 31f)
        icon(StripIcon.CHEVRON, x + w / 2 - 17f, 29f, 15f)
    }
}
