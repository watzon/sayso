package app.sayso.mobile.keyboard

import app.sayso.mobile.engine.CommitAction
import app.sayso.mobile.engine.FakeTypingEngine
import app.sayso.mobile.engine.TypingEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An editor whose cursor is always at the end of [text]. */
private class FakeEditor(initial: String = "") : TextEditor {
    val text = StringBuilder(initial)
    var batches = 0

    override fun textBeforeCursor(length: Int) = text.substring(maxOf(0, text.length - length))
    override fun deleteBefore(length: Int) {
        text.setLength(text.length - length)
    }
    override fun insert(text: String) {
        this.text.append(text)
    }
    override fun batch(block: () -> Unit) {
        batches++
        block()
    }
}

class EditorSessionTest {
    @Test fun sentenceBoundariesWithAnUnresponsiveEditor() {
        val editor = FakeEditor()
        val session = EditorSession(editor, 0)
        for (before in listOf("", "Hello. ", "What? ", "Wait! ", "Hello\n", "hello.  ")) {
            session.resetCursor(before.length)
            session.resetContext(before, suggestEmoji = false)
            assertTrue(before, session.capsWanted(0x220001) { 0 })
            assertEquals(null, session.emojiContext)
        }
        for (before in listOf("example.com", "3.14", "...", "... ", "for.", "Hello ", "Hello. N")) {
            session.resetCursor(before.length)
            session.resetContext(before)
            assertFalse(before, session.capsWanted(0x2a80a1) { 0x4000 })
        }
    }

    @Test fun capsQueryPreservesRequestedModesWhenContextUnavailable() {
        val session = EditorSession(FakeEditor(), 20)
        for ((type, mask) in listOf(0x280001 to 0x4000, 0x2ac0a1 to 0x4000, 0x2001 to 0x2000, 0x1001 to 0x1000)) {
            assertTrue(session.capsWanted(type) { assertEquals(mask, it); mask })
            assertFalse(session.capsWanted(type) { 0 })
        }
    }

    @Test fun doubleSpaceUndoAndReturnFromSymbolsFollowCommittedText() {
        val editor = FakeEditor("Hello")
        val session = EditorSession(editor, 5)
        session.resetContext("Hello", suggestEmoji = false)
        val shift = ShiftState()
        val period = DoubleSpacePeriod()
        fun refresh(staleCaps: Int = 0) = shift.onCapsMode(session.capsWanted(0x280001) { staleCaps })
        period.onSpace("lo", 0, true)
        session.insert(" ")
        session.apply(period.onSpace(editor.textBeforeCursor(2), 50, true)!!)
        refresh()
        assertEquals(Shift.AUTO, shift.state)
        session.apply(period.onBackspace(editor.textBeforeCursor(2))!!)
        refresh(0x4000)
        assertEquals(Shift.OFF, shift.state)
        session.deleteCharBefore()
        session.insert(".")
        session.insert(" ")
        refresh() // Back on letters after both symbol edits.
        assertEquals(Shift.AUTO, shift.state)
        session.insert("N")
        shift.onLetter()
        refresh(0x4000)
        assertEquals(Shift.OFF, shift.state)
    }

    @Test fun emojiReplacesComposingButAppendsAfterSpaceAndUndoesAsOneEdit() {
        for (suffix in listOf("", " ")) {
            val editor = FakeEditor("a ")
            val session = EditorSession(editor, 2)
            session.resetContext("a ")
            for (c in "wave$suffix") session.insert(c.toString())
            val prefix = if (suffix.isEmpty()) "a " else "a wave "
            assertEquals(CommitAction(if (suffix.isEmpty()) 4 else 0, "👋🏾 "), session.acceptEmoji("👋🏾"))
            assertEquals(prefix + "👋🏾 ", editor.text.toString())
            assertEquals("👋🏾 ", session.undoEmoji())
            assertEquals(prefix, editor.text.toString())
            assertEquals(prefix.length, session.expectedCursor)
            assertEquals(prefix, session.emojiContext)
            assertEquals(null, session.undoEmoji())
        }
    }

