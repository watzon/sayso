package app.sayso.mobile.ime

import app.sayso.mobile.engine.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionStripTest {
    @Test
    fun splitMicNeverStartsRecordingForModeTaps() {
        for (w in listOf(320f, 390f, 600f)) {
            val strip = SuggestionStrip(w)
            for (tools in listOf(false, true)) for (inserted in listOf(false, true)) {
                fun hit(x: Float) = strip.hit(x, tools, inserted, false)
                assertEquals(StripAction.MIC, hit(strip.micLeft + 21))
                assertEquals(StripAction.MIC, hit(strip.split - 0.1f))
                assertEquals(StripAction.MODE, hit(strip.split))
                assertEquals(StripAction.MODE, hit(w - 1))
                assertEquals(StripAction.NONE, hit(w))
            }
        }
    }

    @Test
    fun centeringPreservesOriginalEngineIndices() {
        val words = listOf(Suggestion("it", 1f, false), Suggestion("in", 1f, false), Suggestion("is", 1f, true))
        assertEquals(listOf(0, 2, 1), SuggestionStrip.indices(words, false))
        assertEquals(listOf(-1, 2, 0), SuggestionStrip.indices(words, true))
        assertEquals(listOf(-1, 0, -1), SuggestionStrip.indices(words.take(1), false))
    }

    @Test
    fun toolbarAndUndoReplaceOnlyTheSuggestionArea() {
        val strip = SuggestionStrip(390f)
        fun tool(x: Float) = strip.hit(x, true, false, false)
        assertEquals(StripAction.TOOLS, tool(28f))
        assertEquals(StripAction.SELECT, tool(98f))
        assertEquals(StripAction.EMOJI, tool(180f))
        assertEquals(StripAction.DICTIONARY, tool(230f))
        assertEquals(StripAction.KEYBOARD, tool(280f))
        assertEquals(StripAction.REVERT, strip.hit(strip.undoCenter, false, true, false))
        assertEquals(StripAction.NONE, strip.hit(28f, false, true, false))
    }
}
