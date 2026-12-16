package app.sayso.mobile.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import app.sayso.mobile.engine.DictationMode

/** A separate window keeps the IME's measured height and key positions fixed. */
internal fun showModePopup(anchor: View, palette: KeyboardPalette, selected: DictationMode,
                           onSelect: (DictationMode) -> Unit): PopupWindow {
    val context = anchor.context
    val density = anchor.resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()
    val menu = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(palette.key)
            cornerRadius = 16f * density
            setStroke(dp(1), palette.rule)
        }
    }
    val popup = PopupWindow(menu, minOf(dp(264), anchor.width - dp(32)), dp(159), false).apply {
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        isOutsideTouchable = true
        elevation = dp(10).toFloat()
    }
    for (mode in DictationMode.entries) {
        val row = ModeOption(context, palette, mode, mode == selected)
        row.setOnClickListener {
            popup.dismiss()
            onSelect(mode)
        }
        menu.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(71)))
    }
    val location = IntArray(2)
    anchor.getLocationInWindow(location)
    popup.showAtLocation(anchor, Gravity.TOP or Gravity.LEFT, location[0] + dp(16), location[1] - dp(165))
    return popup
}

private class ModeOption(context: Context, palette: KeyboardPalette, mode: DictationMode,
                         private val checked: Boolean) : View(context) {
    private val drawing = StripDrawing(context).also { it.palette = palette }
    private val title = if (mode == DictationMode.STANDARD) "Standard" else "Rambler"
    private val detail = if (mode == DictationMode.STANDARD) "Keep my words" else "Clean up corrections"

    init {
        contentDescription = "$title. $detail"
        isSelected = checked
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) = with(drawing) {
        val d = resources.displayMetrics.density
        val w = width / d
        canvas.save()
        canvas.scale(d, d)
        if (checked || isPressed || isFocused) canvas.box(w / 2, 35.5f, w, 71f, palette.accentWash, 10f)
        canvas.label(title, 14f, 24f, w - 54f, 17f, semibold, if (checked) palette.accent else palette.ink, Paint.Align.LEFT)
        canvas.label(detail, 14f, 48f, w - 54f, 15f, regular, if (checked) palette.ink else palette.graphite, Paint.Align.LEFT)
        if (checked) canvas.icon(StripIcon.CHECK, w - 25f, 35.5f, color = palette.accent)
        canvas.restore()
    }
}
