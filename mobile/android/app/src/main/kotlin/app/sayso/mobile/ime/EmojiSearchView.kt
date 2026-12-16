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
import app.sayso.mobile.emoji.EmojiCategory

@SuppressLint("ViewConstructor")
internal class EmojiSearchView(
    context: Context,
    private val store: EmojiStore,
    private val search: EmojiSearch,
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
    private val queryRow = EmojiInputStrip(context, { search.close(true) }, search::deleteChar, onClear = search::clear)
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

    fun showQuery(q: String) {
        store.catalog { catalog ->
            if (q != search.query) return@catalog
            found = if (q.isBlank()) {
                store.recents.items.mapNotNull(catalog::find).distinct().ifEmpty {
                    catalog.categories[EmojiCategory.SMILEYS].orEmpty()
                }
            } else catalog.search(q)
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
                    search.pick(form)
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
            if (isPressed || isFocused) {
                emojiPaint.color = palette.pressedKey
                canvas.drawRoundRect(dp(2f), dp(2f), width - dp(2f), height - dp(2f), dp(8f), dp(8f), emojiPaint)
            }
            emojiPaint.color = palette.ink
            canvas.drawText(form, width / 2f, height / 2f - (emojiPaint.ascent() + emojiPaint.descent()) / 2f, emojiPaint)
        }
    }
}
