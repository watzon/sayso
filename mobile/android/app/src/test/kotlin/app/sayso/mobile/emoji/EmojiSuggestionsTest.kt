package app.sayso.mobile.emoji

import app.sayso.mobile.engine.Suggestion
import app.sayso.mobile.ime.SuggestionStrip
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class EmojiSuggestionsTest {
    private val tones = EmojiTones()
    private val matcher = EmojiSuggestions(File("src/main/assets/emoji/emoji.txt").useLines { EmojiCatalog.parse(it) })

    @Test fun matchesWholeWordsAndExplicitPluralsBeforeAndAfterSpace() {
        val cases = mapOf("FiRe" to "🔥", "dogs" to "🐶", "hearts" to "❤️", "pizzas" to "🍕",
            "tacos" to "🌮", "stars" to "⭐", "100" to "💯", "lol" to "😂", "happy" to "😊",
            "no" to "👎", "go" to "🚦", "up" to "☝️", "down" to "👇", "hi" to "👋")
        cases.forEach { (word, emoji) ->
            assertEquals(emoji, matcher.match("I like $word", emptyList(), tones))
            assertEquals(emoji, matcher.match("$word ", emptyList(), tones))
        }
    }

    @Test fun rejectsFunctionWordsPrefixesAndNextWordPredictions() {
        val candidate = Suggestion("fire", 0f, true)
        for (word in "a the in is to it on of and or for be at by as we he she do my so if me his her this that then not now good going update download high fir firewood misfire".split(' ')) {
            assertNull(word, matcher.match(word, listOf(candidate), tones))
        }
        assertNull(matcher.match("fire  ", listOf(candidate), tones))
        assertNull(matcher.match("frie ", listOf(candidate), tones))
        assertNull(matcher.match("frie", listOf(candidate.copy(isAutoCommit = false)), tones))
        assertEquals("🔥", matcher.match("frie", listOf(candidate), tones))
    }

    @Test fun respectsAvailableGlyphsAndSavedTone() {
        assertNull(EmojiSuggestions(EmojiCatalog(emptyMap())).match("hi", emptyList(), tones))
        assertEquals("👋🏾", matcher.match("hey", emptyList(), EmojiTones(mapOf("👋" to "👋🏾"))))
    }

    @Test fun onlyRightIndexChangesEvenWhenBestIsThirdOrThereAreNoPredictions() {
        val words = List(3) { Suggestion("word$it", 0f, it == 2) }
        for (count in 0..3) for (revert in listOf(true, false)) {
            val before = SuggestionStrip.indices(words.take(count), revert)
            val after = SuggestionStrip.indices(words.take(count), revert, emoji = true)
            assertEquals(before.take(2) + SuggestionStrip.EMOJI_SLOT, after)
        }
    }
}
