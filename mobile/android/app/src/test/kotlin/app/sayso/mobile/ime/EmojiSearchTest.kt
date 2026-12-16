package app.sayso.mobile.ime

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import app.sayso.mobile.keyboard.editorFlagsFor
import org.junit.Assert.*
import org.junit.Test

class EmojiSearchTest {
    private var shown = ""
    private var host = "draft"
    private var picker = false
    private val search = EmojiSearch({ shown = it }, { host += it }, { picker = it })

    @Test fun recentsRequireBothActiveAndCurrentEditorsToBePublic() {
        val text = InputType.TYPE_CLASS_TEXT
        val normal = editorFlagsFor(text, 0)
        val password = editorFlagsFor(text or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0)
        val incognito = editorFlagsFor(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertTrue(canRecordEmoji(normal, normal))
        assertFalse(canRecordEmoji(normal, null))
        for (field in listOf(password, incognito)) {
            assertFalse(canRecordEmoji(field, normal))
            assertFalse(canRecordEmoji(normal, field))
            assertFalse(canRecordEmoji(field, field))
        }
    }

    @Test fun onlyPickedResultsReachHost() {
        search.open()
        search.type("Fi")
        assertTrue(search.hardwareKey(KeyEvent.KEYCODE_R, 'r'.code))
        search.type("e 2🔥")
        search.deleteChar()
        assertEquals("fire 2", shown)
        search.hardwareKey(KeyEvent.KEYCODE_DEL, 0)
        search.deleteChar()
        assertEquals("fire", shown)
        assertEquals("draft", host)
        search.pick("🔥")
        search.clear()
        search.deleteChar()
        assertEquals("", shown)
        assertEquals("draft🔥", host)
    }

    @Test fun exitsAndFieldChangesDropQueryAndRejectLateResults() {
        search.open()
        search.hardwareKey(KeyEvent.KEYCODE_BACK, 0)
        assertTrue(picker)
        assertFalse(search.active)
        search.open()
        search.hardwareKey(KeyEvent.KEYCODE_ENTER, 10)
        assertFalse(picker)
        assertFalse(search.active)
        search.open()
        search.type("private")
        search.reset()
        search.pick("😀")
        assertNull(search.query)
        assertFalse(search.hardwareKey(KeyEvent.KEYCODE_R, 'r'.code))
        search.open()
        assertEquals("", shown)
        assertEquals("draft", host)
    }
}
