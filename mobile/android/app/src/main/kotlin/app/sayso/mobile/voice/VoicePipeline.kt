package app.sayso.mobile.voice

import app.sayso.mobile.engine.CloudStyleProvider
import app.sayso.mobile.engine.DictationMode
import app.sayso.mobile.engine.VoiceCore
import app.sayso.mobile.engine.VoiceHistoryEntry
import app.sayso.mobile.engine.VoiceStyle
import app.sayso.mobile.settings.VoiceSettings

internal fun ramblerStyle(styles: List<VoiceStyle>, selected: String): VoiceStyle? =
    styles.firstOrNull { it.id == selected && it.id != "raw" && it.prompt.isNotBlank() }
        ?: styles.firstOrNull { it.id == VoiceSettings.DEFAULT_STYLE && it.prompt.isNotBlank() }

/** A snapshot for one final transcript. Only [enhance] runs off the main thread. */
internal class VoicePipeline(
    private val core: VoiceCore,
    private val settings: VoiceSettings,
    private val policy: VoicePolicy,
) {
    val cloud = policy.cloudConfig(settings)
    val style = if (settings.dictationMode == DictationMode.RAMBLER && configured()) {
        ramblerStyle(core.styles(), settings.styleId)?.takeIf { styleApplies(it, cloud) }
    } else null

    private fun configured() = when (cloud.styleProvider) {
        CloudStyleProvider.OFF -> false
        CloudStyleProvider.OPENAI_COMPATIBLE -> cloud.styleBaseUrl.isNotBlank() && cloud.styleModel.isNotBlank()
        else -> cloud.styleApiKey.isNotBlank()
    }

    fun local(raw: String, before: String, after: String): String =
        core.postProcess(raw, before, after, settings.dictationMode).ifBlank { raw }

    fun enhance(transcript: String): String? {
        val id = style?.id ?: return null
        val reply = runCatching { core.enhance(id, transcript.trim(), cloud, VoiceCore.DEFAULT_TIMEOUT_MS) }.getOrNull()
        if (reply == null || !reply.enhanced || reply.error != null || reply.text.isBlank()) return null
        // The provider trims the spacing added for the insertion point.
        return transcript.takeWhile { it.isWhitespace() } + reply.text.trim() + transcript.takeLastWhile { it.isWhitespace() }
    }

    fun record(entry: VoiceHistoryEntry, undo: VoiceUndo, count: () -> Unit) {
        if (policy.sensitive) return
        undo.record(entry.finalText)
        core.recordHistory(entry, sensitive = false)
        count()
    }
}
