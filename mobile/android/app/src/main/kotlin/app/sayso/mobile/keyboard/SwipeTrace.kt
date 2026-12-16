package app.sayso.mobile.keyboard

import app.sayso.mobile.engine.EditorFlags
import app.sayso.mobile.settings.KeyboardSettings
import kotlin.math.hypot

internal fun KeyboardSettings.canSwipe(flags: EditorFlags, emojiSearching: Boolean): Boolean =
    swipeTypingEnabled && !flags.privacy && flags.suggestionsAllowed && !emojiSearching

/** One reusable buffer shared by the trail and the synchronous engine call. */
internal class SwipeTrace {
    val points = FloatArray(512 * 3)
    var count = 0
        private set
    var active = false
        private set
    private var startMs = 0L
    private var threshold = 0f

    fun begin(key: Key, x: Float, y: Float, timeMs: Long, pointerCount: Int): Boolean {
        if (pointerCount != 1 || key.spec.kind != KeyKind.LETTER) return false
        count = 0
        active = false
        startMs = timeMs
        threshold = key.width * 1.25f
        add(x, y, timeMs)
        return true
    }

    fun add(x: Float, y: Float, timeMs: Long) {
        val elapsed = (timeMs - startMs).toFloat()
        // Keep both endpoints and the shape of long strokes rather than truncating the word.
        if (count * 3 == points.size) {
            count /= 2
            for (i in 1 until count) points.copyInto(points, i * 3, i * 6, i * 6 + 3)
        }
        val i = count++ * 3
        points[i] = x
        points[i + 1] = y
        points[i + 2] = elapsed
        // A single jump on lift, a fast flick or jitter inside a key is still a tap.
        if (!active && count >= 3 && elapsed >= 65f && hypot(x - points[0], y - points[1]) >= threshold) {
            active = true
        }
    }
}
