package app.sayso.mobile.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import androidx.core.graphics.withClip
import androidx.core.graphics.withSave
import app.sayso.mobile.R
import app.sayso.mobile.engine.Diagnostics
import app.sayso.mobile.keyboard.AccentCells
import app.sayso.mobile.keyboard.Key
import app.sayso.mobile.keyboard.KeyCodes
import app.sayso.mobile.keyboard.KeyKind
import app.sayso.mobile.keyboard.Keyboard
import app.sayso.mobile.keyboard.KeyboardLayouts
import app.sayso.mobile.keyboard.KeyboardMode
import app.sayso.mobile.keyboard.Shift
import app.sayso.mobile.keyboard.SwipeTrace
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

interface KeyboardActionListener {
    /** A letter key was tapped at the given point. The engine decides which letter it was. */
    fun onLetter(key: Key, x: Float, y: Float, timeMs: Long)
    fun onSwipe(trace: FloatArray, pointCount: Int)
    fun onTap(key: Key, x: Float, y: Float, perform: () -> Unit)
    fun onText(text: String, accent: Boolean = false)
    fun onSpecialKey(code: Int, timeMs: Long)
    fun onSpace()
    fun onSpaceLongPress()
    fun onBackspace(repeated: Boolean = false)
    fun onDeleteWord()
    fun onCursorMove(steps: Int)
    fun onKeyboardLaidOut(keyboard: Keyboard)
}

