package app.sayso.mobile.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiLayoutTest {
    @Test
    fun sixTonesFitOnNarrowScreensAndKeepTheirHitTargets() {
        val sheet = EmojiToneLayout(240f, 220f, 6, 1f)
        assertEquals(14f, sheet.left, 0.01f)
        assertEquals(226f, sheet.right, 0.01f)
        repeat(6) { assertEquals(it, sheet.indexAt(sheet.center(it))) }
        assertEquals(0, sheet.indexAt(sheet.left))
        assertEquals(5, sheet.indexAt(sheet.right - 1f))
    }

    @Test
    fun fourthColumnMatchesTheDesignAtDoubleDensity() {
        val sheet = EmojiToneLayout(780f, 344f, 6, 2f)
        assertEquals(28f, sheet.left, 0.01f)
        assertEquals(608f, sheet.right, 0.01f)
        assertEquals(364f, sheet.center(3), 0.01f)
        assertEquals(8, emojiColumns(780, 2f))
    }
}
