package app.sayso.mobile.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import app.sayso.mobile.settings.KeyboardSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeTraceTest {
    private val board = KeyboardLayouts.build(KeyboardMode.LETTERS, 1000f, 500f, 10f, 20f, true)
    private val q = board.keys.single { it.spec.label == "q" }
    private val trace = SwipeTrace()

    @Test
    fun defaultsAndFieldRestrictions() {
        val settings = KeyboardSettings()
        val text = InputType.TYPE_CLASS_TEXT
        val flags = editorFlagsFor(text, 0)
        assertTrue(settings.canSwipe(flags, false))
        assertFalse(settings.numberRowEnabled)
        assertFalse(settings.copy(swipeTypingEnabled = false).canSwipe(flags, false))
        assertFalse(settings.canSwipe(flags, true))
        assertFalse(settings.canSwipe(editorFlagsFor(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING), false))
        assertFalse(settings.canSwipe(editorFlagsFor(text or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0), false))
        assertFalse(settings.canSwipe(editorFlagsFor(text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0), false))
    }

    @Test
    fun rolloverAndNonLettersCannotStartASwipe() {
        assertFalse(trace.begin(q, 50f, 150f, 0, 2))
        for (key in board.keys.filter { it.spec.kind != KeyKind.LETTER }) {
            assertFalse(trace.begin(key, key.centerX, key.centerY, 0, 1))
        }
    }

    @Test
    fun tapDriftFastFlickAndSingleJumpStayTaps() {
        trace.begin(q, 50f, 150f, 0, 1)
        trace.add(450f, 150f, 90)
        assertFalse(trace.active)
        trace.begin(q, 50f, 150f, 0, 1)
        trace.add(100f, 150f, 10)
        trace.add(250f, 150f, 30)
        assertFalse(trace.active)
        trace.add(70f, 155f, 300)
        assertFalse(trace.active)
    }

    @Test
    fun layoutPixelsAndRelativeTimesSurviveReversalAndLongTraces() {
        assertTrue(trace.begin(q, q.centerX, q.centerY, 5000, 1))
        trace.add(150f, 150f, 5050)
        trace.add(250f, 150f, 5100)
        trace.add(50f, 150f, 5200)
        assertTrue(trace.active)
        assertArrayEquals(floatArrayOf(50f, 150f, 0f, 150f, 150f, 50f, 250f, 150f, 100f, 50f, 150f, 200f),
            trace.points.copyOf(trace.count * 3), 0f)
        repeat(1200) { trace.add(350f, 250f, 5300L + it) }
        assertTrue(trace.count <= 512)
        assertEquals(0f, trace.points[2])
        assertEquals(1499f, trace.points[trace.count * 3 - 1])
        trace.begin(q, 50f, 150f, 8000, 1)
        assertFalse(trace.active)
        assertEquals(1, trace.count)
    }
}
