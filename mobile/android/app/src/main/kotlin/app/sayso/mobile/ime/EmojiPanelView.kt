package app.sayso.mobile.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.sayso.mobile.R
import app.sayso.mobile.emoji.Emoji
import app.sayso.mobile.emoji.EmojiCategory
import app.sayso.mobile.emoji.EmojiGrid
import app.sayso.mobile.emoji.EmojiGridItem

/**
 * The emoji keyboard: category tabs, a recycled grid of every emoji the font
 * can draw (recent ones first), and a bar with keyboard, search, and delete. Hold
 * an emoji with skin tones to pick one; the grid then shows that tone.
 */
@SuppressLint("ViewConstructor")
class EmojiPanelView(
    context: Context,
    private val store: EmojiStore,
    private val onEmoji: (String) -> Unit,
    private val onBackspace: () -> Unit,
    private val onLetters: () -> Unit,
    private val onSearch: () -> Unit,
) : FrameLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    var palette: KeyboardPalette = KeyboardPalette.LIGHT
        set(value) {
            field = value
            setBackgroundColor(value.ground)
            tabs.update()
            bar.palette = value
            picker.invalidate()
            for (i in 0 until recycler.childCount) recycler.getChildAt(i).invalidate()
        }

    private var grid = EmojiGrid(emptyList(), emptyMap())
    private var active = EmojiCategory.SMILEYS

    private val emojiPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).also {
        it.textAlign = Paint.Align.CENTER
        it.textSize = dp(27f)
    }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).also {
        it.textSize = dp(15f) * resources.configuration.fontScale
        it.typeface = resources.getFont(R.font.instrumentsans_semibold)
    }

    private val tabs = Tabs()
    private val bar = EmojiInputStrip(context, onLetters, onBackspace, onSearch)
    private val picker = TonePicker()
    private val layoutManager = GridLayoutManager(context, 8)
    private val adapter = Adapter()
    private val recycler = RecyclerView(context).apply {
        layoutManager = this@EmojiPanelView.layoutManager
        adapter = this@EmojiPanelView.adapter
        setHasFixedSize(true)
        itemAnimator = null
        setItemViewCacheSize(24)
        recycledViewPool.setMaxRecycledViews(TYPE_CELL, 96)
        overScrollMode = OVER_SCROLL_NEVER
        clipToPadding = false
        setPadding(dp(12f).toInt(), 0, dp(12f).toInt(), 0)
    }

    init {
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) =
                if (grid.items.getOrNull(position) is EmojiGridItem.Header) layoutManager.spanCount else 1
        }
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                val first = layoutManager.findFirstVisibleItemPosition()
                // At the very end the last category may be too short to reach the top.
                val position = if (!view.canScrollVertically(1)) grid.items.size - 1 else first
                grid.categoryAt(position)?.let { if (it != active) setActive(it) }
            }
        })
        recycler.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                val columns = emojiColumns(right - left, density)
                if (columns != layoutManager.spanCount) recycler.post { layoutManager.spanCount = columns }
            }
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(59f).toInt()))
            addView(tabs, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(51f).toInt()))
            addView(recycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        addView(column, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(picker, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        picker.visibility = GONE
    }

    /** Builds the grid again, with the latest recents, each time the panel opens. */
    fun open() {
        picker.visibility = GONE
        store.catalog { c ->
            grid = EmojiGrid.build(c, store.recents.items, store.tones)
            @SuppressLint("NotifyDataSetChanged")
            adapter.notifyDataSetChanged()
            layoutManager.scrollToPositionWithOffset(0, 0)
            setActive(grid.starts.keys.firstOrNull() ?: EmojiCategory.SMILEYS)
        }
    }

    private fun setActive(category: EmojiCategory) {
        active = category
        tabs.update()
    }

    private fun jumpTo(category: EmojiCategory) {
        val start = grid.starts[category] ?: return
        recycler.stopScroll()
        layoutManager.scrollToPositionWithOffset(start, 0)
        setActive(category)
    }

    private fun pick(cell: EmojiGridItem.Cell) {
        store.used(cell.form)
        onEmoji(cell.form)
    }

    private fun showTones(cell: EmojiCell, item: EmojiGridItem.Cell) {
        val where = IntArray(2)
        val mine = IntArray(2)
        cell.getLocationInWindow(where)
        getLocationInWindow(mine)
        picker.show(item.emoji, where[0] - mine[0] + cell.width / 2f, (where[1] - mine[1]).toFloat(), cell.height.toFloat())
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = grid.items.size

        override fun getItemViewType(position: Int) =
            if (grid.items[position] is EmojiGridItem.Header) TYPE_HEADER else TYPE_CELL

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = if (viewType == TYPE_HEADER) Header() else EmojiCell()
            val height = if (viewType == TYPE_HEADER) dp(27f) else dp(48f)
            view.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height.toInt())
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = grid.items[position]) {
                is EmojiGridItem.Header -> (holder.itemView as Header).bind(item.category)
                is EmojiGridItem.Cell -> (holder.itemView as EmojiCell).bind(item)
            }
        }
    }

    private inner class Header : View(context) {
        private var title = ""

        fun bind(category: EmojiCategory) {
            title = if (category == EmojiCategory.RECENT) "Recently used" else category.title
            contentDescription = title
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            labelPaint.color = palette.ink
            val baseline = dp(12f) - (labelPaint.ascent() + labelPaint.descent()) / 2f
            canvas.drawText(title, dp(8f), baseline, labelPaint)
        }
    }

    private inner class EmojiCell : View(context) {
        private var item: EmojiGridItem.Cell? = null
        private val mark = Path()

        init {
            setOnClickListener { item?.let(::pick) }
            setOnLongClickListener {
                val i = item ?: return@setOnLongClickListener false
                if (!i.emoji.hasTones) return@setOnLongClickListener false
                showTones(this, i)
                true
            }
        }

        fun bind(cell: EmojiGridItem.Cell) {
            item = cell
            contentDescription = cell.emoji.name
            invalidate()
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val cell = item ?: return
            if (isPressed) {
                emojiPaint.color = palette.pressedKey
                canvas.drawRoundRect(dp(2f), dp(2f), width - dp(2f), height - dp(2f), dp(8f), dp(8f), emojiPaint)
            }
            emojiPaint.color = palette.ink
            val baseline = height / 2f - (emojiPaint.ascent() + emojiPaint.descent()) / 2f
            canvas.drawText(cell.form, width / 2f, baseline, emojiPaint)
            if (cell.emoji.hasTones) {
                // A small corner mark: hold for skin tones.
                mark.reset()
                mark.moveTo(width - dp(5f), height - dp(9f))
                mark.lineTo(width - dp(5f), height - dp(5f))
                mark.lineTo(width - dp(9f), height - dp(5f))
                mark.close()
                labelPaint.color = palette.graphite
                canvas.drawPath(mark, labelPaint)
            }
        }
    }

    private inner class Tabs : LinearLayout(context) {
        private val icons = linkedMapOf(
            EmojiCategory.RECENT to "M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 6v6l4 2",
            EmojiCategory.SMILEYS to "M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M8 14q4 5 8 0M9 9v1M15 9v1",
            EmojiCategory.ANIMALS to "M4 19C1 4 14 8 21 3Q23 23 5 19M3 22l12-12",
            EmojiCategory.FOOD to "M3 3v7q4 4 8 0V3M7 3v18M20 3q-6 4-5 12h5M20 3v18",
            EmojiCategory.ACTIVITIES to "M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M2 12h20M12 2v20M5 5q7 7 0 14M19 5q-7 7 0 14",
            EmojiCategory.TRAVEL to "M3 17V11l3-7h12l3 7v6zM3 11h18M6 14h1M17 14h1M5 17v3M19 17v3",
            EmojiCategory.OBJECTS to "M9 17C9 14 5 14 5 9a7 7 0 1 1 14 0c0 5-4 5-4 8zM10 21h4",
            EmojiCategory.SYMBOLS to "M12 21L4 13C-3 5 7 0 12 7C17 0 27 5 20 13z",
            EmojiCategory.FLAGS to "M5 22V4q4-3 8 0t7 0v10q-3 3-7 0t-8 0",
        ).mapValues { (category, path) ->
            EmojiIcon(context, category.title, path, 21).apply {
                setOnClickListener { jumpTo(category) }
                if (category == EmojiCategory.SMILEYS) {
                    tooltipText = EmojiCategory.PEOPLE.title
                    setOnLongClickListener {
                        jumpTo(EmojiCategory.PEOPLE)
                        true
                    }
                }
                addView(this, LinearLayout.LayoutParams(0, dp(42f).toInt(), 1f))
            }
        }

        init {
            setPadding(dp(8f).toInt(), dp(1f).toInt(), dp(8f).toInt(), 0)
        }

        fun update() {
            val selected = if (active == EmojiCategory.PEOPLE) EmojiCategory.SMILEYS else active
            for ((category, icon) in icons) {
                icon.palette = this@EmojiPanelView.palette
                icon.isSelected = category == selected
                icon.isEnabled = category in grid.starts
                icon.alpha = if (icon.isEnabled) 1f else 0.35f
            }
        }
    }

    /** The skin tones of one emoji in a row above it (below it on the top row). Tap one, or outside to close. */
    private inner class TonePicker : View(context) {
        private var emoji: Emoji? = null
        private val card = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private lateinit var sheet: EmojiToneLayout

        fun show(e: Emoji, cx: Float, cellTop: Float, cellHeight: Float) {
            emoji = e
            // This view is GONE until now, so its own width is 0: place it within the panel's.
            sheet = EmojiToneLayout(this@EmojiPanelView.width.toFloat(), cx, e.forms.size, density)
            val h = dp(56f)
            val top = if (cellTop >= h) cellTop - h else cellTop + cellHeight
            card.set(sheet.left, top, sheet.right, top + h)
            visibility = VISIBLE
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val e = emoji ?: return
            paint.color = palette.key
            paint.setShadowLayer(dp(12f), 0f, dp(3f), 0x33000000)
            canvas.drawRoundRect(card, dp(16f), dp(16f), paint)
            paint.clearShadowLayer()
            val chosen = store.tones.preferred(e)
            val baseline = card.centerY() - (emojiPaint.ascent() + emojiPaint.descent()) / 2f
            e.forms.forEachIndexed { i, form ->
                val cx = sheet.center(i)
                if (form == chosen) {
                    val half = sheet.option / 2 - dp(1f)
                    val top = card.top + dp(7f)
                    val bottom = card.bottom - dp(7f)
                    paint.color = palette.accentWash
                    canvas.drawRoundRect(cx - half, top, cx + half, bottom, dp(9f), dp(9f), paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(2f)
                    paint.color = palette.accent
                    canvas.drawRoundRect(cx - half, top, cx + half, bottom, dp(9f), dp(9f), paint)
                    paint.style = Paint.Style.FILL
                }
                emojiPaint.color = palette.ink
                canvas.drawText(form, cx, baseline, emojiPaint)
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked != MotionEvent.ACTION_UP) return true
            val e = emoji
            if (e != null && card.contains(event.x, event.y)) {
                val i = sheet.indexAt(event.x)
                val form = e.forms[i]
                store.chooseTone(e, form)
                store.used(form)
                onEmoji(form)
                refreshCellsOf(e)
            }
            visibility = GONE
            return true
        }
    }

    /** Shows the chosen tone in the emoji's own category; the recent row keeps what was typed. */
    private fun refreshCellsOf(e: Emoji) {
        val items = grid.items.toMutableList()
        val changed = items.indices.filter { i ->
            val item = items[i]
            item is EmojiGridItem.Cell && item.emoji == e && grid.categoryAt(i) != EmojiCategory.RECENT
        }
        for (i in changed) items[i] = (items[i] as EmojiGridItem.Cell).copy(form = store.tones.preferred(e))
        grid = EmojiGrid(items, grid.starts)
        changed.forEach(adapter::notifyItemChanged)
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_CELL = 1
    }
}

/** The left edge of the tone picker: centered on the emoji, kept inside the panel when it fits. */
internal fun tonePickerLeft(anchorX: Float, pickerWidth: Float, panelWidth: Float, margin: Float): Float {
    val max = panelWidth - pickerWidth - margin
    return if (max < margin) maxOf(0f, (panelWidth - pickerWidth) / 2) else (anchorX - pickerWidth / 2).coerceIn(margin, max)
}
