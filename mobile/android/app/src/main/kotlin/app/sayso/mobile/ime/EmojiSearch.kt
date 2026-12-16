package app.sayso.mobile.ime

import android.view.KeyEvent

/** Null routes input to the host. An empty string is an active search. */
internal class EmojiSearch(
    private val render: (String) -> Unit,
    private val insert: (String) -> Unit,
    private val exit: (picker: Boolean) -> Unit,
) {
    var query: String? = null
        private set
    val active get() = query != null

    private fun update(text: String) {
        query = text
        render(text)
    }

    fun open() = update("")
    fun reset() { query = null }
    fun clear() { if (active) update("") }
    fun type(text: String) { query?.let { update(it + text.lowercase()) } }
    fun pick(form: String) { if (active) insert(form) }

    fun deleteChar() {
        val q = query ?: return
        if (q.isNotEmpty()) update(q.dropLast(Character.charCount(q.codePointBefore(q.length))))
    }

    fun close(picker: Boolean) {
        if (!active) return
        reset()
        exit(picker)
    }

    fun hardwareKey(code: Int, unicode: Int): Boolean {
        if (!active) return false
        when (code) {
            KeyEvent.KEYCODE_DEL -> deleteChar()
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> close(true)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> close(false)
            else -> if (Character.isValidCodePoint(unicode) && !Character.isISOControl(unicode)) {
                type(String(Character.toChars(unicode)))
            }
        }
        return true
    }
}