/**
 * The key grid, drawn on a Canvas. Previews and the accent picker are drawn
 * above the view's top edge, into the suggestion strip, so the parent must not
 * clip its children.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: KeyboardActionListener) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale
    private fun dp(v: Float) = v * density
    private fun sp(v: Float) = v * scaledDensity

    var palette: KeyboardPalette = KeyboardPalette.LIGHT
        set(value) { field = value; invalidate() }
    var hapticsEnabled = true
    var soundEnabled = false
    var shift: Shift = Shift.OFF
        set(value) { if (field != value) { field = value; invalidate() } }
    var enterLabel: String = "return"
        set(value) { field = value; invalidate() }
    var diagnostics: Diagnostics? = null
        set(value) { field = value; invalidate() }

    var swipeTypingEnabled = false
        set(value) {
            if (field && !value) cancelAllTouches()
            field = value
        }
    var keyHeightDp = 48
        set(value) {
            if (field == value) return
            field = value
            keyboard = null
            cancelAllTouches()
            requestLayout()
        }
    var numberRowEnabled = false
        set(value) {
            if (field == value) return
            field = value
            keyboard = null
            cancelAllTouches()
            requestLayout()
        }

    var mode: KeyboardMode = KeyboardMode.LETTERS
        set(value) {
            if (field == value) return
            field = value
            keyboard = null
            cancelAllTouches()
            requestLayout()
        }

    var keyboard: Keyboard? = null
        private set

    private val radius = dp(8f)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val letterFace = resources.getFont(R.font.instrumentsans_medium)
    private val hintFace = resources.getFont(R.font.ibmplexmono_medium)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1f) }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.5f); strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val path = Path()

    private val trail = Paint(stroke)
    private val trailMeasure = PathMeasure()
    private val trailSegment = Path()
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(dp(12f), 0f, dp(3f), 0x33000000) }
    private val trace = SwipeTrace()
    private val pointers = HashMap<Int, Pointer>()

    private enum class Phase { PRESSED, SWIPING, ACCENTS, TRACKPAD, REPEAT, WORD_DELETE, DONE }

    private inner class Pointer(val key: Key, val downX: Float, val downY: Float, val downTime: Long) {
        var phase = Phase.PRESSED
        var tracing = false
        lateinit var cells: AccentCells
        var accentIndex = 0
        var trackX = downX
        val longPress = Runnable { onLongPress(this) }
        val repeat: Runnable = object : Runnable {
            override fun run() {
                if (phase != Phase.PRESSED && phase != Phase.REPEAT) return
                phase = Phase.REPEAT
                listener.onBackspace(repeated = true)
                postDelayed(this, REPEAT_INTERVAL_MS)
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val rows = KeyboardLayouts.rows(mode, numberRowEnabled).size
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(rows * KeyboardLayouts.pitch(keyHeightDp).toFloat()).roundToInt() + paddingBottom)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (width == 0 || (!changed && keyboard?.mode == mode)) return
        cancelAllTouches()
        val built = KeyboardLayouts.buildForView(mode, width.toFloat(), density, numberRowEnabled, keyHeightDp)
        keyboard = built
        listener.onKeyboardLaidOut(built)
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val board = keyboard ?: return false
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // Once a stroke owns the keyboard, ignore stray fingers until it finishes.
                if (pointers.values.any { it.phase == Phase.SWIPING }) return true
                // A new finger commits the held key first. Its callback may change the layout.
                pointers.values.firstOrNull { it.phase == Phase.PRESSED }?.let { commit(it) }
                if (board !== keyboard) return true
                val x = event.getX(index)
                val y = event.getY(index)
                val key = board.keyAt(x, y) ?: return true
                val pointer = Pointer(key, x, y, event.eventTime)
                pointer.tracing = swipeTypingEnabled && trace.begin(key, x, y, event.eventTime, event.pointerCount)
                pointers[event.getPointerId(index)] = pointer
                onDown(pointer)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                pointers[event.getPointerId(i)]?.let {
                    sampleSwipe(it, event, i)
                    onMove(it, event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                pointers.remove(event.getPointerId(index))?.let {
                    sampleSwipe(it, event, index)
                    onUp(it)
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelAllTouches()
        }
        invalidateWithPopups()
        return true
    }

    private fun onDown(p: Pointer) {
        if (soundEnabled) playSoundEffect(SoundEffectConstants.CLICK)
        if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        when (p.key.spec.kind) {
            KeyKind.SHIFT -> { tap(p) { listener.onSpecialKey(KeyCodes.SHIFT, p.downTime) }; p.phase = Phase.DONE }
            KeyKind.BACKSPACE -> { tap(p) { listener.onBackspace() }; postDelayed(p.repeat, LONG_PRESS_MS) }
            KeyKind.SPACE -> postDelayed(p.longPress, LONG_PRESS_MS)
            else -> if (p.key.spec.longPress.isNotEmpty()) postDelayed(p.longPress, LONG_PRESS_MS)
        }
    }

    private fun sampleSwipe(p: Pointer, event: MotionEvent, index: Int) {
        if (!p.tracing || (p.phase != Phase.PRESSED && p.phase != Phase.SWIPING)) return
        for (i in 0 until event.historySize) {
            trace.add(event.getHistoricalX(index, i), event.getHistoricalY(index, i), event.getHistoricalEventTime(i))
        }
        trace.add(event.getX(index), event.getY(index), event.eventTime)
        if (trace.active && p.phase == Phase.PRESSED) {
            removeCallbacks(p.longPress)
            p.phase = Phase.SWIPING
        }
    }

    private fun onMove(p: Pointer, x: Float, y: Float) {
        when (p.phase) {
            Phase.PRESSED -> when (p.key.spec.kind) {
                KeyKind.SPACE -> if (abs(x - p.downX) > dp(16f)) {
                    removeCallbacks(p.longPress)
                    p.phase = Phase.TRACKPAD
                    p.trackX = x
                }
                KeyKind.BACKSPACE -> if (p.downX - x > dp(24f)) startWordDelete(p, x)
                else -> Unit
            }
            Phase.REPEAT -> if (p.downX - x > dp(24f)) startWordDelete(p, x)
            Phase.TRACKPAD -> {
                val step = dp(10f)
                val steps = ((x - p.trackX) / step).toInt()
                if (steps != 0) {
                    listener.onCursorMove(steps)
                    p.trackX += steps * step
                }
            }
            Phase.WORD_DELETE -> if (p.trackX - x > dp(40f)) {
                listener.onDeleteWord()
                p.trackX = x
            }
            Phase.ACCENTS -> {
                p.accentIndex = p.cells.indexAt(x)
            }
            Phase.SWIPING, Phase.DONE -> Unit
        }
    }

    private fun startWordDelete(p: Pointer, x: Float) {
        removeCallbacks(p.repeat)
        p.phase = Phase.WORD_DELETE
        p.trackX = x
        listener.onDeleteWord()
    }

    private fun onUp(p: Pointer) {
        removeCallbacks(p.longPress)
        removeCallbacks(p.repeat)
        when (p.phase) {
            Phase.PRESSED -> commit(p)
            Phase.SWIPING -> listener.onSwipe(trace.points, trace.count)
            Phase.ACCENTS -> tap(p) { listener.onText(cased(p.key.spec.longPress[p.accentIndex]), accent = true) }
            else -> Unit
        }
        p.phase = Phase.DONE
    }

    private fun tap(p: Pointer, perform: () -> Unit) = listener.onTap(p.key, p.downX, p.downY, perform)

    private fun commit(p: Pointer) {
        removeCallbacks(p.longPress)
        p.phase = Phase.DONE
        val spec = p.key.spec
        if (spec.kind == KeyKind.SHIFT || spec.kind == KeyKind.BACKSPACE) return
        tap(p) {
            when (spec.kind) {
                KeyKind.LETTER -> listener.onLetter(p.key, p.downX, p.downY, p.downTime)
                KeyKind.CHARACTER -> listener.onText(spec.label)
                KeyKind.SPACE -> listener.onSpace()
                else -> listener.onSpecialKey(spec.code, p.downTime)
            }
        }
    }

    private fun onLongPress(p: Pointer) {
        if (p.phase != Phase.PRESSED) return
        if (p.key.spec.kind == KeyKind.SPACE) {
            p.phase = Phase.DONE
            listener.onSpaceLongPress()
            return
        }
        if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        p.phase = Phase.ACCENTS
        p.cells = AccentCells(p.key, width.toFloat(), density)
        p.accentIndex = p.cells.indexAt(p.downX)
        invalidateWithPopups()
    }

    fun cancelAllTouches() {
        for (p in pointers.values) {
            removeCallbacks(p.longPress)
            removeCallbacks(p.repeat)
        }
        pointers.clear()
        invalidateWithPopups()
    }

    // Previews and the accent picker draw above this view's bounds, which its own invalidate does not repaint.
    private fun invalidateWithPopups() {
        invalidate()
        rootView.invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelAllTouches()
        super.onDetachedFromWindow()
    }

    private fun cased(label: String) = if (shift != Shift.OFF) label.uppercase() else label

    // Drawing

    override fun onDraw(canvas: Canvas) {
        val board = keyboard ?: return
        // Not drawColor: the parents do not clip children, so it would paint over the strip above.
        fill.color = palette.ground
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        val pressed = pointers.values.filter { it.phase != Phase.DONE && it.phase != Phase.SWIPING }.map { it.key }.toSet()
        for (key in board.keys) drawKey(canvas, key, key in pressed)
        diagnostics?.let { drawDiagnostics(canvas, it) }
        for (p in pointers.values) {
            when {
                p.phase == Phase.SWIPING -> drawTrail(canvas)
                p.phase == Phase.ACCENTS -> drawAccents(canvas, p)
                p.phase == Phase.PRESSED && (p.key.spec.kind == KeyKind.LETTER || p.key.spec.kind == KeyKind.CHARACTER) -> drawPreview(canvas, p.key)
            }
        }
    }

    private fun drawTrail(canvas: Canvas) {
        val points = trace.points
        val end = (trace.count - 1) * 3
        path.rewind()
        path.moveTo(points[0], points[1])
        for (i in 3 until end step 3) {
            path.quadTo(points[i], points[i + 1], (points[i] + points[i + 3]) / 2f, (points[i + 1] + points[i + 4]) / 2f)
        }
        path.lineTo(points[end], points[end + 1])
        trail.color = palette.accent
        trailMeasure.setPath(path, false)
        val length = trailMeasure.length
        canvas.withClip(0, 0, width, height) {
            trail.strokeWidth = dp(6f)
            trail.alpha = 115
            drawPath(path, trail)
            // Taper only the illuminated tip; the engine receives the unmodified trace.
            val tip = minOf(length, dp(266f))
            for (i in 1..8) {
                trailSegment.rewind()
                trailMeasure.getSegment(length - tip + tip * (i - 1) / 8, length - tip + tip * i / 8, trailSegment, true)
                trail.strokeWidth = dp(i * 0.5f)
                trail.alpha = 189
                drawPath(trailSegment, trail)
            }
            fill.color = palette.accent
            fill.alpha = 77
            drawCircle(points[end], points[end + 1], dp(11f), fill)
        }
    }

    private fun drawKey(canvas: Canvas, key: Key, pressed: Boolean) {
        val spec = key.spec
        val accent = pressed || spec.kind == KeyKind.ENTER || (spec.kind == KeyKind.SHIFT && shift != Shift.OFF)
        val digit = spec.kind == KeyKind.CHARACTER && spec.label.single().isDigit()
        val ink = if (accent) palette.onAccent else palette.ink
        rect.set(key.left, key.top, key.right, key.bottom)
        fill.color = palette.keyShadow
        rect.offset(0f, dp(1.5f))
        canvas.drawRoundRect(rect, radius, radius, fill)
        rect.offset(0f, -dp(1.5f))
        fill.color = when {
            accent -> palette.accent
            digit || spec.kind !in PLAIN_KEYS -> palette.modifierKey
            else -> palette.key
        }
        canvas.drawRoundRect(rect, radius, radius, fill)
        outline.color = palette.rule
        outline.alpha = 64
        outline.strokeWidth = dp(0.5f)
        rect.inset(outline.strokeWidth / 2, outline.strokeWidth / 2)
        canvas.drawRoundRect(rect, radius, radius, outline)

        val cx = key.centerX
        val cy = key.centerY
        when (spec.kind) {
            KeyKind.LETTER -> {
                val hint = if (numberRowEnabled) -1 else "qwertyuiop".indexOf(spec.label)
                if (hint >= 0) {
                    drawLabel(canvas, DIGITS[hint], key.right - dp(7.5f), key.top + dp(8.5f), dp(10f),
                        if (pressed) ink else palette.graphite, face = hintFace)
                }
                val size = if (shift == Shift.OFF) 22f else 20f
                drawLabel(canvas, cased(spec.label), cx, if (hint >= 0) cy + dp(2.5f) else cy, sp(size), ink, key.width)
            }
            KeyKind.CHARACTER -> drawLabel(canvas, spec.label, cx, cy, sp(if (digit) 19f else 22f), ink, key.width)
            KeyKind.SPACE -> drawLabel(canvas, "English", cx, cy, sp(15f), if (pressed) ink else palette.graphite, key.width)
            KeyKind.SHIFT, KeyKind.BACKSPACE, KeyKind.EMOJI, KeyKind.ENTER -> drawIcon(canvas, key, ink)
            else -> drawLabel(canvas, spec.label, cx, cy, sp(15f), ink, key.width)
        }
    }

    private fun drawLabel(
        canvas: Canvas, label: String, cx: Float, cy: Float, size: Float, color: Int,
        maxWidth: Float = Float.MAX_VALUE, face: Typeface = letterFace,
    ) {
        text.textSize = minOf(size, dp(34f))
        text.typeface = face
        text.color = color
        val available = (maxWidth - dp(4f)).coerceAtLeast(1f)
        val measured = text.measureText(label)
        if (measured > available) text.textSize *= available / measured
        canvas.drawText(label, cx, cy - (text.ascent() + text.descent()) / 2f, text)
    }

    private fun drawIcon(canvas: Canvas, key: Key, color: Int) = canvas.withSave {
        val size = when (key.spec.kind) {
            KeyKind.SHIFT -> 23f
            KeyKind.ENTER -> 24f
            else -> 22f
        }
        val scale = dp(size) / 24f
        translate(key.centerX, key.centerY)
        scale(scale, scale)
        translate(-12f, -12f)
        stroke.color = color
        path.rewind()
        when (key.spec.kind) {
            KeyKind.SHIFT -> {
                val shoulder = if (shift == Shift.LOCKED) 11f else 12f
                val base = if (shift == Shift.LOCKED) 17f else 20f
                path.moveTo(3f, shoulder)
                path.lineTo(12f, shoulder - 9f)
                path.lineTo(21f, shoulder)
                path.lineTo(16f, shoulder)
                path.lineTo(16f, base)
                path.lineTo(8f, base)
                path.lineTo(8f, shoulder)
                path.close()
                if (shift != Shift.OFF) {
                    fill.color = color
                    drawPath(path, fill)
                }
                if (shift == Shift.LOCKED) drawLine(8f, 21f, 16f, 21f, stroke)
            }
            KeyKind.BACKSPACE -> {
                path.moveTo(2f, 12f)
                path.lineTo(8f, 4f)
                path.lineTo(21f, 4f)
                path.lineTo(21f, 20f)
                path.lineTo(8f, 20f)
                path.close()
                drawLine(11f, 9f, 17f, 15f, stroke)
                drawLine(17f, 9f, 11f, 15f, stroke)
            }
            KeyKind.EMOJI -> {
                drawCircle(12f, 12f, 10f, stroke)
                path.moveTo(8f, 14f)
                path.quadTo(12f, 19f, 16f, 14f)
                drawLine(9f, 9f, 9f, 10f, stroke)
                drawLine(15f, 9f, 15f, 10f, stroke)
            }
            KeyKind.ENTER -> drawEnter(canvas)
            else -> Unit
        }
        drawPath(path, stroke)
    }

    private fun drawEnter(canvas: Canvas) {
        when (enterLabel) {
            "search" -> {
                canvas.drawCircle(10f, 10f, 7f, stroke)
                canvas.drawLine(15f, 15f, 21f, 21f, stroke)
            }
            "done" -> {
                path.moveTo(4f, 12f)
                path.lineTo(10f, 18f)
                path.lineTo(20f, 6f)
            }
            "send" -> {
                path.moveTo(3f, 4f)
                path.lineTo(21f, 12f)
                path.lineTo(3f, 20f)
                path.lineTo(6f, 12f)
                path.close()
                canvas.drawLine(6f, 12f, 21f, 12f, stroke)
            }
            "go", "next", "back" -> {
                if (enterLabel == "back") canvas.scale(-1f, 1f, 12f, 12f)
                canvas.drawLine(4f, 12f, 18f, 12f, stroke)
                path.moveTo(12f, 6f)
                path.lineTo(18f, 12f)
                path.lineTo(12f, 18f)
                if (enterLabel != "go") canvas.drawLine(21f, 5f, 21f, 19f, stroke)
            }
            else -> {
                path.moveTo(21f, 5f)
                path.lineTo(21f, 14f)
                path.lineTo(4f, 14f)
                path.moveTo(9f, 9f)
                path.lineTo(4f, 14f)
                path.lineTo(9f, 19f)
            }
        }
    }

    // The IME window ends just above the strip. Leave room for the top corners
    // when a first-row key has less space than a full-height bubble needs.
    private fun popupTop(bottom: Float, heightDp: Float) =
        maxOf(bottom - dp(heightDp), -dp(STRIP_HEIGHT_DP - 3f))

    private fun drawPreview(canvas: Canvas, key: Key) {
        val w = minOf(dp(56f), width.toFloat())
        val left = (key.centerX - w / 2).coerceIn(0f, width - w)
        val bottom = key.top - dp(8f)
        rect.set(left, popupTop(bottom, 66f), left + w, bottom)
        bubble.color = palette.accent
        canvas.drawRoundRect(rect, dp(14f), dp(14f), bubble)
        val label = if (key.spec.kind == KeyKind.LETTER) cased(key.spec.label) else key.spec.label
        drawLabel(canvas, label, rect.centerX(), rect.centerY(), sp(34f), palette.onAccent, w)
    }

    private fun drawAccents(canvas: Canvas, p: Pointer) {
        val bottom = p.key.top - dp(9f)
        val r = RectF(p.cells.left, popupTop(bottom, 64f), p.cells.right, bottom)
        bubble.color = palette.key
        canvas.drawRoundRect(r, dp(16f), dp(16f), bubble)
        r.inset(dp(7f), dp(7f))
        val cell = p.cells.cellWidth
        p.key.spec.longPress.forEachIndexed { i, accent ->
            val cx = p.cells.center(i)
            var color = palette.ink
            if (i == p.accentIndex) {
                fill.color = palette.accent
                rect.set(cx - cell / 2, r.top, cx + cell / 2, r.bottom)
                canvas.drawRoundRect(rect, dp(10f), dp(10f), fill)
                color = palette.onAccent
            }
            drawLabel(canvas, cased(accent), cx, r.centerY(), sp(25f), color, cell)
        }
    }

    private fun drawDiagnostics(canvas: Canvas, d: Diagnostics) {
        val board = keyboard ?: return
        outline.strokeWidth = dp(1f)
        outline.color = palette.accent
        outline.alpha = 150
        arrow.color = palette.danger
        for (k in d.keys) {
            canvas.drawRect(k.left, k.top, k.right, k.bottom, outline)
            if (hypot(k.learnedDx, k.learnedDy) < dp(0.5f)) continue
            val key = board.keys.firstOrNull { it.spec.code == k.code && it.spec.kind == KeyKind.LETTER } ?: continue
            val tx = key.centerX + k.learnedDx
            val ty = key.centerY + k.learnedDy
            canvas.drawLine(key.centerX, key.centerY, tx, ty, arrow)
            canvas.drawCircle(tx, ty, dp(2f), arrow)
        }
    }

    private companion object {
        const val LONG_PRESS_MS = 400L
        const val REPEAT_INTERVAL_MS = 50L
        val DIGITS = "1234567890".map(Char::toString)
        val PLAIN_KEYS = setOf(KeyKind.LETTER, KeyKind.CHARACTER, KeyKind.SPACE)
    }
}
