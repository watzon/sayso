package app.sayso.mobile.ui

import app.sayso.mobile.diagnostics.TypingLogs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingDiagnosticsTest {
    @Test
    fun emptyOrIncompleteLogsCannotBeSharedOrSaved() {
        val empty = TypingLogs.Stats(0, 0, 0)
        assertEquals("0 events · 0 sessions · 0 B", empty.label())
        assertFalse(empty.canExport)
        assertFalse(TypingLogs.Stats(0, 0, 80).canExport)
        assertFalse(TypingLogs.Stats(1, 1, 0).canExport)
    }

    @Test
    fun savedEventsRemainExportableWithoutEnablingLogging() {
        val first = TypingLogs.Stats(1, 1, 318)
        assertTrue(first.canExport)
        assertEquals("1 event · 1 session · 318 B", first.label())
        assertEquals("20 events · 2 sessions · 2 KB", TypingLogs.Stats(20, 2, 2000).label())
    }
}
