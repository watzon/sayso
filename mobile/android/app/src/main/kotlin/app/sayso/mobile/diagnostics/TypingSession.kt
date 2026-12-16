package app.sayso.mobile.diagnostics

import app.sayso.mobile.engine.CommitAction
import app.sayso.mobile.engine.EditorFlags
import app.sayso.mobile.engine.Suggestion
import app.sayso.mobile.engine.isWordChar
import app.sayso.mobile.keyboard.Key
import app.sayso.mobile.keyboard.KeyKind
import app.sayso.mobile.keyboard.Keyboard
import app.sayso.mobile.keyboard.KeyboardMode
import app.sayso.mobile.keyboard.Shift
import java.util.UUID

internal typealias Fields = Map<String, Any?>

/** Main-thread only. A closed session cannot be revived by a delayed callback. */
internal class TypingSession private constructor(
    private val now: () -> Long,
    private val write: (Fields) -> Unit,
) {
    companion object {
        private var sequence = System.currentTimeMillis() * 1000

        fun open(enabled: Boolean, flags: EditorFlags, now: () -> Long, write: (Fields) -> Unit): TypingSession? =
            if (enabled && !flags.privacy) TypingSession(now, write) else null
    }

    private val id = UUID.randomUUID().toString()
    private var closed = false
    private var metadata: Fields? = null
    var context = ""
        private set
    private var position = 0
    private var streak = 0
    private var burst: Burst? = null
    private var swipePending = false
    private val recent = ArrayDeque<Commit>()
    var candidates: List<Suggestion> = emptyList()

    private data class Commit(val seq: Long, val time: Long, val kind: String, val raw: String, val word: String, val start: Int, var end: Int)
    private data class Burst(val seq: Long, val original: Commit?, val raw: String, var count: Int = 0)

    private fun emit(type: String, fields: Fields): Long {
        if (closed || metadata == null) return 0
        val seq = ++sequence
        write(fields + mapOf("v" to 1, "ts" to System.currentTimeMillis(), "monoMs" to now(),
            "seq" to seq, "sessionId" to id, "type" to type))
        return seq
    }

    fun start(fields: Fields, before: String) {
        if (metadata != null || closed) return
        metadata = fields
        context = before.takeLast(64)
        emit("session_start", fields)
    }

    fun close() {
        if (closed) return
        move("")
        metadata?.let { emit("session_end", it) }
        closed = true
    }

    fun move(before: String) {
        resolve(composing())
        context = before.takeLast(64)
        position = 0
        recent.clear()
        swipePending = false
        streak = 0
    }

    private fun String.lastWord() = dropLastWhile { !isWordChar(it) }.takeLastWhile(::isWordChar)
    fun composing() = if (swipePending) "" else context.takeLastWhile(::isWordChar)

    private fun top() = candidates.take(5).map {
        mapOf("text" to it.text, "score" to it.score.takeIf(Float::isFinite), "isAutoCommit" to it.isAutoCommit)
    }

    fun tap(board: Keyboard, density: Float, key: Key, x: Float, y: Float, shift: Shift, before: String, hit: String?) {
        emit("tap", mapOf(
            "layout" to board.layoutName(), "key" to key.spec.label, "code" to key.spec.code, "resolved" to hit,
            "isText" to (key.spec.kind == KeyKind.LETTER || key.spec.kind == KeyKind.CHARACTER),
            "shift" to shift.name, "x" to x / board.width, "y" to y / board.height,
            "xDp" to x / density, "yDp" to y / density,
            "dxDp" to (x - key.centerX) / density, "dyDp" to (y - key.centerY) / density,
            "wordBefore" to before, "wordAfter" to composing(), "candidates" to top(),
        ))
    }

    private fun edit(action: CommitAction) {
        context = (context.dropLast(action.deleteBefore) + action.text).takeLast(64)
        position += action.text.length - action.deleteBefore
        swipePending = false
        streak = 0
    }

    fun text(action: CommitAction, accent: Boolean = false) {
        if (accent) record("accent_pick", "tap", action, action.text, action.text, finish = false)
        else edit(action)
    }

    fun separator(action: CommitAction, char: Char) {
        val trigger = when (char) {
            ' ' -> "space"
            '\n' -> "enter"
            else -> "punctuation"
        }
        val raw = action.original.ifEmpty { composing() }
        if (raw.isEmpty() && action.deleteBefore == 0) {
            resolve("")
            edit(action)
            return
        }
        val kind = when {
            action.wasAutocorrect -> "auto_correct"
            raw.isEmpty() -> "auto_space_commit"
            else -> "manual_word"
        }
        val word = if (action.deleteBefore == 0) raw else action.text.removeSuffix(char.toString())
        record(kind, trigger, action, raw, word)
    }

    fun doubleSpace(action: CommitAction) = record("double_space_period", "double_space", action, "  ", action.text)

    fun pick(action: CommitAction, index: Int) {
        if (action.text.isEmpty()) return
        val kind = if (swipePending) "swipe_alt_tap" else "suggestion_tap"
        record(kind, "tap", action, context.takeLast(action.deleteBefore).trim(), action.text.trim(), index + 1)
        swipePending = kind == "swipe_alt_tap"
    }

    fun swipe(board: Keyboard, points: FloatArray, count: Int, action: CommitAction) {
        val n = minOf(48, count)
        val trace = List(n) { i ->
            val j = 3 * (i * (count - 1) / maxOf(1, n - 1))
            mapOf("x" to points[j] / board.width, "y" to points[j + 1] / board.height, "tMs" to points[j + 2].toInt())
        }
        val word = action.text.trim()
        emit("swipe", mapOf("trace" to trace, "candidates" to if (word.isEmpty()) emptyList() else top(),
            "committed" to word, "autoSpace" to action.text.startsWith(' ')))
        if (word.isEmpty()) return
        record("swipe_commit", "swipe", action, "", word)
        swipePending = true
    }

    private fun record(kind: String, trigger: String, action: CommitAction, raw: String, word: String,
                       rank: Int? = null, finish: Boolean = true) {
        val replaced = if (kind == "manual_word") raw.length else action.deleteBefore
        val previous = context.dropLast(replaced).lastWord()
        val start = position - replaced
        edit(action)
        val seq = emit(if (rank == null) "commit" else "suggestion_accept", mapOf(
            "kind" to kind, "trigger" to trigger, "rawTyped" to raw, "committed" to word,
            "insertedText" to action.text, "topCandidates" to top(), "chosenRank" to rank, "prevWord" to previous,
        ))
        // A separator replacement only takes the trailing space, not the preceding word.
        trimHistory(start)
        recent.addLast(Commit(seq, now(), kind, raw, word, start, position))
        if (recent.size > 32) recent.removeFirst()
        if (finish) resolve(word)
    }

    private fun trimHistory(cursor: Int) {
        while (recent.isNotEmpty() && recent.last().start >= cursor) recent.removeLast()
        recent.lastOrNull()?.let { it.end = minOf(it.end, cursor) }
    }

    fun backspace(kind: String, deleted: String, restored: String = "", selection: Boolean = false) {
        val before = context
        val length = if (selection) 0 else deleted.length
        val origin = recent.lastOrNull {
            !selection && position > it.start && position - length < it.end &&
                (it === recent.last() || now() - it.time <= 15_000)
        }
        if (origin != null && burst != null && burst?.original !== origin) resolve("")
        val first = composing()
        val count = streak + 1
        edit(CommitAction(length, restored))
        streak = count
        if (kind == "undo_double_space" && origin != null) {
            recent.removeLast()
            recent.lastOrNull()?.let { if (it.end == origin.start) it.end = position }
        } else {
            trimHistory(position)
        }
        val seq = emit("backspace", mapOf(
            "kind" to kind, "deletedText" to deleted.takeLast(64), "restoredText" to restored,
            "wordBefore" to before, "wordAfter" to context, "streakCount" to streak,
            "commitRefSeq" to origin?.seq, "revertedRaw" to origin?.raw, "revertedCommitted" to origin?.word,
            "msSinceLastCommit" to origin?.let { now() - it.time },
        ))
        if (burst == null) burst = Burst(seq, origin, first)
        burst?.let { it.count++ }
        if (kind == "undo_double_space" || restored.isNotEmpty() && !isWordChar(restored.last())) {
            resolve(restored.dropLast(1))
        }
    }

    private fun resolve(word: String) {
        val b = burst ?: return
        burst = null
        emit("correction_resolved", mapOf(
            "backspaceStartSeq" to b.seq, "backspaceCount" to b.count,
            "originalCommitSeq" to b.original?.seq, "originalKind" to b.original?.kind,
            "originalRaw" to (b.original?.raw ?: b.raw), "originalCommitted" to (b.original?.word ?: b.raw),
            "finalWord" to word,
        ))
    }

    fun dictation(mode: String, kind: String, raw: String = "", text: String = "") {
        emit("dictation", mapOf("mode" to mode, "kind" to kind, "rawTranscript" to raw, "finalText" to text))
    }
}

internal fun Keyboard.layoutName() = if (mode == KeyboardMode.LETTERS) "qwerty" else mode.name.lowercase()
