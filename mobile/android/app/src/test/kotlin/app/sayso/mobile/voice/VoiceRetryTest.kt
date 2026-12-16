package app.sayso.mobile.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRetryTest {
    @Test
    fun cleanupOnlyRetriesForTheSameUneditedNonPrivateInsertion() {
        val retry = CleanupRetry("original", "local", VoiceEngine.LOCAL)
        val undo = VoiceUndo().apply { record("local") }
        val normal = VoicePolicy(false)
        assertTrue(retry.matches(normal, undo, true) { "local" })
        assertFalse(retry.matches(VoicePolicy(true), undo, true) { error("private cursor read") })
        assertFalse(retry.matches(normal, undo, false) { error("provider changed") })
        assertFalse(retry.matches(normal, undo, true) { "other" })
        undo.clear()
        assertFalse(retry.matches(normal, undo, true) { error("expired insertion") })
    }
}
