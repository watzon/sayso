package app.sayso.mobile.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.sayso.mobile.asr.AsrModel
import app.sayso.mobile.asr.AsrClient
import app.sayso.mobile.asr.LOCAL_ASR_BUILT
import app.sayso.mobile.asr.ModelManager
import app.sayso.mobile.asr.ModelOnDisk
import app.sayso.mobile.engine.CloudConfig
import app.sayso.mobile.engine.EditorFlags
import app.sayso.mobile.engine.VoiceCore
import app.sayso.mobile.engine.VoiceHistoryEntry
import app.sayso.mobile.engine.DictationMode
import app.sayso.mobile.engine.createVoiceCore
import app.sayso.mobile.keyboard.ImeAction
import app.sayso.mobile.settings.VoiceSettings
import app.sayso.mobile.settings.VoiceSettingsStore
import app.sayso.mobile.telemetry.Telemetry
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** One VoiceCore for the app process, shared by the keyboard and the companion app. */
object SaysoVoiceCore {
    private var core: VoiceCore? = null

    fun get(context: Context): VoiceCore =
        core ?: createVoiceCore(context.applicationContext).also { core = it }
}

/** What the controller needs from the keyboard. Called on the main thread. */
interface VoiceHost {
    fun textBeforeCursor(length: Int): String
    fun textAfterCursor(length: Int): String

    /** Inserts at the cursor through the keyboard's editor session. */
    fun insertDictation(text: String)

    fun onDictation(raw: String, text: String) {}

    /** Deletes [length] characters before the cursor. */
    fun deleteBeforeCursor(length: Int)

    /** Replace a verified fallback in one editor batch. */
    fun replaceDictation(length: Int, text: String) {
        deleteBeforeCursor(length)
        insertDictation(text)
    }

    /** Runs the field's action (send, search, go). */
    fun performEditorAction()

    /** Opens the companion app to ask for the microphone. */
    fun requestMicPermission()

    /** The voice state, level, or undo changed. */
    fun onVoiceChanged()
}

/**
 * Runs dictations in the keyboard: the microphone, audio focus, the three
 * engines with fallback, the text pipeline, history, undo, and hands-free.
 *
 * Engines: local sherpa-onnx in the :asr process (A), Android's
 * SpeechRecognizer (B), and cloud transcription through VoiceCore (C), in
 * the order [planEngines] gives. Main thread only, except the background
 * [worker] for network calls, whose results come back through [main].
 */