    @Test fun staleOrDisabledContextCannotReplaceHostText() {
        val editor = FakeEditor("draft")
        val session = EditorSession(editor, 5)
        session.resetContext("pizza")
        assertEquals(null, session.acceptEmoji("🍕"))
        session.resetContext(null)
        session.insert("fire")
        assertEquals(null, session.emojiContext)
        assertEquals(null, session.acceptEmoji("🔥"))
        assertEquals("draftfire", editor.text.toString())
    }

    @Test
    fun swipeAppliesOnlyTheEngineEditAndIgnoresRejection() {
        val editor = FakeEditor("hi ")
        val session = EditorSession(editor, 3)
        val stroke = SwipeTrace()
        val board = KeyboardLayouts.build(KeyboardMode.LETTERS, 1000f, 500f, 10f, 20f, true)
        val q = board.keyAt(50f, 150f)!!
        stroke.begin(q, 50f, 150f, 100, 1)
        stroke.add(150f, 150f, 150)
        stroke.add(250f, 150f, 200)
        assertTrue(stroke.active)
        val engine = object : TypingEngine by FakeTypingEngine() {
            override fun onSwipe(trace: FloatArray, pointCount: Int, shifted: Boolean): CommitAction {
                assertTrue(trace === stroke.points)
                assertEquals(3, pointCount)
                return if (shifted) CommitAction(1, " There") else CommitAction(0, "")
            }
        }
        assertFalse(session.applySwipe(engine, stroke.points, stroke.count, shifted = false))
        assertEquals(0, editor.batches)
        assertTrue(session.applySwipe(engine, stroke.points, stroke.count, shifted = true))
        assertEquals(1, editor.batches)
        assertEquals("hi There", editor.text.toString())
        assertEquals(8, session.expectedCursor)
    }

    @Test
    fun autocorrectReplacesTheWordAndAddsTheSeparatorInOneBatch() {
        val editor = FakeEditor("I said teh")
        val session = EditorSession(editor, 10)
        session.apply(CommitAction(3, "the ", wasAutocorrect = true, original = "teh"))
        assertEquals("I said the ", editor.text.toString())
        assertEquals(11, session.expectedCursor)
        assertEquals(1, editor.batches)
    }

    @Test
    fun deleteNeverReachesPastTheStartOfTheText() {
        val editor = FakeEditor("hi")
        val session = EditorSession(editor, 2)
        session.apply(CommitAction(5, "yo"))
        assertEquals("yo", editor.text.toString())
        assertEquals(2, session.expectedCursor)
    }

    @Test
    fun lateSelectionUpdatesFromOwnEditsAreNotUserMoves() {
        val editor = FakeEditor()
        val session = EditorSession(editor, 0)
        session.insert("t")
        session.insert("e")
        session.insert("h")
        session.apply(CommitAction(3, "the ", wasAutocorrect = true, original = "teh"))
        // The editor reports each position after the fact.
        assertFalse(session.movedExternally(1, 1))
        assertFalse(session.movedExternally(3, 3))
        assertFalse(session.movedExternally(4, 4))
        // A tap that moves the cursor, or a selection, is the user's.
        assertTrue(session.movedExternally(2, 2))
        assertTrue(session.movedExternally(4, 5))
    }

    @Test
    fun deleteCharRemovesWholeSurrogatePairs() {
        val editor = FakeEditor("ok 👍")
        val session = EditorSession(editor, 5)
        assertTrue(session.deleteCharBefore())
        assertEquals("ok ", editor.text.toString())
        assertEquals(3, session.expectedCursor)
    }

    @Test
    fun deleteCharOnEmptyTextReportsNothingDeleted() {
        assertFalse(EditorSession(FakeEditor(), 0).deleteCharBefore())
    }

    @Test
    fun wordDeleteTakesTrailingSpacesWithTheWord() {
        assertEquals(7, EditorSession.wordDeleteLength("hello world  "))
        assertEquals(5, EditorSession.wordDeleteLength("I don't"))
        assertEquals(3, EditorSession.wordDeleteLength("wow!!!"))
        assertEquals(0, EditorSession.wordDeleteLength(""))
    }
}
