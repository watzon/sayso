package app.sayso.mobile.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import app.sayso.mobile.R
import kotlin.math.roundToInt

internal fun emojiColumns(width: Int, density: Float) = ((width / density - 24f) / 45f).roundToInt().coerceAtLeast(1)

internal class EmojiToneLayout(panelWidth: Float, anchor: Float, private val count: Int, density: Float) {
    private val inset = 7f * density
    private val margin = 14f * density
    val option = ((panelWidth - 2 * (margin + inset)) / count).coerceIn(1f, 46f * density)
    private val width = option * count + 2 * inset
    val left = tonePickerLeft(anchor - 13f * density, width, panelWidth, margin)
    val right = left + width

    fun center(i: Int) = left + inset + (i + 0.5f) * option
    fun indexAt(x: Float) = ((x - left - inset) / option).toInt().coerceIn(0, count - 1)
}

internal class EmojiIcon(context: Context, label: String, path: String, private val size: Int) : View(context) {
    private val density = resources.displayMetrics.density
    private val icon = PathParser.createPathFromPathData(path)
    private val scale = density * size / 24f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.8f
    }
    var palette = KeyboardPalette.LIGHT
        set(value) {
            field = value
            invalidate()
        }

    init {
        contentDescription = label
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate((width + paddingLeft - paddingRight) / 2f, height / 2f)
        if (isSelected || isPressed || isFocused) {
            val r = minOf(19f * density, width / 2f, height / 2f)
            paint.style = Paint.Style.FILL
            paint.color = if (isSelected) palette.accent else palette.pressedKey
            canvas.drawRoundRect(-r, -r, r, r, 11f * density, 11f * density, paint)
        }
        canvas.scale(scale, scale)
        canvas.translate(-12f, -12f)
        paint.style = Paint.Style.STROKE
        paint.color = when {
            isSelected -> palette.onAccent
            size == 22 -> palette.ink
            else -> palette.graphite
        }
        canvas.drawPath(icon, paint)
        canvas.restore()
    }
}

/** The same strip switches from a search button to an IME-owned query, never an editor. */
internal class EmojiInputStrip(
    context: Context,
    onBack: () -> Unit,
    private val onDelete: () -> Unit,
    onSearch: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
) : LinearLayout(context) {
    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
    private val back = if (onSearch == null) {
        EmojiIcon(context, "Back to emoji", "M20 12H4m7-7-7 7 7 7", 22)
    } else {
        EmojiIcon(context, "Keyboard", "M2 5h20v14H2zM6 9h.1M10 9h.1M14 9h.1M18 9h.1M6 12h.1M10 12h.1M14 12h.1M18 12h.1M9 15h6", 22)
    }
    private val delete = EmojiIcon(context, "Backspace", "M2 12l6-8h13v16H8zM11 9l6 6m0-6-6 6", 22)
    private val search = EmojiIcon(context, "", "M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0M15 15l6 6", 19)
    private val clear = EmojiIcon(context, "Clear search", "M5 5l14 14M5 19L19 5", 18)
    private val fieldBackground = GradientDrawable().apply { cornerRadius = dp(12).toFloat() }
    private val label = TextView(context).apply {
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        if (Build.VERSION.SDK_INT >= 29) importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO
        hint = "Search emoji"
        typeface = resources.getFont(R.font.instrumentsans_medium)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.START
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, 0, 0)
    }
    private val repeatDelete = object : Runnable {
        override fun run() {
            if (!delete.isPressed || !delete.isShown) return
            onDelete()
            delete.postDelayed(this, 60L)
        }
    }
    var palette = KeyboardPalette.LIGHT
        set(value) {
            field = value
            for (icon in listOf(back, delete, search, clear)) icon.palette = value
            fieldBackground.setColor(value.key)
            label.setTextColor(value.ink)
            label.setHintTextColor(value.graphite)
            invalidate()
        }
    private val rule = Paint()

    init {
        setWillNotDraw(false)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(3))
        back.setPadding(0, 0, dp(7), 0)
        delete.setPadding(dp(7), 0, 0, 0)
        back.setOnClickListener { onBack() }
        delete.setOnClickListener { onDelete() }
        @SuppressLint("ClickableViewAccessibility")
        delete.setOnTouchListener { _, event ->
            if (event.actionMasked != MotionEvent.ACTION_MOVE) delete.removeCallbacks(repeatDelete)
            false
        }
        delete.setOnLongClickListener {
            repeatDelete.run()
            true
        }
        clear.visibility = GONE
        if (onClear != null) clear.setOnClickListener { onClear() }
        val field = LinearLayout(context).apply {
            background = fieldBackground
            setPadding(dp(12), 0, 0, 0)
            addView(search, LayoutParams(dp(19), LayoutParams.MATCH_PARENT))
            addView(label, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(clear, LayoutParams(dp(42), LayoutParams.MATCH_PARENT))
            if (onSearch != null) setOnClickListener { onSearch() }
        }
        addView(back, LayoutParams(dp(45), dp(48)))
        addView(field, LayoutParams(0, dp(42), 1f))
        addView(delete, LayoutParams(dp(45), dp(48)))
        palette = KeyboardPalette.LIGHT
    }

    override fun onDraw(canvas: Canvas) {
        rule.color = palette.rule
        canvas.drawRect(0f, 0f, width.toFloat(), dp(1).toFloat(), rule)
    }

    fun showQuery(query: String) {
        label.text = if (query.isEmpty()) "" else "$query|"
        clear.visibility = if (query.isEmpty()) GONE else VISIBLE
    }
}