class VoiceController(context: Context, private val host: VoiceHost) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "sayso-voice") }
    private val settingsStore = VoiceSettingsStore(context)
    private val models = ModelManager.forApp(context)
    private val core: VoiceCore = SaysoVoiceCore.get(context)
    private val telemetry = Telemetry.get(context)

    val machine = VoiceMachine()
    val undo = VoiceUndo()

    /** 0..1, the loudness of the latest audio, for the waveform. */
    var level = 0f
        private set
    var handsFree = false
        private set

    private var settings = VoiceSettings()
    private var policy = VoicePolicy(sensitive = false)
    private var imeAction = ImeAction.NEWLINE
    private var plan: List<VoiceEngine> = emptyList()
    private var active: AsrModel? = null
    private var streamingToAsr = false
    private var sendAfterInsert = false
    private val buffer = PcmBuffer(maxSamples = (VoiceMachine.MAX_RECORDING_MS / 1000 * Pcm.SAMPLE_RATE).toInt())

    /** After the :asr process dies, the local engine is skipped until this time. */
    private var localBrokenUntilMs = 0L

    private val focus = DictationAudioFocus(context) { done() }
    private var capture: AudioCapture? = null
    private var cloudJob: Future<*>? = null
    private var styleTimeout: Runnable? = null
    private var system: SystemRecognizer? = null

    private val asr = AsrClient(context, object : AsrClient.Listener {
        override fun onAsrFinal(session: Int, text: String) {
            onTranscript(session, text)
        }

        override fun onAsrError(session: Int, message: String, processDied: Boolean) = onLocalFailed(session, message)
    })

    private val finalTimeout = Runnable {
        val s = machine.state as? VoiceState.Finishing ?: return@Runnable
        if (!s.styling) fail(s.session, "The on-device engine took too long")
    }

    val engineLabel: String
        get() = when (val s = machine.state) {
            is VoiceState.Listening -> s.engine.label
            is VoiceState.Finishing -> s.engine.label
            else -> ""
        }

    var styleLabel = ""
        private set

    val mode get() = settings.dictationMode

    fun loadMode() {
        if (!machine.active) settings = settingsStore.load()
    }

    fun selectMode(next: DictationMode) {
        if (machine.state is VoiceState.Finishing) return
        settings = settings.copy(dictationMode = next)
        settingsStore.update { it.copy(dictationMode = next) }
        host.onVoiceChanged()
    }

    fun switchMode() {
        if (machine.state !is VoiceState.Listening) return
        val next = if (mode == DictationMode.STANDARD) DictationMode.RAMBLER else DictationMode.STANDARD
        selectMode(next)
    }

    /** Done sends: hands-free is on and the field has an action. */
    val doneSends: Boolean get() = handsFree && handsFreeSends(imeAction)

    private fun now() = SystemClock.elapsedRealtime()

    /** The mic button: starts a dictation, or finishes the one that is listening. */
    fun micTapped(flags: EditorFlags, action: ImeAction) {
        when (machine.state) {
            is VoiceState.Listening -> return done()
            is VoiceState.Finishing -> return
            else -> {}
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            host.requestMicPermission()
            return
        }
        settings = settingsStore.load()
        policy = VoicePolicy.forEditor(flags)
        handsFree = settings.handsFree && !policy.sensitive
        imeAction = action
        machine.cancel()
        begin()
    }

    private fun begin() {
        clearInsertion()
        // Only Done sends; a dictation the system recognizer ends by itself does not.
        sendAfterInsert = false
        styleLabel = ""
        active = models.activeModel()
        val available = EngineAvailability(
            local = LOCAL_ASR_BUILT && active != null && now() >= localBrokenUntilMs,
            system = SystemRecognizer.available(context, policy),
            cloud = settings.cloudAsrConfigured,
        )
        plan = planEngines(settings.engine, available, policy)
        val engine = plan.firstOrNull()
        if (engine == null) {
            machine.refuse("No speech recognizer on this device. Download a model in the Sayso app.")
            host.onVoiceChanged()
            return
        }
        val session = machine.start(engine, now()) ?: return
        focus.request()
        startEngine(session, engine)
        host.onVoiceChanged()
    }

    private fun startEngine(session: Int, engine: VoiceEngine) {
        level = 0f
        buffer.clear()
        streamingToAsr = false
        when (engine) {
            VoiceEngine.LOCAL, VoiceEngine.CLOUD -> {
                val mic = AudioCapture(
                    onChunk = { pcm, lvl -> main.post { if (isCurrent(session)) onChunk(pcm, lvl) } },
                    onError = { main.post { if (isCurrent(session)) fail(session, "The microphone stopped") } },
                )
                capture = mic
                if (!mic.start()) return onMicUnavailable(session, engine)
                // Cloud also streams to the local engine when there is one, as its fallback.
                val model = active
                if (model != null && (engine == VoiceEngine.LOCAL || VoiceEngine.LOCAL in plan)) {
                    streamingToAsr = true
                    asr.start(session, ModelOnDisk(model, models.modelDir(model)))
                }
            }
            VoiceEngine.SYSTEM -> startSystem(session)
        }
    }

    private fun startSystem(session: Int) {
        system?.cancel()
        system = SystemRecognizer(
            context,
            onLevel = { if (isCurrent(session)) setLevel(it) },
            onPartial = { if (machine.partial(session, it)) host.onVoiceChanged() },
            onFinal = { focus.abandon(); onTranscript(session, it) },
            onError = { fail(session, it) },
        ).also { it.start(policy) }
    }

    private fun isCurrent(session: Int) = (machine.state as? VoiceState.Listening)?.session == session

    private fun setLevel(value: Float) {
        level = value
        host.onVoiceChanged()
    }

    private fun onChunk(pcm: ShortArray, lvl: Float) {
        val s = machine.state as? VoiceState.Listening ?: return
        if (s.engine == VoiceEngine.SYSTEM) return
        setLevel(lvl)
        val fits = buffer.append(pcm)
        if (streamingToAsr) asr.audio(s.session, pcm)
        if (!fits || machine.shouldAutoStop(now())) done()
    }

    /** The microphone did not open: let the system recognizer try, it opens the microphone its own way. */
    private fun onMicUnavailable(session: Int, failed: VoiceEngine) {
        if (VoiceEngine.SYSTEM in plan && failed != VoiceEngine.SYSTEM) {
            val next = machine.switchEngine(session, VoiceEngine.SYSTEM, now(), "Using the system recognizer") ?: return
            startSystem(next)
        } else {
            fail(session, "The microphone is in use")
        }
    }

    /** Done (✓): stop recording and get the final text. */
    fun done() {
        val s = machine.state as? VoiceState.Listening ?: return
        if (!machine.stop(s.session, now())) return
        sendAfterInsert = doneSends
        focus.abandon()
        when (s.engine) {
            VoiceEngine.LOCAL -> {
                capture?.stop()
                asr.finish(s.session)
                main.postDelayed(finalTimeout, FINAL_TIMEOUT_MS + Pcm.durationMs(buffer.size))
            }
            VoiceEngine.CLOUD -> {
                capture?.stop()
                transcribeInCloud(s.session, buffer.toShortArray(), policy.cloudConfig(settings))
            }
            VoiceEngine.SYSTEM -> system?.stop()
        }
        host.onVoiceChanged()
    }

    private fun transcribeInCloud(session: Int, pcm: ShortArray, cloud: CloudConfig) {
        cloudJob = worker.submit {
            val text = runCatching { core.transcribeCloud(pcm, cloud) }.getOrNull()
            main.post {
                if ((machine.state as? VoiceState.Finishing)?.session != session) return@post
                when {
                    !text.isNullOrBlank() -> {
                        if (streamingToAsr) asr.cancel(session)
                        onTranscript(session, text)
                    }
                    streamingToAsr -> {
                        // The local engine heard the same audio: let it give the text.
                        asr.finish(session)
                        main.postDelayed(finalTimeout, FINAL_TIMEOUT_MS + Pcm.durationMs(pcm.size))
                    }
                    else -> fail(session, "Cloud transcription failed")
                }
            }
        }
    }

    private fun onLocalFailed(session: Int, message: String) {
        val current = machine.state
        if (!isCurrent(session) && (current as? VoiceState.Finishing)?.session != session) return
        localBrokenUntilMs = now() + LOCAL_RETRY_MS
        streamingToAsr = false
        when (val s = machine.state) {
            is VoiceState.Listening -> {
                if (s.session != session) return
                if (s.engine == VoiceEngine.CLOUD) return // the local engine was only the fallback
                val next = fallbackAfter(VoiceEngine.LOCAL, plan)
                if (next == VoiceEngine.SYSTEM) {
                    // SpeechRecognizer records the microphone itself: release ours first.
                    capture?.stop()
                    val n = machine.switchEngine(session, VoiceEngine.SYSTEM, now(), "$message. Using the system recognizer.") ?: return
                    startSystem(n)
                    host.onVoiceChanged()
                } else {
                    fail(session, message)
                }
            }
            is VoiceState.Finishing -> if (s.session == session) fail(session, "$message. Try again.")
            else -> {}
        }
    }

    /** The raw transcript is in: post-process, style, insert. */
    private fun onTranscript(session: Int, raw: String) {
        if (raw.isBlank()) {
            fail(session, "Didn't catch that")
            return
        }
        if (!machine.transcribed(session, now())) return
        main.removeCallbacks(finalTimeout)
        buffer.clear()
        val state = machine.state as VoiceState.Finishing
        val pipeline = VoicePipeline(core, settings, policy)
        val before = if (policy.sensitive) "" else host.textBeforeCursor(CONTEXT)
        val after = if (policy.sensitive) "" else host.textAfterCursor(CONTEXT)
        val local = pipeline.local(raw, before, after)
        if (local.isEmpty()) {
            fail(session, "Didn't catch that")
            return
        }
        val style = pipeline.style
        val transcript = if (style != null && local.isNotBlank()) {
            core.postProcess(raw, before, after, DictationMode.STANDARD)
        } else null
        fun finish(enhanced: String?) {
            if (!machine.complete(session)) return
            cancelCloud()
            val text = enhanced ?: local
            asr.idle()
            if (!policy.sensitive) host.onDictation(raw, text)
            host.insertDictation(text)
            val record = VoiceHistoryEntry(
                timestampMs = System.currentTimeMillis(),
                durationMs = state.stoppedAtMs - state.startedAtMs,
                engineId = state.engine.id,
                styleId = when {
                    enhanced != null && style != null -> style.id
                    mode == DictationMode.RAMBLER -> "rambler"
                    else -> "raw"
                },
                rawText = raw,
                finalText = text,
            )
            pipeline.record(record, undo) {
                telemetry.dictationCompleted(dictationSignal(state.engine, active?.id, pipeline.cloud, styled = enhanced != null))
            }
            if (enhanced == null && transcript != null && !handsFree && policy.cloudAllowed) {
                retry = CleanupRetry(transcript, local, state.engine)
                machine.refuse("Cleanup failed")
            }
            afterInsert()
        }
        if (style == null || transcript == null) return finish(null)
        styleLabel = style.name
        host.onVoiceChanged()
        enhance(pipeline, transcript, ::finish)
    }

    private var retry: CleanupRetry? = null
    val cleanupFailed get() = retry != null && machine.state is VoiceState.Failed

    /** An edit, field change or cursor move invalidates both the text and any pending result. */
    fun clearInsertion() {
        undo.clear()
        if (retry != null) cancel()
    }

    fun retry(flags: EditorFlags, action: ImeAction) {
        if (machine.state !is VoiceState.Failed) return
        val pending = retry ?: return micTapped(flags, action)
        fun valid() = pending.matches(VoicePolicy.forEditor(flags), undo, settingsStore.load() == settings) {
            host.textBeforeCursor(it)
        }
        if (!valid()) return clearInsertion()
        val pipeline = VoicePipeline(core, settings, policy)
        if (pipeline.style == null) return cancel()
        // Reuse the session guard for late network results, without starting audio or recording twice.
        val session = machine.start(pending.engine, now()) ?: return
        machine.transcribed(session, now())
        host.onVoiceChanged()
        enhance(pipeline, pending.transcript) { text ->
            if (!machine.complete(session)) return@enhance
            cancelCloud()
            when {
                !valid() -> undo.clear()
                text == null -> machine.refuse("Cleanup failed")
                else -> {
                    if (!policy.sensitive) host.onDictation(pending.transcript, text)
                    host.replaceDictation(pending.inserted.length, text)
                    undo.record(text)
                }
            }
            if (machine.state == VoiceState.Idle) retry = null
            host.onVoiceChanged()
        }
    }

    private fun enhance(pipeline: VoicePipeline, transcript: String, finish: (String?) -> Unit) {
        // A delayed worker or a late native response must not hold the keyboard or insert twice.
        styleTimeout = Runnable { finish(null) }.also { main.postDelayed(it, VoiceCore.DEFAULT_TIMEOUT_MS.toLong()) }
        cloudJob = worker.submit {
            val result = pipeline.enhance(transcript)
            main.post { finish(result) }
        }
    }

    private fun cancelCloud() {
        styleTimeout?.let { main.removeCallbacks(it) }
        styleTimeout = null
        cloudJob?.cancel(true)
        cloudJob = null
    }

    private fun afterInsert() {
        if (handsFree) {
            if (sendAfterInsert) {
                host.performEditorAction()
                undo.clear()
            }
            begin() // talk, send, talk
        } else {
            host.onVoiceChanged()
        }
    }

    private fun fail(session: Int, message: String) {
        if (!machine.fail(session, message)) return
        stopEverything()
        host.onVoiceChanged()
    }

    /** Cancel (×), or close the bar after an error. */
    fun cancel() {
        retry = null
        if (machine.state == VoiceState.Idle) return
        machine.cancel()
        stopEverything()
        host.onVoiceChanged()
    }

    /** The one-tap undo chip. True when it removed the dictated text. */
    fun undoLast(): Boolean {
        val text = undo.inserted ?: return false
        val action = undo.undo(host.textBeforeCursor(text.length)) ?: return false
        host.deleteBeforeCursor(action.deleteBefore)
        return true
    }

    private fun stopEverything() {
        main.removeCallbacks(finalTimeout)
        cancelCloud()
        buffer.clear()
        capture?.stop()
        system?.cancel()
        system = null
        focus.abandon()
        asr.cancelCurrent()
        streamingToAsr = false
        level = 0f
    }

    fun destroy() {
        cancel()
        asr.release()
        worker.shutdownNow()
    }

    private companion object {
        const val CONTEXT = 200
        const val FINAL_TIMEOUT_MS = 20_000L
        const val LOCAL_RETRY_MS = 5 * 60_000L
    }
}

/** Only held while the unmodified local fallback is eligible for cleanup. */
internal class CleanupRetry(val transcript: String, val inserted: String, val engine: VoiceEngine) {
    fun matches(policy: VoicePolicy, undo: VoiceUndo, sameSettings: Boolean, before: (Int) -> String): Boolean =
        policy.cloudAllowed && sameSettings && undo.inserted == inserted && before(inserted.length) == inserted
}
