package app.sayso.mobile.ui

import app.sayso.mobile.engine.CloudAsrProvider
import app.sayso.mobile.engine.CloudConfig
import app.sayso.mobile.engine.CloudStyleProvider
import app.sayso.mobile.engine.FakeTypingEngine
import app.sayso.mobile.engine.Replacement
import app.sayso.mobile.engine.VoiceStyle
import app.sayso.mobile.settings.VoiceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionTest {
    private val clean = VoiceStyle("clean", "Clean", "Clean up", true)
    private val styles = listOf(clean, clean.copy(id = "raw"), clean.copy(prompt = " "))

    @Test
    fun noStylePickerForSpeechOnlyOrIncompleteHostedProviders() {
        val speech = CloudConfig(asrProvider = CloudAsrProvider.GROQ, asrApiKey = "key")
        assertTrue(visibleStyles(VoiceSettings(cloud = speech), styles).isEmpty())
        for (provider in listOf(CloudStyleProvider.ANTHROPIC, CloudStyleProvider.OPENAI)) {
            val cloud = speech.copy(styleProvider = provider, styleApiKey = " ")
            assertTrue(visibleStyles(VoiceSettings(cloud = cloud), styles).isEmpty())
            assertEquals(listOf(clean), visibleStyles(VoiceSettings(cloud = cloud.copy(styleApiKey = "key")), styles))
        }
    }

    @Test
    fun compatibleStylesNeedBothEndpointAndModelButNoKey() {
        val cloud = CloudConfig(styleProvider = CloudStyleProvider.OPENAI_COMPATIBLE, styleBaseUrl = "https://host/v1", styleModel = "model")
        assertTrue(visibleStyles(VoiceSettings(cloud = cloud.copy(styleModel = "")), styles).isEmpty())
        assertTrue(visibleStyles(VoiceSettings(cloud = cloud.copy(styleBaseUrl = "")), styles).isEmpty())
        assertEquals(listOf(clean), visibleStyles(VoiceSettings(cloud = cloud), styles))
    }

    @Test
    fun toolbarAcceptsOnlyKnownDestinations() {
        assertEquals(AppTab.Dictionary, toolbarTab("dictionary"))
        assertEquals(AppTab.Keyboard, toolbarTab("keyboard"))
        assertNull(toolbarTab(null))
        assertNull(toolbarTab("voice"))
    }

    @Test
    fun renamingDoesNotDestroyAnotherReplacementOrLoseRejectedEdits() {
        val engine = FakeTypingEngine()
        assertNull(saveEntry(engine, null, "abc", "First"))
        assertNull(saveEntry(engine, null, "def", "Second"))
        assertNotNull(saveEntry(engine, "abc", "DEF", "Conflict"))
        assertNotNull(saveEntry(engine, "abc", "bad name", "Rejected"))
        assertEquals(listOf(Replacement("abc", "First"), Replacement("def", "Second")), engine.replacements())
        assertNull(saveEntry(engine, "abc", "xyz", "Updated"))
        assertEquals(listOf(Replacement("def", "Second"), Replacement("xyz", "Updated")), engine.replacements())
        assertNull(saveEntry(engine, null, "Sayso", null))
        assertNull(saveEntry(engine, "Sayso", "Moonshine", null))
        assertEquals(listOf("Moonshine"), engine.personalWords())
    }
}
