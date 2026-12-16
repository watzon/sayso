package app.sayso.mobile.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardGeometryTest {
    @Test
    fun keyHeightScalesRowsWithoutChangingGutters() {
        for (h in listOf(40, 48, 56)) {
            val board = KeyboardLayouts.buildForView(KeyboardMode.LETTERS, 780f, 2f, true, h)
            assertEquals(10f * (h + 8), board.height)
            assertTrue(board.keys.all { it.height == 2f * h })
        }
    }

    @Test
    fun capsMatchPhoneGrid() {
        val board = KeyboardLayouts.buildForView(KeyboardMode.LETTERS, 390f, 1f, false)
        assertEquals(224f, board.height)
        assertTrue(board.keys.all { it.height == 48f })
        assertEquals(34f, board.keys.first().width)
        assertEquals(39f, board.keys.first { it.spec.label == "a" }.centerX)
        val actions = board.keys.takeLast(6)
        assertEquals(listOf("?123", ",", "emoji", "space", ".", "enter"), actions.map { it.spec.label })
        assertEquals(listOf(57f, 32f, 39f, 146f, 32f, 53f), actions.map { it.width })
        assertEquals(53f, board.keys.first { it.spec.kind == KeyKind.SHIFT }.width)
        assertEquals("eéèêëēėę", board.keys.first { it.spec.label == "e" }.spec.longPress.joinToString(""))
    }

    @Test
    fun changingNumberRowKeepsLetterTargetsAnchoredToBottom() {
        for (density in listOf(1f, 2.625f, 3f)) {
            for (width in listOf(320f, 390f, 720f)) {
                val normal = KeyboardLayouts.buildForView(KeyboardMode.LETTERS, width * density, density, false)
                val tall = KeyboardLayouts.buildForView(KeyboardMode.LETTERS, width * density, density, true)
                assertEquals(normal.height + 56f * density, tall.height)
                assertEquals("1234567890", tall.keys.take(10).joinToString("") { it.spec.label })
                for (board in listOf(normal, tall)) {
                    for (row in board.keys.groupBy { it.top }.values) {
                        assertTrue(row.first().left >= 0 && row.last().right <= board.width)
                        for ((a, b) in row.zipWithNext()) {
                            assertEquals(5f * density, b.left - a.right, 0.001f)
                            assertEquals(a, board.keyAt(a.right + density, a.centerY))
                            assertEquals(b, board.keyAt(b.left - density, b.centerY))
                        }
                    }
                    for (letter in board.engineLayout().keys) {
                        val drawn = board.keys.single { it.spec.code == letter.code }
                        assertEquals(drawn, board.keyAt(letter.centerX, letter.centerY))
                        assertEquals(drawn.centerX, letter.centerX)
                        assertEquals(drawn.centerY, letter.centerY)
                        val original = normal.keys.single { it.spec.code == letter.code }
                        assertEquals(original.centerX, letter.centerX)
                        assertEquals(normal.height - original.centerY, board.height - letter.centerY)
                    }
                }
            }
        }
    }

    @Test
    fun accentCellsFollowTheHeldKeyAndStayInsideTheBoard() {
        for (width in listOf(320f, 390f, 720f)) {
            val board = KeyboardLayouts.buildForView(KeyboardMode.LETTERS, width, 1f, false)
            for (key in board.keys.filter { it.spec.longPress.isNotEmpty() }) {
                val picker = AccentCells(key, width, 1f)
                assertTrue(picker.left >= 0 && picker.right <= width)
                assertTrue(key.centerX in picker.left..picker.right)
                for (i in key.spec.longPress.indices) assertEquals(i, picker.indexAt(picker.center(i)))
                assertEquals(0, picker.indexAt(-1f))
                assertEquals(key.spec.longPress.lastIndex, picker.indexAt(width + 1f))
                if (width == 390f && key.spec.label == "e") {
                    assertEquals(326f, picker.right - picker.left)
                    assertEquals("é", key.spec.longPress[picker.indexAt(key.centerX)])
                }
            }
        }
    }
}
