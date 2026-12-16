package app.sayso.mobile.ime

import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.text.InputType
import app.sayso.mobile.BuildConfig
import app.sayso.mobile.diagnostics.TypingLogs
import app.sayso.mobile.diagnostics.TypingSession
import app.sayso.mobile.diagnostics.layoutName
import android.os.SystemClock
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.doOnAttach
import app.sayso.mobile.MainActivity
import app.sayso.mobile.engine.CommitAction
import app.sayso.mobile.engine.EditorFlags
import app.sayso.mobile.engine.InputKind
import app.sayso.mobile.engine.SaysoEngine
import app.sayso.mobile.engine.TypingEngine
import app.sayso.mobile.keyboard.DoubleSpacePeriod
import app.sayso.mobile.keyboard.EditorSession
import app.sayso.mobile.keyboard.ImeAction
import app.sayso.mobile.keyboard.Key
import app.sayso.mobile.keyboard.KeyCodes
import app.sayso.mobile.keyboard.Keyboard
import app.sayso.mobile.keyboard.KeyboardMode
import app.sayso.mobile.keyboard.Shift
import app.sayso.mobile.keyboard.ShiftState
import app.sayso.mobile.keyboard.TextEditor
import app.sayso.mobile.keyboard.canSwipe
import app.sayso.mobile.keyboard.editorFlagsFor
import app.sayso.mobile.keyboard.imeActionFor
import app.sayso.mobile.keyboard.isMultiLine
import app.sayso.mobile.settings.KeyboardSettings
import app.sayso.mobile.settings.KeyboardSettingsStore
import app.sayso.mobile.telemetry.Telemetry
import app.sayso.mobile.voice.VoiceController
import app.sayso.mobile.voice.VoiceHost
import app.sayso.mobile.voice.VoiceState

class SaysoImeService : InputMethodService(), KeyboardActionListener {
    private lateinit var engine: TypingEngine
    private lateinit var settingsStore: KeyboardSettingsStore
    private var settings = KeyboardSettings()

    private lateinit var keyboardView: KeyboardView
    private lateinit var strip: SuggestionStripView
    private lateinit var diagnosticsPanel: DiagnosticsPanelView
    private lateinit var emojiPanel: EmojiPanelView
    private lateinit var searchView: EmojiSearchView
    private lateinit var emojiStore: EmojiStore
    private val emojiSearch = EmojiSearch(
        render = { searchView.showQuery(it) },
        insert = { form ->
            commitText(form)
            emojiStore.used(form)
        },
        exit = ::showEmoji,
    )
    private lateinit var topRow: View
    private lateinit var voice: VoiceController
    private var modePopup: PopupWindow? = null
    private var voiceBar: VoiceBarView? = null

    private val shift = ShiftState()
    private val doubleSpace = DoubleSpacePeriod()
    private var session: EditorSession? = null
    private var flags = editorFlagsFor(0, 0)
    private var imeAction = ImeAction.NEWLINE
    private var multiLine = false
    private var inputType = 0
    private var revertWord: String? = null

