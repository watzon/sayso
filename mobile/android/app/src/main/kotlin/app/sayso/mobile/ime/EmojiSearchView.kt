package app.sayso.mobile.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.sayso.mobile.R
import app.sayso.mobile.emoji.Emoji

/**
 * Emoji search, above the letter keys: a row of results and the query. The
 * IME sends the keys it types to [type] and [deleteChar] instead of the
 * editor while this is open.
 */
@SuppressLint("ViewConstructor")
class EmojiSearchView(
    context: Context,
    private val store: EmojiStore,
    private val onEmoji: (String) -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    var palette: KeyboardPalette = KeyboardPalette.LIGHT
        set(value) {
            field = value
            setBackgroundColor(value.ground)
            queryRow.palette = value
            empty.setTextColor(value.graphite)
            for (i in 0 until results.childCount) results.getChildAt(i).invalidate()
        }

    var query = ""
        private set

    private var found: List<Emoji> = emptyList()

    private val emojiPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).also {
        it.textAlign = Paint.Align.CENTER
        it.textSize = dp(27f)
    }
    private val adapter = Adapter()
    private val results = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        adapter = this@EmojiSearchView.adapter
        itemAnimator = null
        overScrollMode = OVER_SCROLL_NEVER
    }
    private val queryRow = EmojiInputStrip(context, onClose, ::deleteChar, onClear = ::clear)
    private val empty = TextView(context).apply {
        text = "No emoji"
        typeface = resources.getFont(R.font.instrumentsans_medium)
        gravity = Gravity.CENTER
        visibility = GONE
    }

    init {
        orientation = VERTICAL
        setPadding(0, 0, 0, dp(7f).toInt())
        addView(queryRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(59f).toInt()))
        results.setPadding(dp(12f).toInt(), 0, dp(12f).toInt(), 0)
        addView(results, LayoutParams(LayoutParams.MATCH_PARENT, dp(44f).toInt()))
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, dp(44f).toInt()))
    }

    fun open() {
        query = ""
        update()
    }

    fun type(text: String) {
        query += text.lowercase()
        update()
    }

    fun deleteChar() {
        if (query.isEmpty()) return
        query = query.dropLast(Character.charCount(query.codePointBefore(query.length)))
        update()
    }

    fun clear() {
        query = ""
        update()
    }

    private fun update() {
        val q = query
        store.catalog { catalog ->
            if (q != query) return@catalog
            found = if (q.isBlank()) store.recents.items.mapNotNull(catalog::find).distinct() else catalog.search(q)
            @SuppressLint("NotifyDataSetChanged")
            adapter.notifyDataSetChanged()
            val noMatches = q.isNotBlank() && found.isEmpty()
            empty.visibility = if (noMatches) VISIBLE else GONE
            results.visibility = if (noMatches) GONE else VISIBLE
            results.scrollToPosition(0)
        }
        queryRow.showQuery(q)
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = found.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = Result()
            view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) =
            (holder.itemView as Result).bind(found[position])
    }

    private inner class Result : View(context) {
        private var form = ""

        init {
            setOnClickListener {
                if (form.isNotEmpty()) {
                    store.used(form)
                    onEmoji(form)
                }
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val available = results.measuredWidth - results.paddingLeft - results.paddingRight
            val columns = emojiColumns(results.measuredWidth, density)
            setMeasuredDimension(available.coerceAtLeast(0) / columns, MeasureSpec.getSize(heightMeasureSpec))
        }

        fun bind(e: Emoji) {
            form = store.tones.preferred(e)
            contentDescription = e.name
            invalidate()
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            if (isPressed) {
                emojiPaint.color = palette.pressedKey
                canvas.drawRoundRect(dp(2f), dp(2f), width - dp(2f), height - dp(2f), dp(8f), dp(8f), emojiPaint)
            }
            emojiPaint.color = palette.ink
            canvas.drawText(form, width / 2f, height / 2f - (emojiPaint.ascent() + emojiPaint.descent()) / 2f, emojiPaint)
        }
    }
}
