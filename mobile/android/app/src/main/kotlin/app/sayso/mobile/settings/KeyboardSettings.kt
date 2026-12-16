package app.sayso.mobile.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.sayso.mobile.engine.AutocorrectMode
import app.sayso.mobile.engine.EnginePreferences

data class KeyboardSettings(
    val haptics: Boolean = true,
    val autocorrect: AutocorrectMode = AutocorrectMode.NORMAL,
    val nextWordPrediction: Boolean = true,
    /** Two quick spaces after a word type ". ". */
    val doubleSpacePeriod: Boolean = true,
    val swipeTypingEnabled: Boolean = true,
    val numberRowEnabled: Boolean = false,
    val keyHeightDp: Int = 48,
    val sound: Boolean = false,
    val diagnostics: Boolean = false,
    val emojiSuggestionsEnabled: Boolean = true,
    val typingDiagnosticsEnabled: Boolean = false,
) {
    fun enginePreferences() = EnginePreferences(autocorrect, nextWordPrediction)
}

/** Settings written by the companion app and read by the keyboard each time it opens. */
class KeyboardSettingsStore internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("keyboard", Context.MODE_PRIVATE))

    fun load(): KeyboardSettings {
        val defaults = KeyboardSettings()
        return KeyboardSettings(
            haptics = prefs.getBoolean(HAPTICS, defaults.haptics),
            keyHeightDp = prefs.getInt(KEY_HEIGHT, defaults.keyHeightDp).coerceIn(40, 56),
            sound = prefs.getBoolean(SOUND, defaults.sound),
            autocorrect = enumOr(prefs.getString(AUTOCORRECT, null), defaults.autocorrect),
            emojiSuggestionsEnabled = prefs.getBoolean(EMOJI, defaults.emojiSuggestionsEnabled),
            nextWordPrediction = prefs.getBoolean(NEXT_WORD, defaults.nextWordPrediction),
            doubleSpacePeriod = prefs.getBoolean(DOUBLE_SPACE_PERIOD, defaults.doubleSpacePeriod),
            swipeTypingEnabled = prefs.getBoolean(SWIPE_TYPING, defaults.swipeTypingEnabled),
            numberRowEnabled = prefs.getBoolean(NUMBER_ROW, defaults.numberRowEnabled),
            diagnostics = prefs.getBoolean(DIAGNOSTICS, defaults.diagnostics),
            typingDiagnosticsEnabled = prefs.getBoolean(TYPING_DIAGNOSTICS, defaults.typingDiagnosticsEnabled),
        )
    }

    fun save(settings: KeyboardSettings) {
        prefs.edit {
            putBoolean(HAPTICS, settings.haptics)
            putInt(KEY_HEIGHT, settings.keyHeightDp)
            putBoolean(SOUND, settings.sound)
            putString(AUTOCORRECT, settings.autocorrect.name)
            putBoolean(EMOJI, settings.emojiSuggestionsEnabled)
            putBoolean(NEXT_WORD, settings.nextWordPrediction)
            putBoolean(DOUBLE_SPACE_PERIOD, settings.doubleSpacePeriod)
            putBoolean(SWIPE_TYPING, settings.swipeTypingEnabled)
            putBoolean(NUMBER_ROW, settings.numberRowEnabled)
            putBoolean(DIAGNOSTICS, settings.diagnostics)
            putBoolean(TYPING_DIAGNOSTICS, settings.typingDiagnosticsEnabled)
        }
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val HAPTICS = "haptics"
        const val KEY_HEIGHT = "key_height_dp"
        const val SOUND = "sound"
        const val AUTOCORRECT = "autocorrect"
        const val EMOJI = "emoji_suggestions_enabled"
        const val NEXT_WORD = "next_word_prediction"
        const val DOUBLE_SPACE_PERIOD = "double_space_period"
        const val SWIPE_TYPING = "swipe_typing"
        const val NUMBER_ROW = "number_row"
        const val DIAGNOSTICS = "developer_diagnostics"
        const val TYPING_DIAGNOSTICS = "typing_diagnostics_enabled"
    }
}
