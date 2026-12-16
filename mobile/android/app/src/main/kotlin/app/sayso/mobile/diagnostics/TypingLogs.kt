package app.sayso.mobile.diagnostics

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

object TypingLogs {
    data class Stats(val events: Int, val sessions: Int, val bytes: Long)

    private val worker = TypingLogWorker()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    val generation: Long get() = worker.generation

    fun filename(): String = "sayso-typing-log-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.jsonl"

    private fun files(context: Context) = TypingLogFiles(
        File(context.noBackupFilesDir, "typing-diagnostics"),
        File(context.cacheDir, "typing-exports"),
    )

    // Callers hand off an immutable snapshot; even encoding runs off the keyboard thread.
    fun append(context: Context, event: Map<String, Any?>) {
        worker.submit { files(context).append(event) }
    }

    fun stats(context: Context, done: (Stats?) -> Unit) = request(null, done) { files(context).stats() }

    fun export(context: Context, done: (File?) -> Unit) = request(null, done) { files(context).export() }

    fun save(context: Context, uri: Uri, done: (Boolean) -> Unit) = request(false, done) {
        files(context).save { context.contentResolver.openOutputStream(uri, "wt") }
    }

    fun clear(context: Context, done: (Boolean) -> Unit) = request(false, done, clear = true) {
        files(context).clear()
    }

    private fun <T> request(failure: T, done: (T) -> Unit, clear: Boolean = false, work: () -> T) {
        val accepted = worker.submit(clear) {
            val result = try { work() } catch (_: Exception) { failure }
            main.post { done(result) }
        }
        if (!accepted) main.post { done(failure) }
    }
}

internal class TypingLogWorker(capacity: Int = 128) {
    private val factory = ThreadFactory {
        Thread(it, "typing-logs").apply { isDaemon = true }
    }
    private val executor = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, ArrayBlockingQueue(capacity + 1), factory)
        .apply { allowCoreThreadTimeOut(true) }

    @Volatile var generation = 0L
        private set

    @Synchronized
    fun submit(clear: Boolean = false, work: () -> Unit): Boolean {
        // Reserve the last slot for clear. Producers share this lock; the worker only drains.
        if (executor.queue.remainingCapacity() <= (if (clear) 0 else 1)) return false
        if (clear) generation++
        executor.execute {
            try {
                work()
            } catch (_: Exception) {
                // Best effort only. Exception messages may contain typed text.
            }
        }
        return true
    }
}

internal class TypingLogFiles(
    private val logs: File,
    private val exports: File,
    private val segmentBytes: Long = 2 * 1024 * 1024,
    private val totalBytes: Long = 20 * 1024 * 1024,
) {
    private fun segments(): List<File> {
        if (!logs.exists()) return emptyList()
        val files = checkNotNull(logs.listFiles()).filter { it.extension == "jsonl" }.sortedBy { it.name }
        // A crash or full disk can leave the last append without its newline.
        files.lastOrNull()?.let { file ->
            RandomAccessFile(file, "rw").use { tail ->
                if (tail.length() > 0) {
                    tail.seek(tail.length() - 1)
                    if (tail.read() != 10) tail.setLength((file.readBytes().lastIndexOf(10) + 1).toLong())
                }
            }
        }
        return files
    }

    private fun json(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply { value.forEach { (key, item) -> put(key as String, json(item)) } }
        is List<*> -> JSONArray().apply { value.forEach { put(json(it)) } }
        is String, is Boolean, is Number -> value
        else -> error("Unsupported event value")
    }

    fun append(event: Map<String, Any?>) {
        val line = (json(event).toString() + "\n").toByteArray()
        if (line.size > segmentBytes || line.size > totalBytes) return
        check(logs.mkdirs() || logs.isDirectory)
        val files = segments()
        var size = files.sumOf { it.length() } + line.size
        for (file in files) {
            if (size <= totalBytes) break
            size -= file.length()
            check(file.delete())
        }
        val last = files.lastOrNull()
        val target = if (last != null && last.exists() && last.length() + line.size <= segmentBytes) {
            last
        } else {
            val next = (last?.nameWithoutExtension?.toLong() ?: 0L) + 1
            File(logs, next.toString().padStart(19, '0') + ".jsonl")
        }
        target.appendBytes(line)
    }

    fun stats(): TypingLogs.Stats {
        var events = 0
        val sessions = mutableSetOf<String>()
        val files = segments()
        for (file in files) file.forEachLine { line ->
            val event = JSONObject(line)
            events++
            if (!event.isNull("sessionId")) sessions.add(event.getString("sessionId"))
        }
        return TypingLogs.Stats(events, sessions.size, files.sumOf { it.length() })
    }

    fun save(open: () -> OutputStream?): Boolean {
        val files = segments()
        if (files.none { it.length() > 0 }) return false
        val output = open() ?: return false
        output.use { out -> files.forEach { file -> file.inputStream().use { it.copyTo(out) } } }
        return true
    }

    fun export(): File? {
        check(exports.deleteRecursively())
        // Never reuse a URI to which another app may still have a read grant.
        val dir = File(exports, UUID.randomUUID().toString())
        val file = File(dir, TypingLogs.filename())
        try {
            if (!save { check(dir.mkdirs()); file.outputStream() }) return null
            return file
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    fun clear(): Boolean {
        val cleared = logs.deleteRecursively()
        return exports.deleteRecursively() && cleared
    }
}
