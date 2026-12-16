package app.sayso.mobile.diagnostics

import android.text.InputType
import android.view.inputmethod.EditorInfo
import app.sayso.mobile.engine.CommitAction
import app.sayso.mobile.engine.Suggestion
import app.sayso.mobile.keyboard.KeyboardLayouts
import app.sayso.mobile.keyboard.KeyboardMode
import app.sayso.mobile.keyboard.Shift
import app.sayso.mobile.keyboard.editorFlagsFor
import org.junit.Assert.*
import org.junit.Test

class TypingSessionTest {
    private val events = mutableListOf<Fields>()
    private var time = 0L
    private val board = KeyboardLayouts.buildForView(KeyboardMode.LETTERS, 800f, 2f, false)
    private fun open(type: Int = InputType.TYPE_CLASS_TEXT, options: Int = 0, enabled: Boolean = true) =
        TypingSession.open(enabled, editorFlagsFor(type, options), { time }) { events.add(it) }
            ?.also { it.start(emptyMap(), "") }
    private fun last(type: String) = events.last { it["type"] == type }

    @Test fun privateTransitionsRejectAllEventsIncludingLateCallbacks() {
        assertNull(open(enabled = false))
        val previous = open()!!
        previous.text(CommitAction(0, "public"))
        previous.close()
        assertEquals(listOf("session_start", "session_end"), events.map { it["type"] })
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            assertNull(open(InputType.TYPE_CLASS_TEXT or variation))
        }
        assertNull(open(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertNull(open(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        previous.dictation("standard", "inserted", "secret", "secret")
        previous.backspace("delete_char", "x")
        previous.close()
        assertEquals(2, events.size)
        val next = open()!!
        assertEquals("", next.composing())
        assertNotEquals(events.first()["sessionId"], events.last()["sessionId"])
    }

    @Test fun autoUndoRepeatAndRetypeResolveToOneCorrection() {
        val log = open()!!
        log.text(CommitAction(0, "teh"))
        log.separator(CommitAction(3, "the ", true, "teh"), ' ')
        val commit = last("commit")
        time = 480
        log.backspace("undo_auto_correct", "the ", "teh")
        val first = last("backspace")
        assertEquals(commit["seq"], first["commitRefSeq"])
        assertEquals(480L, first["msSinceLastCommit"])
        assertEquals("teh", first["wordAfter"])
        log.backspace("repeat_delete", "h")
        assertEquals(2, last("backspace")["streakCount"])
        log.text(CommitAction(0, "n"))
        log.separator(CommitAction(0, " "), ' ')
        val resolved = last("correction_resolved")
        assertEquals(first["seq"], resolved["backspaceStartSeq"])
        assertEquals(commit["seq"], resolved["originalCommitSeq"])
        assertEquals(listOf("teh", "the", "ten", 2), listOf("originalRaw", "originalCommitted", "finalWord", "backspaceCount").map { resolved[it] })
    }

    @Test fun swipeTraceIsFrozenAndAlternativeUndoLinksToPick() {
        val log = open()!!
        val points = FloatArray(300) { it.toFloat() }
        log.swipe(board, points, 100, CommitAction(0, "cat"))
        points.fill(0f)
        val trace = last("swipe")["trace"] as List<*>
        assertEquals(48, trace.size)
        assertEquals(299, (trace.last() as Map<*, *>)["tMs"])
        log.pick(CommitAction(3, "car"), 1)
        val pick = last("suggestion_accept")
        assertEquals(2, pick["chosenRank"])
        assertEquals("swipe_alt_tap", pick["kind"])
        log.backspace("undo_swipe", "car")
        log.swipe(board, points, 100, CommitAction(0, "cart"))
        assertEquals(pick["seq"], last("correction_resolved")["originalCommitSeq"])
        assertEquals("cart", last("correction_resolved")["finalWord"])
    }

    @Test fun suggestionWordDeletionAndMoveDoNotLeakReferences() {
        val log = open()!!
        val key = board.keys.first { it.spec.label == "a" }
        log.text(CommitAction(0, "a"))
        log.candidates = listOf(Suggestion("apple", 0.8f, true))
        log.tap(board, 2f, key, key.centerX + 4, key.centerY, Shift.OFF, "", "a")
        assertEquals(2f, last("tap")["dxDp"])
        log.pick(CommitAction(1, "apple "), 0)
        log.backspace("delete_char", " ")
        log.backspace("delete_word", "apple")
        assertEquals(last("suggestion_accept")["seq"], last("backspace")["commitRefSeq"])
        log.text(CommitAction(0, "apply"))
        log.move("elsewhere")
        assertEquals("apply", last("correction_resolved")["finalWord"])
        log.backspace("delete_char", "e")
        assertNull(last("backspace")["commitRefSeq"])
        assertEquals(1, last("backspace")["streakCount"])
    }

    @Test fun punctuationReplacingAutoSpacePreservesSuggestionReference() {
        val log = open()!!
        log.pick(CommitAction(0, "apple "), 1)
        log.separator(CommitAction(1, ", "), ',')
        for (c in " ,e") log.backspace("repeat_delete", c.toString())
        assertEquals(last("suggestion_accept")["seq"], last("backspace")["commitRefSeq"])
        log.text(CommitAction(0, "y"))
        log.separator(CommitAction(0, " "), ' ')
        assertEquals("apply", last("correction_resolved")["finalWord"])
    }

    @Test fun doubleSpaceUndoRestoresPreviousWordReference() {
        val log = open()!!
        log.text(CommitAction(0, "dog"))
        log.separator(CommitAction(0, " "), ' ')
        val word = last("commit")
        log.doubleSpace(CommitAction(1, ". "))
        log.backspace("undo_double_space", ". ", " ")
        assertEquals(last("commit")["seq"], last("backspace")["commitRefSeq"])
        log.backspace("repeat_delete", " ")
        assertEquals(word["seq"], last("backspace")["commitRefSeq"])
        log.text(CommitAction(0, "s"))
        log.backspace("delete_char", "s")
        assertNull(last("backspace")["commitRefSeq"])
    }
}
