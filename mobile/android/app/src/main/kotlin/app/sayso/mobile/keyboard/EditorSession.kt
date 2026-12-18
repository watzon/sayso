package app.sayso.mobile.keyboard

import android.text.InputType
import android.text.TextUtils
import app.sayso.mobile.engine.CommitAction
import app.sayso.mobile.engine.TypingEngine
import app.sayso.mobile.engine.isWordChar

/** The few editor operations the keyboard uses. The IME backs it with an InputConnection. */
interface TextEditor {
    fun textBeforeCursor(length: Int): String
    fun deleteBefore(length: Int)
    fun insert(text: String)
    fun batch(block: () -> Unit)
}

/**
 * Applies edits to the editor and tracks where the cursor should be after
 * them, so the IME can tell its own cursor moves from moves the user or the
 * app made.
 */
class EditorSession(private val editor: TextEditor, cursor: Int) {
    var expectedCursor: Int = cursor
        private set

    // WebViews can still report the previous cursor after commitText. Keep one
    // bounded suffix for both capitalization and (when enabled) emoji matches.
    internal var context: String? = null
        private set
    private var suggestEmoji = false
    internal val emojiContext get() = context.takeIf { suggestEmoji }
    private var lastEmoji: String? = null

    internal fun resetContext(before: String?, suggestEmoji: Boolean = true) {
        context = before?.takeLast(WORD_LOOKBACK)
        this.suggestEmoji = suggestEmoji
        lastEmoji = null
    }

    internal fun capsWanted(inputType: Int, cursorCapsMode: (Int) -> Int): Boolean {
        val mask = capsMask(inputType)
        val before = context.orEmpty()
        if (before.isEmpty()) return cursorCapsMode(mask) != 0 || expectedCursor == 0
        if (mask == InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) {
            // Include non-breaking spaces used by web editors. Leave quotes,
            // dotted abbreviations and explicit word/character modes to Android.
            var end = before.length
            while (end > 0 && before[end - 1].isWhitespace()) {
                if (before[end - 1] == '\n') return true
                end--
            }
            if (end == 0) return before.length == expectedCursor || cursorCapsMode(mask) != 0
            if (end < before.length) {
                when (before[end - 1]) {
                    '!', '?' -> return true
                    '.' -> {
                        var i = end - 2
                        while (i >= 0 && before[i].isLetter()) i--
                        if (i < 0 || before[i] != '.') return true
                    }
                }
            }
        }
        return TextUtils.getCapsMode(before, before.length, mask) != 0
    }

    internal fun acceptEmoji(form: String): CommitAction? {
        val before = emojiContext ?: return null
        if (before.isEmpty() || editor.textBeforeCursor(before.length) != before) return null
        val word = before.takeLastWhile(::isWordChar)
        val action = CommitAction(word.length, "$form ")
        apply(action)
        lastEmoji = action.text
        return action
    }

    internal fun undoEmoji(): String? {
        val inserted = lastEmoji ?: return null
        lastEmoji = null
        if (editor.textBeforeCursor(inserted.length) != inserted) return null
        apply(CommitAction(inserted.length, ""))
        return inserted
    }

    // Cursor positions our edits produced that the editor has not reported yet.
    // Selection updates arrive late, so an update for an earlier edit is not a user move.
    private val pending = ArrayDeque<Int>()

    fun resetCursor(cursor: Int) {
        expectedCursor = cursor
        resetContext(null)
        pending.clear()
    }

    /** True when the reported selection is not one our own edits produced. */
    fun movedExternally(selStart: Int, selEnd: Int): Boolean {
        if (selStart != selEnd) return true
        val index = pending.indexOf(selStart)
        if (index >= 0) {
            repeat(index + 1) { pending.removeFirst() }
            return false
        }
        if (selStart != expectedCursor) return true
        pending.clear()
        return false
    }

    private fun moveCursor(delta: Int) {
        lastEmoji = null
        if (delta < 0) context = context?.dropLast(-delta)
        expectedCursor += delta
        pending.addLast(expectedCursor)
        if (pending.size > MAX_PENDING) pending.removeFirst()
    }

    fun applySwipe(engine: TypingEngine, trace: FloatArray, pointCount: Int, shifted: Boolean): Boolean {
        val action = engine.onSwipe(trace, pointCount, shifted)
        if (action.text.isEmpty() && action.deleteBefore == 0) return false
        apply(action)
        return true
    }

    fun apply(action: CommitAction, deleted: ((String) -> Unit)? = null) {
        editor.batch {
            if (action.deleteBefore > 0) {
                val before = editor.textBeforeCursor(action.deleteBefore)
                val available = before.length
                val length = minOf(action.deleteBefore, available)
                deleted?.invoke(before.takeLast(length))
                editor.deleteBefore(length)
                moveCursor(-length)
            }
            if (action.text.isNotEmpty()) insert(action.text)
        }
    }

    fun insert(text: String) {
        editor.insert(text)
        context = context?.let { (it + text).takeLast(WORD_LOOKBACK) }
        moveCursor(text.length)
    }

    /** Deletes one character, or a surrogate pair. Returns false when there was nothing to delete. */
    fun deleteCharBefore(deleted: ((String) -> Unit)? = null): Boolean {
        val before = editor.textBeforeCursor(2)
        if (before.isEmpty()) return false
        val length = if (before.length == 2 && Character.isSurrogatePair(before[0], before[1])) 2 else 1
        deleted?.invoke(before.takeLast(length))
        editor.deleteBefore(length)
        moveCursor(-length)
        return true
    }

    /** Deletes the word before the cursor and the spaces after it. Returns false when there was nothing to delete. */
    fun deleteWordBefore(deleted: ((String) -> Unit)? = null): Boolean {
        val before = editor.textBeforeCursor(WORD_LOOKBACK)
        val length = wordDeleteLength(before)
        if (length == 0) return false
        deleted?.invoke(before.takeLast(length))
        editor.deleteBefore(length)
        moveCursor(-length)
        return true
    }

    companion object {
        private const val WORD_LOOKBACK = 64
        private const val MAX_PENDING = 64

        /** Trailing whitespace, then either a word or a run of other symbols. */
        fun wordDeleteLength(textBefore: String): Int {
            var i = textBefore.length
            while (i > 0 && textBefore[i - 1].isWhitespace()) i--
            if (i > 0 && isWordChar(textBefore[i - 1])) {
                while (i > 0 && isWordChar(textBefore[i - 1])) i--
            } else {
                while (i > 0 && !textBefore[i - 1].isWhitespace() && !isWordChar(textBefore[i - 1])) i--
            }
            return textBefore.length - i
        }
    }
}
