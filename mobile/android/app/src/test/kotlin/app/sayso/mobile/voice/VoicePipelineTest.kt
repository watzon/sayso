package app.sayso.mobile.voice

import android.text.InputType
import android.view.inputmethod.EditorInfo
import app.sayso.mobile.engine.CloudConfig
import app.sayso.mobile.engine.CloudStyleProvider
import app.sayso.mobile.engine.DictationMode
import app.sayso.mobile.engine.EnhanceResult
import app.sayso.mobile.engine.FakeVoiceCore
import app.sayso.mobile.engine.VoiceCore
import app.sayso.mobile.engine.VoiceHistoryEntry
import app.sayso.mobile.engine.VoiceStyle
import app.sayso.mobile.keyboard.editorFlagsFor
import app.sayso.mobile.settings.VoiceEngineChoice
import app.sayso.mobile.settings.VoiceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicePipelineTest {
    private val calls = mutableListOf<String>()
    private var reply: EnhanceResult? = EnhanceResult("Edited.", true)
    private val core = object : VoiceCore by FakeVoiceCore() {
        override fun styles() = listOf(
            VoiceStyle("raw", "Raw", "", true),
            VoiceStyle("email", "Email", "Write an email", true),
            VoiceStyle("rambling", "Rambling", "Remove repeats", true),
        )

        override fun postProcess(raw: String, textBeforeCursor: String, textAfterCursor: String, mode: DictationMode): String {
            calls.add(mode.name)
            if (raw == "new paragraph") return "\n\n"
            if (raw == "um" && mode == DictationMode.RAMBLER) return ""
            return if (mode == DictationMode.RAMBLER) " local " else " standard "
        }

        override fun enhance(styleId: String, text: String, cloud: CloudConfig, timeoutMs: Int): EnhanceResult {
            calls.add("$styleId:$timeoutMs:$text")
            return reply ?: error("timeout")
        }

        override fun recordHistory(entry: VoiceHistoryEntry, sensitive: Boolean) {
            calls.add("history:${entry.finalText}")
        }
    }
    private val open = VoicePolicy(false)
    private val cloud = CloudConfig(styleProvider = CloudStyleProvider.OPENAI, styleApiKey = "k")
    private val rambler = VoiceSettings(dictationMode = DictationMode.RAMBLER, cloud = cloud)
    private val entry = VoiceHistoryEntry(0, 1, 2, "local", "raw", "spoken", "inserted")

    @Test
    fun preserveFormattingOnlyCommandsAndEmptyCleanup() {
        val pipeline = VoicePipeline(core, rambler, open)
        assertEquals("\n\n", pipeline.local("new paragraph", "one", "two"))
        assertEquals("", pipeline.local("um", "", ""))
    }

    @Test
    fun standardNeverEnhancesAndRecordsOnce() {
        val pipeline = VoicePipeline(core, VoiceSettings(styleId = "email", cloud = cloud), open)
        assertNull(pipeline.style)
        val text = pipeline.local("spoken", "", "")
        assertEquals(" standard ", text)
        assertNull(pipeline.enhance(text))
        val undo = VoiceUndo()
        pipeline.record(entry, undo) { calls.add("count") }
        assertEquals("inserted", undo.inserted)
        assertEquals(listOf("STANDARD", "history:inserted", "count"), calls)
    }

    @Test
    fun ramblerPicksRamblingUnlessAnotherPromptWasChosen() {
        for (id in listOf(rambler.styleId, "raw", "deleted", "email")) {
            val pipeline = VoicePipeline(core, rambler.copy(styleId = id), open)
            assertEquals(" Edited. ", pipeline.enhance(" standard "))
            val expected = if (id == "email") "email" else "rambling"
            assertEquals("$expected:3000:standard", calls.last())
        }
    }

    @Test
    fun failureTimeoutAndBlankReplyKeepTheLocalRamblerText() {
        val pipeline = VoicePipeline(core, rambler, open)
        for (result in listOf(null, EnhanceResult("original", false, "timeout"), EnhanceResult(" ", true))) {
            reply = result
            val local = pipeline.local("spoken", "", "")
            assertEquals(" local ", pipeline.enhance(" standard ") ?: local)
        }
        assertEquals(3, calls.count { it == "rambling:3000:standard" })
    }

    @Test
    fun missingProviderOrCredentialsRunsOffline() {
        for (config in listOf(CloudConfig.OFF, cloud.copy(styleApiKey = ""))) {
            val pipeline = VoicePipeline(core, rambler.copy(cloud = config), open)
            assertNull(pipeline.style)
            assertNull(pipeline.enhance("spoken"))
            assertEquals(" local ", pipeline.local("spoken", "", ""))
        }
        assertEquals(listOf("RAMBLER", "RAMBLER"), calls)
    }

    @Test
    fun privateFieldsAllowOnlyOfflineRecognitionAndLeaveNoHistoryUndoOrTelemetry() {
        val text = InputType.TYPE_CLASS_TEXT
        for (flags in listOf(
            editorFlagsFor(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
            editorFlagsFor(text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0),
            editorFlagsFor(text or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0),
            editorFlagsFor(text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0),
            editorFlagsFor(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0),
        )) {
            val policy = VoicePolicy.forEditor(flags)
            assertFalse(policy.systemAllowed(onDevice = false))
            assertTrue(policy.systemAllowed(onDevice = true))
            val availability = EngineAvailability(false, policy.systemAllowed(onDevice = false), true)
            assertTrue(planEngines(VoiceEngineChoice.CLOUD, availability, policy).isEmpty())
            for (mode in DictationMode.entries) {
                calls.clear()
                val pipeline = VoicePipeline(core, rambler.copy(dictationMode = mode), policy)
                assertEquals(CloudConfig.OFF, pipeline.cloud)
                assertNull(pipeline.style)
                assertNull(pipeline.enhance(pipeline.local("private", "", "")))
                val undo = VoiceUndo()
                pipeline.record(entry, undo) { calls.add("count") }
                assertNull(undo.inserted)
                assertEquals(listOf(mode.name), calls)
            }
        }
    }
}
