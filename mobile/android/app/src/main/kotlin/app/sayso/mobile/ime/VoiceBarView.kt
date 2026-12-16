package app.sayso.mobile.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import app.sayso.mobile.voice.VoiceController
import app.sayso.mobile.voice.VoiceState
import kotlin.math.sin

/** Replaces only the suggestion row; the keyboard underneath never moves. */
@SuppressLint("ViewConstructor")
class VoiceBarView(
    context: Context,
    private val voice: VoiceController,
    private val onCancel: () -> Unit,
    private val onStop: () -> Unit,
    private val onRetry: () -> Unit,
    private val onMode: () -> Unit = voice::switchMode,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val drawing = StripDrawing(context)
    private var layout = VoiceStrip.Layout(0f)
    var palette: KeyboardPalette
        get() = drawing.palette
        set(value) { drawing.palette = value; invalidate() }
    private var pressed = VoiceStripAction.NONE
    private val bars = FloatArray(21)
    private var session = -1
    private var lastSample = 0L
    private var head = 0

    private fun dp(value: Float) = (density * value).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(STRIP_HEIGHT_DP))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layout = VoiceStrip.Layout(w / density)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val target = if (event.y < 0 || event.y >= height) VoiceStripAction.NONE
            else layout.hit(event.x / density, voice.machine.state)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> pressed = target
            MotionEvent.ACTION_UP -> {
                if (target == pressed) when (target) {
                    VoiceStripAction.CANCEL -> onCancel()
                    VoiceStripAction.STOP -> onStop()
                    VoiceStripAction.RETRY -> onRetry()
                    VoiceStripAction.SWITCH_MODE -> onMode()
                    VoiceStripAction.NONE -> Unit
                }
                pressed = VoiceStripAction.NONE
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> pressed = VoiceStripAction.NONE
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) = with(drawing) {
        canvas.save()
        canvas.scale(density, density)
        canvas.box(layout.width / 2, STRIP_HEIGHT_DP / 2, layout.width, STRIP_HEIGHT_DP, palette.ground, 0f)
        canvas.box(layout.width / 2, 0.5f, layout.width, 1f, palette.rule, 0f)
        canvas.icon(StripIcon.CLOSE, 28f, 29f)
        val state = voice.machine.state
        val now = SystemClock.elapsedRealtime()
        val status = VoiceStrip.status(state, voice.styleLabel, now)
        when (state) {
            is VoiceState.Listening -> {
                canvas.modePill(voice.mode, layout.modeRight - VoiceStrip.MODE_DP / 2, VoiceStrip.MODE_DP,
                    pressed == VoiceStripAction.SWITCH_MODE)
                canvas.box(layout.stop, 29f, 44f, 44f, palette.danger)
                canvas.box(layout.stop, 29f, 16f, 16f, palette.onAccent, 4f)
                if (status is VoiceStripStatus.Message) {
                    canvas.label(status.text, 52f, 29f, layout.modeLeft - 58f, 14f, medium, align = Paint.Align.LEFT)
                } else if (status is VoiceStripStatus.Recording) {
                    canvas.label(status.elapsed, layout.modeLeft - 9f, 29f, 53f, 15f, mono, align = Paint.Align.RIGHT)
                    if (state.session != session) {
                        session = state.session
                        bars.fill(0f)
                    }
                    if (now - lastSample >= 40) {
                        bars[head] = voice.level.coerceIn(0f, 1f)
                        head = (head + 1) % bars.size
                        lastSample = now
                    }
                    val step = (layout.modeLeft - 115f) / bars.size
                    if (step > 0) for (i in bars.indices) {
                        canvas.box(56f + (i + 0.5f) * step, 29f, minOf(3f, step * 0.65f),
                            4f + bars[(head + i) % bars.size] * 28f, palette.accent)
                    }
                }
            }
            is VoiceState.Finishing -> {
                val end = layout.width - 8f - VoiceStrip.MODE_DP
                canvas.modePill(voice.mode, end + VoiceStrip.MODE_DP / 2, VoiceStrip.MODE_DP, false)
                val wave = if (end >= 240f) 62f else 0f
                val left = maxOf(52f, (end + 48f - wave - 113f) / 2)
                if (wave > 0) for (i in 0..9) {
                    val h = 17f + 12f * sin(now / 180.0 + i * 1.3).toFloat()
                    canvas.box(left + 2 + i * 5, 29f, 3f, h, palette.accent)
                }
                canvas.label((status as VoiceStripStatus.Message).text, left + wave, 29f,
                    end - left - wave - 4f, 17f, semibold, align = Paint.Align.LEFT)
            }
            is VoiceState.Failed -> {
                val space = layout.retry - 104f
                if (voice.cleanupFailed) {
                    val left = maxOf(52f, (48f + layout.width - 79f - 200f) / 2)
                    canvas.label(state.message, left, 19f, space, 16f, semibold, palette.danger, Paint.Align.LEFT)
                    canvas.label("Reconnect or keep the original.", left, 39f, space, 14f, regular, palette.ink, Paint.Align.LEFT)
                } else canvas.label(state.message, 60f, 29f, space, color = palette.danger, align = Paint.Align.LEFT)
                canvas.box(layout.retry, 29f, 71f, 40f, palette.accent)
                canvas.label("Retry", layout.retry, 29f, 64f, color = palette.onAccent)
            }
            VoiceState.Idle -> Unit
        }
        canvas.restore()
        if (voice.machine.active) postInvalidateOnAnimation()
    }
}
