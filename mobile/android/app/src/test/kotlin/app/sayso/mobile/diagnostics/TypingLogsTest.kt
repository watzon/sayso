package app.sayso.mobile.diagnostics

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TypingLogsTest {
    @get:Rule val temp = TemporaryFolder()
    private val logs get() = File(temp.root, "logs")
    private val exports get() = File(temp.root, "exports")

    @Test fun nestedEventsSurviveSaveAndExport() {
        val store = TypingLogFiles(logs, exports)
        val text = "é\n\"🎤"
        val candidate = mapOf("text" to text, "score" to null, "selected" to true)
        store.append(mapOf("sessionId" to "a", "candidates" to listOf(candidate)))
        store.append(mapOf("sessionId" to "a"))
        store.append(mapOf("sessionId" to "b"))
        val first = checkNotNull(store.export())
        assertTrue(first.name.matches(Regex("sayso-typing-log-[0-9]{8}-[0-9]{6}\\.jsonl")))
        val lines = first.readLines()
        assertEquals(3, lines.size)
        val item = JSONObject(lines.first()).getJSONArray("candidates").getJSONObject(0)
        assertEquals(text, item.getString("text"))
        assertTrue(item.has("score") && item.isNull("score"))
        assertTrue(item.getBoolean("selected"))
        assertEquals(TypingLogs.Stats(3, 2, first.length()), store.stats())
        val saved = ByteArrayOutputStream()
        assertTrue(store.save { saved })
        assertArrayEquals(first.readBytes(), saved.toByteArray())
        val second = checkNotNull(store.export())
        assertNotEquals(first, second)
        assertFalse(first.exists())
        assertEquals(listOf(second), exports.walk().filter { it.isFile }.toList())
    }

    @Test fun rotationUsesEncodedBytesAndPrunesOldestAcrossRestarts() {
        fun store() = TypingLogFiles(logs, exports, segmentBytes = 16, totalBytes = 32)
        for (i in 1..12) store().append(mapOf("n" to i))
        val files = logs.listFiles()!!.sortedBy { it.name }
        assertTrue(files.all { it.length() <= 16 && it.extension == "jsonl" })
        assertTrue(files.sumOf { it.length() } <= 32)
        val before = checkNotNull(store().export()).readLines()
        assertEquals(listOf(10, 11, 12), before.map { JSONObject(it).getInt("n") })
        store().append(mapOf("n" to "éééé"))
        assertEquals(before, checkNotNull(store().export()).readLines())
    }

    @Test fun incompleteTailIsDiscardedBeforeAppending() {
        val store = TypingLogFiles(logs, exports)
        store.append(mapOf("n" to 1))
        logs.listFiles()!!.single().appendText("{\"n\":")
        store.append(mapOf("n" to 2))
        assertEquals(listOf(1, 2), checkNotNull(store.export()).readLines().map { JSONObject(it).getInt("n") })
    }

    @Test fun clearIsScopedAndEmptySaveDoesNotTruncateDestination() {
        val store = TypingLogFiles(logs, exports)
        val unrelated = temp.newFile("unrelated")
        store.append(mapOf("n" to 1))
        assertFalse(store.save { null })
        checkNotNull(store.export())
        assertTrue(store.clear())
        assertFalse(logs.exists() || exports.exists())
        assertTrue(unrelated.exists())
        assertTrue(store.clear())
        assertNull(store.export())
        assertFalse(store.save { error("opened empty destination") })
        assertEquals(TypingLogs.Stats(0, 0, 0), store.stats())
    }

    @Test fun overflowDropsWritesButClearStillRunsAfterAcceptedWrites() {
        val worker = TypingLogWorker(capacity = 1)
        val store = TypingLogFiles(logs, exports)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val order = mutableListOf<String>()
        assertTrue(worker.submit { release.await(5, TimeUnit.SECONDS) })
        try {
            assertTrue(worker.submit { store.append(mapOf("n" to 1)); order.add("write") })
            assertFalse(worker.submit { order.add("overflow") })
            assertTrue(worker.submit(clear = true) {
                if (store.stats().events == 1 && store.clear()) order.add("clear")
                finished.countDown()
            })
            assertEquals(1L, worker.generation)
            assertFalse(worker.submit(clear = true) { order.add("overflow") })
            assertEquals(1L, worker.generation)
        } finally {
            release.countDown()
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("write", "clear"), order)
        assertFalse(logs.exists())
    }
}