    private var diagnosticEditor: EditorInfo? = null
    private var recording: TypingSession? = null
    private var logGeneration = 0L
    private var resolvedKey: String? = null
    private val preferenceChange = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (!settingsStore.load().typingDiagnosticsEnabled) finishDiagnostics()
    }

    private fun finishDiagnostics() {
        diagnosticEditor = null
        if (recording != null && logGeneration == TypingLogs.generation) recording?.close()
        recording = null
    }

    private val log: TypingSession?
        get() {
            val info = diagnosticEditor ?: return null
            if (currentInputEditorInfo !== info || currentInputConnection == null || flags.privacy ||
                editorFlagsFor(info.inputType, info.imeOptions).privacy) {
                finishDiagnostics()
                return null
            }
            if (logGeneration != TypingLogs.generation) {
                recording = null
                logGeneration = TypingLogs.generation
            }
            if (recording == null) {
                recording = TypingSession.open(settings.typingDiagnosticsEnabled, flags, SystemClock::elapsedRealtime) {
                    TypingLogs.append(applicationContext, it)
                }
                keyboardView.keyboard?.let { startDiagnostics(it, "") }
            }
            return recording
        }

    private fun startDiagnostics(board: Keyboard, before: String) {
        val info = diagnosticEditor ?: return
        val density = resources.displayMetrics.density
        recording?.start(mapOf(
            "layout" to board.layoutName(), "widthDp" to board.width / density, "heightDp" to board.height / density,
            "keyHeightDp" to settings.keyHeightDp, "numberRow" to settings.numberRowEnabled,
            "inputType" to info.inputType, "inputClass" to (info.inputType and InputType.TYPE_MASK_CLASS),
            "variation" to (info.inputType and InputType.TYPE_MASK_VARIATION), "targetPackage" to info.packageName,
            "version" to BuildConfig.VERSION_NAME, "gitCommit" to BuildConfig.GIT_REVISION, "device" to Build.MODEL,
            "settings" to mapOf("autocorrect" to settings.autocorrect.name, "doubleSpacePeriod" to settings.doubleSpacePeriod,
                "swipe" to settings.swipeTypingEnabled, "numberRow" to settings.numberRowEnabled,
                "nextWordPrediction" to settings.nextWordPrediction),
        ), before)
    }

    private val editor = object : TextEditor {
        override fun textBeforeCursor(length: Int): String =
            currentInputConnection?.getTextBeforeCursor(length, 0)?.toString().orEmpty()

        override fun deleteBefore(length: Int) {
            currentInputConnection?.deleteSurroundingText(length, 0)
        }

        override fun insert(text: String) {
            currentInputConnection?.commitText(text, 1)
        }

        override fun batch(block: () -> Unit) {
            val ic = currentInputConnection
            ic?.beginBatchEdit()
            try {
                block()
            } finally {
                ic?.endBatchEdit()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine = SaysoEngine.get(this)
        settingsStore = KeyboardSettingsStore(this)
        getSharedPreferences("keyboard", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(preferenceChange)
        voice = VoiceController(this, voiceHost)
        Telemetry.get(this).launched()
    }

    override fun onDestroy() {
        getSharedPreferences("keyboard", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(preferenceChange)
        finishDiagnostics()
        voice.destroy()
        super.onDestroy()
    }

    private val voiceHost = object : VoiceHost {
        override fun textBeforeCursor(length: Int) = editor.textBeforeCursor(length)

        override fun textAfterCursor(length: Int): String =
            currentInputConnection?.getTextAfterCursor(length, 0)?.toString().orEmpty()

        override fun onDictation(raw: String, text: String) {
            log?.dictation(voice.mode.name.lowercase(), "inserted", raw, text)
        }

        override fun insertDictation(text: String) {
            doubleSpace.reset()
            session?.insert(text)
            resetContext()
            revertWord = null
            afterEdit()
        }

        override fun deleteBeforeCursor(length: Int) {
            session?.apply(CommitAction(length, ""))
            resetContext()
        }

        override fun replaceDictation(length: Int, text: String) {
            session?.apply(CommitAction(length, text))
            resetContext()
            afterEdit()
        }

        override fun performEditorAction() = onEnter()

        override fun requestMicPermission() {
            startActivity(
                Intent(this@SaysoImeService, MainActivity::class.java)
                    // SINGLE_TOP: an open app gets the extra in onNewIntent instead of only coming to the front.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_REQUEST_MIC, true),
            )
        }

        override fun onVoiceChanged() = showVoice()
    }

    private fun chooseMode() {
        modePopup?.dismiss()
        modePopup = showModePopup(topRow, strip.palette, voice.mode, voice::selectMode)
    }

    private fun onTool(action: StripAction) {
        when (action) {
            StripAction.SELECT, StripAction.MODE -> chooseMode()
            StripAction.EMOJI -> showEmoji(true)
            StripAction.DICTIONARY, StripAction.KEYBOARD -> {
                strip.closeTools()
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("app.sayso.mobile.destination", action.name.lowercase()))
            }
            else -> Unit
        }
    }

    override fun onCreateInputView(): View {
        keyboardView = KeyboardView(this, this)
        strip = SuggestionStripView(this, onEmoji = ::pickEmoji, onPick = ::pick, onRevert = ::revert, onMic = { voice.micTapped(flags, imeAction) })
        strip.onTool = ::onTool
        diagnosticsPanel = DiagnosticsPanelView(this)
        emojiStore = EmojiStore(this) {
            !canRecordEmoji(flags, currentInputEditorInfo?.let { editorFlagsFor(it.inputType, it.imeOptions) })
        }
        val store = emojiStore
        store.catalog {
            if (store === emojiStore && session?.emojiContext != null) refreshStrip()
        }
        emojiPanel = EmojiPanelView(
            this,
            emojiStore,
            onEmoji = ::commitText,
            onBackspace = { onBackspace() },
            onLetters = { showEmoji(false) },
            onSearch = ::openEmojiSearch,
        )
        searchView = EmojiSearchView(this, emojiStore, emojiSearch)
        val bar = VoiceBarView(
            this,
            voice,
            onCancel = voice::cancel,
            onStop = voice::done,
            onRetry = {
                log?.dictation(voice.mode.name.lowercase(), "retried")
                voice.retry(flags, imeAction)
            },
            onMode = ::chooseMode,
        )
        voiceBar = bar

        // The dictation strip covers the suggestions only; the keys stay usable below it.
        topRow = FrameLayout(this).apply {
            addView(strip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val keys = FrameLayout(this).apply {
            clipChildren = false
            addView(keyboardView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(emojiPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0))
        }
        emojiPanel.visibility = View.GONE
        searchView.visibility = View.GONE
        bar.visibility = View.GONE
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            addView(diagnosticsPanel)
            addView(topRow)
            addView(searchView)
            addView(keys)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val safe = keyboardSafeArea(insets)
            v.setPadding(safe.left, 0, safe.right, safe.bottom)
            insets
        }
        root.doOnAttach { ViewCompat.requestApplyInsets(it) }
        return root
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        finishDiagnostics()
        emojiSearch.reset()
        if (::keyboardView.isInitialized) keyboardView.cancelAllTouches()
        super.onStartInput(attribute, restarting)
    }

    override fun onFinishInput() {
        finishDiagnostics()
        super.onFinishInput()
    }

    // The keyboard may record only while it is on screen.
    override fun onFinishInputView(finishingInput: Boolean) {
        finishDiagnostics()
        keyboardView.cancelAllTouches()
        modePopup?.dismiss()
        voice.cancel()
        voice.clearInsertion()
        showEmoji(false)
        session = null
        super.onFinishInputView(finishingInput)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        finishDiagnostics()
        super.onStartInputView(info, restarting)
        // A dictation belongs to the field it started in.
        val nextFlags = editorFlagsFor(info.inputType, info.imeOptions)
        if (!restarting || flags.privacy != nextFlags.privacy) {
            keyboardView.cancelAllTouches()
            voice.cancel()
        }
        modePopup?.dismiss()
        strip.closeTools()
        voice.clearInsertion()
        voice.loadMode()
        settings = settingsStore.load()
        inputType = info.inputType
        flags = nextFlags
        imeAction = imeActionFor(info.imeOptions)
        multiLine = isMultiLine(info.inputType)
        engine.setEditorFlags(flags)
        engine.setPreferences(settings.enginePreferences())

        applyPalette(KeyboardPalette.forUiMode(resources.configuration.uiMode))
        keyboardView.hapticsEnabled = settings.haptics
        keyboardView.keyHeightDp = settings.keyHeightDp
        keyboardView.soundEnabled = settings.sound
        keyboardView.numberRowEnabled = settings.numberRowEnabled
        doubleSpace.enabled = settings.doubleSpacePeriod
        keyboardView.enterLabel = imeAction.label
        diagnosticsPanel.visibility = if (settings.diagnostics) View.VISIBLE else View.GONE
        if (!settings.diagnostics) keyboardView.diagnostics = null
        showEmoji(false)
        keyboardView.mode = initialMode(flags)

        session = EditorSession(editor, info.initialSelStart.coerceAtLeast(0))
        val before = editor.textBeforeCursor(CONTEXT_LENGTH)
        engine.setContext(before)
        session?.resetEmojiContext(before.takeIf { suggestEmoji })
        if (settings.typingDiagnosticsEnabled && !flags.privacy && info.inputType != InputType.TYPE_NULL) {
            diagnosticEditor = info
            logGeneration = TypingLogs.generation
            log?.move(before)
        }
        shift.reset()
        revertWord = null
        afterEdit()
    }

    private val suggestEmoji get() = settings.emojiSuggestionsEnabled && flags.suggestionsAllowed && !flags.privacy

    private fun resetContext() {
        val before = editor.textBeforeCursor(CONTEXT_LENGTH)
        engine.setContext(before)
        session?.resetEmojiContext(before.takeIf { suggestEmoji })
        log?.move(before)
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        val s = session ?: return
        if (!s.movedExternally(newSelStart, newSelEnd)) return
        s.resetCursor(newSelStart)
        doubleSpace.reset()
        resetContext()
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    private fun initialMode(flags: EditorFlags) = when (flags.inputKind) {
        InputKind.NUMBER, InputKind.PHONE -> KeyboardMode.SYMBOLS
        else -> KeyboardMode.LETTERS
    }

    private fun applyPalette(palette: KeyboardPalette) {
        keyboardView.palette = palette
        strip.palette = palette
        diagnosticsPanel.palette = palette
        emojiPanel.palette = palette
        searchView.palette = palette
        voiceBar?.palette = palette
        (keyboardView.parent?.parent as? View)?.setBackgroundColor(palette.ground)
        // The system draws the keyboard's navigation buttons over that ground.
        window?.window?.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightNavigationBars = !palette.dark }
    }

    // KeyboardActionListener

    override fun onTap(key: Key, x: Float, y: Float, perform: () -> Unit) {
        val active = log
        val board = keyboardView.keyboard
        if (active == null || board == null || emojiSearching) return perform()
        val before = active.composing()
        val state = shift.state
        resolvedKey = null
        perform()
        if (active === log) active.tap(board, resources.displayMetrics.density, key, x, y, state, before, resolvedKey)
        resolvedKey = null
    }

    override fun onLetter(key: Key, x: Float, y: Float, timeMs: Long) {
        if (emojiSearching) return emojiSearch.type(key.spec.label)
        val code = engine.onTouch(x, y, timeMs, shift.isUpperCase)
        if (code == TypingEngine.NO_KEY) return
        val char = code.toChar()
        doubleSpace.reset()
        val text = (if (shift.isUpperCase) char.uppercaseChar() else char).toString()
        session?.insert(text)
        log?.let {
            resolvedKey = text
            it.text(CommitAction(0, text))
        }
        shift.onLetter()
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    override fun onSwipe(trace: FloatArray, pointCount: Int) {
        val s = session ?: return
        if (!settings.canSwipe(flags, emojiSearching)) return
        val action = engine.onSwipe(trace, pointCount, shift.isUpperCase)
        val board = keyboardView.keyboard
        if (action.text.isEmpty() && action.deleteBefore == 0) {
            if (board != null) log?.swipe(board, trace, pointCount, action)
            return
        }
        s.apply(action)
        doubleSpace.reset()
        shift.onLetter()
        revertWord = null
        voice.clearInsertion()
        afterEdit()
        if (board != null) log?.swipe(board, trace, pointCount, action)
    }

    override fun onText(text: String, accent: Boolean) {
        if (emojiSearching) return emojiSearch.type(text)
        commitText(text, accent)
    }

    /** Types [text] into the editor: a key's text, or an emoji. */
    private fun commitText(text: String, accent: Boolean = false) {
        doubleSpace.reset()
        if (text.length == 1 && text[0] in SEPARATORS) {
            commitSeparator(text[0])
            return
        }
        val action = engine.onText(text)
        session?.apply(action)
        log?.let {
            resolvedKey = text
            if (text.any { c -> c.isLetterOrDigit() || c == '\'' }) it.text(action, accent)
            else it.separator(action, text.last())
        }
        if (text.any { it.isLetter() }) shift.onLetter()
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    override fun onSpace() {
        if (emojiSearching) return emojiSearch.type(" ")
        val s = session ?: return
        val period = doubleSpace.onSpace(editor.textBeforeCursor(2), SystemClock.uptimeMillis(), flags.inputKind == InputKind.TEXT)
        if (period == null) {
            commitSeparator(' ')
            return
        }
        s.apply(period)
        log?.doubleSpace(period)
        engine.setContext(editor.textBeforeCursor(CONTEXT_LENGTH))
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    override fun onSpaceLongPress() {
        if (emojiSearching) return
        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
    }

    override fun onBackspace(repeated: Boolean) {
        if (emojiSearching) return emojiSearch.deleteChar()
        val s = session ?: return
        val selected = currentInputConnection?.getSelectedText(0)
        val period = if (selected.isNullOrEmpty()) doubleSpace.onBackspace(editor.textBeforeCursor(2)) else null
        doubleSpace.reset()
        val active = log
        var deleted = ""
        var restored = ""
        var kind = if (repeated) "repeat_delete" else "delete_char"
        val capture: ((String) -> Unit)? = if (active != null) ({ deleted = it }) else null
        val emoji = if (selected.isNullOrEmpty()) s.undoEmoji() else null
        if (emoji != null) {
            deleted = emoji
            engine.setContext(editor.textBeforeCursor(CONTEXT_LENGTH))
        } else if (period != null) {
            s.apply(period, capture)
            restored = period.text
            kind = "undo_double_space"
            engine.setContext(editor.textBeforeCursor(CONTEXT_LENGTH))
        } else if (!selected.isNullOrEmpty()) {
            if (active != null) deleted = selected.takeLast(64).toString()
            currentInputConnection?.commitText("", 1)
            val before = editor.textBeforeCursor(CONTEXT_LENGTH)
            engine.setContext(before)
            if (s.emojiContext != null) s.resetEmojiContext(before)
        } else {
            // Right after an autocorrect the engine restores what was typed, without the separator.
            val action = engine.onBackspace()
            when {
                action != null -> {
                    s.apply(action, capture)
                    kind = if (action.text.isEmpty()) "undo_swipe" else "undo_auto_correct"
                    restored = action.text
                }
                !s.deleteCharBefore(capture) -> sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
        }
        if (active != null && active === log) active.backspace(kind, deleted, restored, selection = !selected.isNullOrEmpty())
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    override fun onDeleteWord() {
        if (emojiSearching) return emojiSearch.clear()
        doubleSpace.reset()
        var deleted = ""
        session?.deleteWordBefore { deleted = it }
        log?.backspace("delete_word", deleted)
        engine.setContext(editor.textBeforeCursor(CONTEXT_LENGTH))
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    override fun onCursorMove(steps: Int) {
        if (emojiSearching) return
        doubleSpace.reset()
        voice.clearInsertion()
        refreshStrip()
        val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(code) }
    }

    override fun onSpecialKey(code: Int, timeMs: Long) {
        if (emojiSearching) {
            when (code) {
                KeyCodes.ENTER, KeyCodes.LETTERS -> emojiSearch.close(false)
                KeyCodes.EMOJI -> emojiSearch.close(true)
                KeyCodes.SYMBOLS -> keyboardView.mode = KeyboardMode.SYMBOLS
                KeyCodes.SYMBOLS_MORE -> keyboardView.mode = KeyboardMode.SYMBOLS_MORE
                KeyCodes.SHIFT -> Unit // Search is case insensitive; preserve the host shift state.
            }
            return
        }
        doubleSpace.reset()
        when (code) {
            KeyCodes.SHIFT -> {
                shift.onShiftTap(timeMs)
                keyboardView.shift = shift.state
            }
            KeyCodes.SYMBOLS -> keyboardView.mode = KeyboardMode.SYMBOLS
            KeyCodes.SYMBOLS_MORE -> keyboardView.mode = KeyboardMode.SYMBOLS_MORE
            KeyCodes.LETTERS -> {
                keyboardView.mode = KeyboardMode.LETTERS
                afterEdit()
            }
            KeyCodes.EMOJI -> showEmoji(true)
            KeyCodes.ENTER -> onEnter()
        }
    }

    override fun onKeyboardLaidOut(keyboard: Keyboard) {
        log?.let { startDiagnostics(keyboard, it.context) }
        if (keyboard.mode == KeyboardMode.LETTERS) engine.setLayout(keyboard.engineLayout())
        if (settings.diagnostics) refreshStrip()
    }

    private fun onEnter() {
        voice.clearInsertion()
        refreshStrip()
        if (imeAction != ImeAction.NEWLINE || !multiLine) log?.separator(CommitAction(0, ""), '\n')
        when {
            imeAction != ImeAction.NEWLINE -> currentInputConnection?.performEditorAction(imeAction.editorAction)
            multiLine -> commitSeparator('\n')
            else -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
        if (imeAction != ImeAction.NEWLINE || !multiLine) resetContext()
    }

    private fun commitSeparator(char: Char) {
        val action = engine.onSpaceOrPunct(char)
        session?.apply(action)
        log?.separator(action, char)
        revertWord = if (action.wasAutocorrect) action.original else null
        voice.clearInsertion()
        afterEdit()
    }

    private fun pickEmoji(form: String) {
        val s = session ?: return
        val connection = currentInputConnection ?: return
        if (!suggestEmoji || emojiSearching || !connection.getSelectedText(0).isNullOrEmpty()) return
        val action = s.acceptEmoji(form) ?: return
        doubleSpace.reset()
        engine.setContext(editor.textBeforeCursor(CONTEXT_LENGTH))
        log?.pick(action, 2)
        emojiStore.used(form)
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    private fun pick(index: Int) {
        doubleSpace.reset()
        val action = engine.pickSuggestion(index)
        session?.apply(action)
        log?.pick(action, index)
        revertWord = null
        voice.clearInsertion()
        afterEdit()
    }

    private fun revert() {
        doubleSpace.reset()
        if (voice.undo.inserted != null) {
            if (voice.undoLast()) log?.dictation(voice.mode.name.lowercase(), "reverted")
            afterEdit()
            return
        }
        val action = engine.revertLastAutocorrect() ?: return
        var deleted = ""
        session?.apply(action) { deleted = it }
        log?.backspace("undo_auto_correct", deleted, action.text)
        revertWord = null
        afterEdit()
    }

    /** Emoji search above the letter keys; they type into the search until it closes. */
    private fun openEmojiSearch() {
        voice.cancel()
        showEmoji(false)
        keyboardView.mode = KeyboardMode.LETTERS
        topRow.visibility = View.GONE
        keyboardView.enterLabel = ImeAction.DONE.label
        keyboardView.shift = Shift.OFF
        emojiSearch.open()
        searchView.visibility = View.VISIBLE
        keyboardView.swipeTypingEnabled = false
    }

    /** Shows the dictation strip over the suggestions while a dictation runs or its error shows. */
    private fun showVoice() {
        val bar = voiceBar ?: return
        if (voice.machine.state != VoiceState.Idle) topRow.visibility = View.VISIBLE
        bar.visibility = if (voice.machine.state != VoiceState.Idle) View.VISIBLE else View.GONE
        bar.invalidate()
        if (voice.machine.state !is VoiceState.Listening) modePopup?.dismiss()
        if (!voice.machine.active) refreshStrip()
    }

    private val emojiSearching get() = emojiSearch.active

    // Consume the matching up event (and repeats) even if Enter or Back closed search.
    private val searchKeys = mutableSetOf<Int>()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.repeatCount > 0 && keyCode in searchKeys && !emojiSearching) return true
        if (event.repeatCount == 0) searchKeys.remove(keyCode)
        if (emojiSearching && (event.isPrintingKey || !event.isSystem || keyCode == KeyEvent.KEYCODE_BACK)) {
            searchKeys.add(keyCode)
            return emojiSearch.hardwareKey(keyCode, event.unicodeChar)
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        searchKeys.remove(keyCode) || super.onKeyUp(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, count: Int, event: KeyEvent): Boolean =
        emojiSearching || super.onKeyMultiple(keyCode, count, event)

    /**
     * The emoji grid in place of the keys, and of the suggestion strip too
     * unless a dictation shows there. Closes emoji search either way.
     */
    private fun showEmoji(show: Boolean) {
        keyboardView.cancelAllTouches()
        emojiSearch.reset()
        if (searchView.visibility == View.VISIBLE) {
            keyboardView.mode = KeyboardMode.LETTERS
            keyboardView.enterLabel = imeAction.label
            keyboardView.shift = shift.state
        }
        searchView.visibility = View.GONE
        keyboardView.swipeTypingEnabled = settings.canSwipe(flags, emojiSearching)
        val coverStrip = show && voice.machine.state == VoiceState.Idle
        if (show) {
            strip.closeTools()
            val stripHeight = if (coverStrip) topRow.height else 0
            // The panel needs space for its controls, heading and four rows of recents.
            val panelHeight = (336 * resources.displayMetrics.density).toInt()
            emojiPanel.layoutParams = emojiPanel.layoutParams.apply {
                height = maxOf(keyboardView.height + stripHeight, panelHeight)
            }
            emojiPanel.open()
        }
        topRow.visibility = if (coverStrip) View.GONE else View.VISIBLE
        emojiPanel.visibility = if (show) View.VISIBLE else View.GONE
        keyboardView.visibility = if (show) View.INVISIBLE else View.VISIBLE
    }

    private fun afterEdit() {
        if (flags.autoCapitalize && keyboardView.mode == KeyboardMode.LETTERS) {
            val caps = (currentInputConnection?.getCursorCapsMode(inputType) ?: 0) != 0
            shift.onCapsMode(caps)
        }
        if (!emojiSearching) keyboardView.shift = shift.state
        refreshStrip()
    }

    private fun refreshStrip() {
        strip.mode = voice.mode
        val suggestions = engine.suggestions()
        log?.candidates = suggestions
        val emoji = session?.emojiContext?.let { emojiStore.suggestions?.match(it, suggestions, emojiStore.tones) }
        strip.show(suggestions, revertWord, inserted = voice.undo.inserted != null, emoji = emoji)
        if (settings.diagnostics) {
            val d = engine.diagnostics()
            keyboardView.diagnostics = d
            diagnosticsPanel.show(d)
        }
    }

    private companion object {
        const val CONTEXT_LENGTH = 64
        val SEPARATORS = setOf(' ', '.', ',', '!', '?', ';', ':', ')', '"', '\n')
    }
}
