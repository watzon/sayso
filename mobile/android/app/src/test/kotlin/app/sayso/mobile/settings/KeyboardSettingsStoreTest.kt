package app.sayso.mobile.settings

import android.content.SharedPreferences
import app.sayso.mobile.engine.AutocorrectMode
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSettingsStoreTest {
    @Test
    fun feedbackAndTypingSettingsSurviveReopeningTheKeyboard() {
        val values = mutableMapOf<String, Any>()
        val editor = proxy<SharedPreferences.Editor> { self, method, args ->
            when (method) {
                "putInt", "putBoolean", "putString" -> {
                    values[args[0] as String] = args[1]
                    self
                }
                "apply" -> Unit
                else -> error(method)
            }
        }
        val prefs = proxy<SharedPreferences> { _, method, args ->
            when (method) {
                "edit" -> editor
                "getInt", "getBoolean", "getString" -> values[args[0]] ?: args[1]
                else -> error(method)
            }
        }
        val store = KeyboardSettingsStore(prefs)
        assertEquals(KeyboardSettings(), store.load())
        assertTrue(store.load().emojiSuggestionsEnabled)
        assertFalse(store.load().sound)
        assertFalse(store.load().typingDiagnosticsEnabled)
        val changed = KeyboardSettings(
            emojiSuggestionsEnabled = false, haptics = false, sound = true, autocorrect = AutocorrectMode.STRICT,
            nextWordPrediction = false, doubleSpacePeriod = false, swipeTypingEnabled = false,
            numberRowEnabled = true, keyHeightDp = 56, diagnostics = true,
        )
        store.save(changed)
        assertEquals(changed, KeyboardSettingsStore(prefs).load())
        assertFalse(KeyboardSettingsStore(prefs).load().typingDiagnosticsEnabled)
        store.save(changed.copy(diagnostics = false, typingDiagnosticsEnabled = true))
        val optedIn = KeyboardSettingsStore(prefs).load()
        assertTrue(optedIn.typingDiagnosticsEnabled)
        assertFalse(optedIn.diagnostics)
        store.save(optedIn.copy(typingDiagnosticsEnabled = false))
        assertFalse(KeyboardSettingsStore(prefs).load().typingDiagnosticsEnabled)
        store.save(KeyboardSettings())
        assertEquals(KeyboardSettings(), KeyboardSettingsStore(prefs).load())
    }

    private inline fun <reified T> proxy(crossinline handle: (Any, String, Array<out Any>) -> Any?): T =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(T::class.java)) { self, method, args ->
            handle(self, method.name, args ?: emptyArray())
        } as T
}
