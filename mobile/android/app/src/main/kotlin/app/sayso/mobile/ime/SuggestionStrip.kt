package app.sayso.mobile.ime

import app.sayso.mobile.engine.Suggestion

internal enum class StripAction { NONE, TOOLS, MIC, MODE, SELECT, EMOJI, DICTIONARY, KEYBOARD, REVERT, LEFT, CENTER, RIGHT }

internal class SuggestionStrip(val width: Float) {
    val micLeft = width - 84f
    val split = micLeft + 39f
    val slotWidth = (micLeft - 48f) / 3
    val modeWidth = minOf(107f, (micLeft - 48f) * 0.43f)
    val toolWidth = (micLeft - 48f - modeWidth) / 3
    val undoCenter = (136f + micLeft) / 2

    fun hit(x: Float, tools: Boolean, inserted: Boolean, revert: Boolean): StripAction = when {
        x < 0 || x >= width -> StripAction.NONE
        x >= split -> StripAction.MODE
        x >= micLeft -> StripAction.MIC
        inserted -> if (kotlin.math.abs(x - undoCenter) <= 48f) StripAction.REVERT else StripAction.NONE
        x < 48f -> StripAction.TOOLS
        tools -> when {
            x < 48f + modeWidth -> StripAction.SELECT
            x < micLeft - 2 * toolWidth -> StripAction.EMOJI
            x < micLeft - toolWidth -> StripAction.DICTIONARY
            else -> StripAction.KEYBOARD
        }
        x < 48f + slotWidth -> if (revert) StripAction.REVERT else StripAction.LEFT
        x < 48f + 2 * slotWidth -> StripAction.CENTER
        else -> StripAction.RIGHT
    }

    companion object {
        const val EMOJI_SLOT = -2

        /** Keep engine indices intact when centering the preferred completion. */
        fun indices(words: List<Suggestion>, revert: Boolean, emoji: Boolean = false): List<Int> {
            if (words.isEmpty()) return listOf(-1, -1, if (emoji) EMOJI_SLOT else -1)
            val best = words.indexOfFirst { it.isAutoCommit }.coerceAtLeast(0)
            val others = words.indices.filter { it != best }
            val right = if (emoji) EMOJI_SLOT else others.getOrNull(if (revert) 0 else 1) ?: -1
            return listOf(if (revert) -1 else others.getOrNull(0) ?: -1, best, right)
        }
    }
}
