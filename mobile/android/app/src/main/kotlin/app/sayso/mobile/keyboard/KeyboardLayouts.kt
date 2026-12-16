package app.sayso.mobile.keyboard

import app.sayso.mobile.engine.EngineKey
import app.sayso.mobile.engine.EngineLayout
import kotlin.math.hypot

enum class KeyKind { LETTER, CHARACTER, SHIFT, BACKSPACE, SYMBOLS, SYMBOLS_MORE, LETTERS, EMOJI, SPACE, ENTER }

enum class KeyboardMode { LETTERS, SYMBOLS, SYMBOLS_MORE }

object KeyCodes {
    const val SHIFT = -1
    const val SYMBOLS = -2
    const val LETTERS = -3
    const val SYMBOLS_MORE = -4
    const val BACKSPACE = -5
    const val EMOJI = -6
    const val ENTER = '\n'.code
    const val SPACE = ' '.code
}

/** A key before layout. [width] is in key units; a letter key is 1. */
data class KeySpec(
    val code: Int,
    val label: String,
    val kind: KeyKind,
    val width: Float = 1f,
    val longPress: List<String> = emptyList(),
)

/** A key laid out in keyboard view pixels. The rectangle is the drawn key, without the gap around it. */
data class Key(val spec: KeySpec, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

class Keyboard(val mode: KeyboardMode, val width: Float, val height: Float, val keys: List<Key>, private val gapX: Float, private val gapY: Float) {
    /** The key whose cell (key plus half the gap on each side) holds the point, else the nearest key. */
    fun keyAt(x: Float, y: Float): Key? =
        keys.firstOrNull { x >= it.left - gapX / 2 && x < it.right + gapX / 2 && y >= it.top - gapY / 2 && y < it.bottom + gapY / 2 }
            ?: keys.minByOrNull { hypot(x - it.centerX, y - it.centerY) }

    /** The letter keys, which are the only keys the engine resolves touches to. */
    fun engineLayout(): EngineLayout = EngineLayout(
        width,
        height,
        keys.filter { it.spec.kind == KeyKind.LETTER }.map { EngineKey(it.spec.code, it.spec.label, it.left, it.top, it.right, it.bottom) },
    )
}

internal class AccentCells(key: Key, boardWidth: Float, density: Float) {
    private val count = key.spec.longPress.size
    private val inset = 7f * density
    val cellWidth = minOf(39f * density, (boardWidth - 2 * inset) / count)
    private val width = 2 * inset + count * cellWidth
    // The first alternative follows the base letter; punctuation has no base cell.
    private val anchor = if (key.spec.kind == KeyKind.LETTER) 1.5f else 0.5f
    val left = (key.centerX - inset - anchor * cellWidth).coerceIn(0f, (boardWidth - width).coerceAtLeast(0f))
    val right = left + width

    fun center(index: Int) = left + inset + (index + 0.5f) * cellWidth
    fun indexAt(x: Float) = ((x - left - inset) / cellWidth).toInt().coerceIn(0, count - 1)
}

object KeyboardLayouts {
    private val ACCENTS = mapOf(
        'a' to "àáâäæãåā", 'c' to "çćč", 'e' to "éèêëēėę", 'i' to "ìíîïī", 'l' to "ł", 'n' to "ñń",
        'o' to "òóôöõøœō", 's' to "ßśš", 'u' to "ùúûüū", 'y' to "ýÿ", 'z' to "žźż",
    )

    internal fun pitch(keyHeightDp: Int) = keyHeightDp + 8

    // Cell widths include the gutter. Keep the action row centered as the viewport scales.
    private val actionCells = intArrayOf(62, 37, 44, 151, 37, 58)

    internal fun buildForView(mode: KeyboardMode, width: Float, density: Float, numberRowEnabled: Boolean, keyHeightDp: Int = 48): Keyboard {
        val rows = rows(mode, numberRowEnabled)
        return layout(mode, rows, width, rows.size * pitch(keyHeightDp) * density, 5f * density, 8f * density, actionCells)
    }

    fun rows(mode: KeyboardMode, numberRowEnabled: Boolean = false): List<List<KeySpec>> = when (mode) {
        KeyboardMode.LETTERS -> listOfNotNull(
            if (numberRowEnabled) chars("1234567890") else null,
            letters("qwertyuiop"),
            letters("asdfghjkl"),
            listOf(KeySpec(KeyCodes.SHIFT, "shift", KeyKind.SHIFT, 1.5f)) + letters("zxcvbnm") + backspace(),
            bottomRow(KeySpec(KeyCodes.SYMBOLS, "?123", KeyKind.SYMBOLS, 1.5f)),
        )
        KeyboardMode.SYMBOLS -> listOf(
            chars("1234567890"),
            chars("@#\$_&-+()/"),
            listOf(KeySpec(KeyCodes.SYMBOLS_MORE, "=\\<", KeyKind.SYMBOLS_MORE, 1.5f)) + chars("*\"':;!?") + backspace(),
            bottomRow(KeySpec(KeyCodes.LETTERS, "ABC", KeyKind.LETTERS, 1.5f)),
        )
        KeyboardMode.SYMBOLS_MORE -> listOf(
            chars("~`|•√π÷×¶∆"),
            chars("£€¥^°={}\\%"),
            listOf(KeySpec(KeyCodes.SYMBOLS, "?123", KeyKind.SYMBOLS, 1.5f)) + chars("©®™✓[]<") + backspace(),
            bottomRow(KeySpec(KeyCodes.LETTERS, "ABC", KeyKind.LETTERS, 1.5f)),
        )
    }

    /**
     * Lays out [mode] in a [width] x [height] area. Every row is scaled by the
     * widest row; shorter rows are centered.
     */
    fun build(mode: KeyboardMode, width: Float, height: Float, gapX: Float, gapY: Float, numberRowEnabled: Boolean = false): Keyboard {
        return layout(mode, rows(mode, numberRowEnabled), width, height, gapX, gapY, null)
    }

    private fun layout(
        mode: KeyboardMode, rows: List<List<KeySpec>>, width: Float, height: Float,
        gapX: Float, gapY: Float, actions: IntArray?,
    ): Keyboard {
        val units = rows.maxOf { row -> row.sumOf { it.width.toDouble() } }.toFloat()
        val unitWidth = width / units
        val rowHeight = height / rows.size
        val keys = ArrayList<Key>()
        rows.forEachIndexed { r, row ->
            fun cellWidth(index: Int): Float = when {
                actions == null -> row[index].width * unitWidth
                r == rows.lastIndex -> actions[index] * (width / 390f)
                row[index].width == 1.5f -> 58 * (width / 390f)
                else -> unitWidth
            }
            val rowWidth = row.indices.sumOf { cellWidth(it).toDouble() }.toFloat()
            var x = (width - rowWidth) / 2f
            val top = r * rowHeight
            for ((index, spec) in row.withIndex()) {
                val w = cellWidth(index)
                keys += Key(spec, x + gapX / 2, top + gapY / 2, x + w - gapX / 2, top + rowHeight - gapY / 2)
                x += w
            }
        }
        return Keyboard(mode, width, height, keys, gapX, gapY)
    }

    private fun letters(chars: String) = chars.map { c ->
        KeySpec(c.code, c.toString(), KeyKind.LETTER, longPress = ACCENTS[c]?.let { (c + it).map(Char::toString) }.orEmpty())
    }

    private fun chars(chars: String) = chars.map { c -> KeySpec(c.code, c.toString(), KeyKind.CHARACTER) }

    private fun backspace() = listOf(KeySpec(KeyCodes.BACKSPACE, "delete", KeyKind.BACKSPACE, 1.5f))

    private fun bottomRow(modeKey: KeySpec) = listOf(
        modeKey,
        KeySpec(','.code, ",", KeyKind.CHARACTER),
        KeySpec(KeyCodes.EMOJI, "emoji", KeyKind.EMOJI),
        KeySpec(KeyCodes.SPACE, "space", KeyKind.SPACE, 4f),
        KeySpec('.'.code, ".", KeyKind.CHARACTER, longPress = listOf("?", "!", "'", "\"", "-", ":", ";")),
        KeySpec(KeyCodes.ENTER, "enter", KeyKind.ENTER, 1.5f),
    )
}
