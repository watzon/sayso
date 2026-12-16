package app.sayso.mobile.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import app.sayso.mobile.engine.DictationMode
import app.sayso.mobile.engine.Suggestion

const val STRIP_HEIGHT_DP = 56f

@SuppressLint("ViewConstructor")
class SuggestionStripView(
    context: Context,
    private val onEmoji: (String) -> Unit,
    private val onPick: (Int) -> Unit,
    private val onRevert: () -> Unit,
    private val onMic: () -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val drawing = StripDrawing(context)
    private var layout = SuggestionStrip(0f)
    var palette: KeyboardPalette
        get() = drawing.palette
        set(value) { drawing.palette = value; invalidate() }
    var mode = DictationMode.STANDARD
        set(value) { field = value; invalidate() }
    internal var onTool: (StripAction) -> Unit = {}
    private var tools = false
    private var inserted = false
    private var emoji: String? = null
    private var suggestions: List<Suggestion> = emptyList()
    private var indices = emptyList<Int>()
    private var revertWord: String? = null
    private var pressed = StripAction.NONE

    fun closeTools() {
        tools = false
        pressed = StripAction.NONE
        invalidate()
    }

    fun show(suggestions: List<Suggestion>, revertWord: String?, inserted: Boolean = false, emoji: String? = null) {
        this.emoji = emoji
        this.suggestions = suggestions.take(3)
        this.revertWord = revertWord
        this.inserted = inserted
        indices = SuggestionStrip.indices(this.suggestions, revertWord != null, emoji != null)
        if (inserted) closeTools()
        invalidate()
    }

    private fun dp(value: Float) = (density * value).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(STRIP_HEIGHT_DP))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layout = SuggestionStrip(w / density)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val hit = if (event.y < 0 || event.y >= height) StripAction.NONE
            else layout.hit(event.x / density, tools, inserted, revertWord != null)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> pressed = hit
            MotionEvent.ACTION_UP -> {
                if (pressed == hit) when (hit) {
                    StripAction.NONE -> Unit
                    StripAction.TOOLS -> tools = !tools
                    StripAction.MIC -> { closeTools(); onMic() }
                    StripAction.REVERT -> onRevert()
                    StripAction.LEFT, StripAction.CENTER, StripAction.RIGHT -> {
                        val index = indices.getOrNull(hit.ordinal - StripAction.LEFT.ordinal) ?: -1
                        if (index == SuggestionStrip.EMOJI_SLOT) emoji?.let(onEmoji)
                        else if (index >= 0) onPick(index)
                    }
                    else -> onTool(hit)
                }
                pressed = StripAction.NONE
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> pressed = StripAction.NONE
        }
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) = with(drawing) {
        canvas.save()
        canvas.scale(density, density)
        canvas.box(layout.width / 2, STRIP_HEIGHT_DP / 2, layout.width, STRIP_HEIGHT_DP, palette.ground, 0f)
        canvas.box(layout.width / 2, 0.5f, layout.width, 1f, palette.rule, 0f)
        if (inserted) {
            canvas.icon(StripIcon.CHECK, 19f, 29f, color = palette.accent)
            canvas.label("Text inserted", 38f, 29f, layout.undoCenter - 90f, 16f, medium, align = Paint.Align.LEFT)
            val x = layout.undoCenter
            canvas.box(x, 29f, 96f, 40f, palette.accent)
            canvas.icon(StripIcon.UNDO, x - 22f, 29f, 19f, palette.onAccent)
            canvas.label("Undo", x + 12f, 29f, 54f, color = palette.onAccent)
        } else {
            canvas.icon(if (tools) StripIcon.CLOSE else StripIcon.GRID, 28f, 29f)
            if (tools) {
                canvas.modePill(mode, 48f + layout.modeWidth / 2, layout.modeWidth, pressed == StripAction.SELECT)
                canvas.icon(StripIcon.EMOJI, layout.micLeft - layout.toolWidth * 2.5f, 29f)
                canvas.icon(StripIcon.DICTIONARY, layout.micLeft - layout.toolWidth * 1.5f, 29f)
                canvas.icon(StripIcon.KEYBOARD, layout.micLeft - layout.toolWidth / 2, 29f)
            } else {
                for (slot in indices.indices) {
                    val x = 48f + (slot + 0.5f) * layout.slotWidth
                    val w = layout.slotWidth - 4f
                    val word = suggestions.getOrNull(indices[slot])
                    if (slot == 0 && revertWord != null) {
                        canvas.box(x, 29f, w, 36f, palette.accentWash, 10f)
                        canvas.icon(StripIcon.UNDO, x - w / 2 + 13f, 29f, 17f)
                        canvas.label(revertWord.orEmpty(), x + 10f, 29f, w - 30f)
                    } else if (indices[slot] == SuggestionStrip.EMOJI_SLOT) {
                        if (pressed == StripAction.RIGHT) canvas.box(x, 29f, w, 36f, palette.pressedKey, 10f)
                        canvas.label(emoji.orEmpty(), x, 29f, w - 6f, 25f)
                    } else if (word != null) {
                        if (pressed.ordinal == StripAction.LEFT.ordinal + slot) {
                            canvas.box(x, 29f, w, 36f, palette.pressedKey, 10f)
                        } else if (slot == 1) canvas.box(x, 29f, w, 36f, palette.key, 10f)
                        canvas.label(word.text, x, 29f, w - 6f, 16f, if (slot == 1) semibold else medium,
                            if (slot == 1) palette.accent else palette.ink)
                    }
                }
            }
        }
        canvas.box(layout.micLeft + 38f, 29f, 76f, 44f, palette.accent)
        canvas.icon(StripIcon.MIC, layout.micLeft + 21f, 29f, 23f, palette.onAccent)
        canvas.box(layout.split, 29f, 1f, 26f, palette.onAccent, 0f)
        canvas.icon(StripIcon.CHEVRON, layout.split + 15f, 29f, 15f, palette.onAccent)
        canvas.restore()
    }
}
