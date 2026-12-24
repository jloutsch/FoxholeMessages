package dev.octoshrimpy.quik.feature.compose

import org.junit.Assert.assertEquals
import org.junit.Test

/** The ＋ sheet's emoji grid fits the space above the keyboard (#218, found in landscape). */
class EmojiSheetTest {

    private val max = 320
    private val min = 56

    @Test
    fun fullHeightWhenThereIsRoom() = assertEquals(max, EmojiSheet.gridHeight(available = 900, above = 80, min = min, max = max))

    @Test
    fun shrinksToTheSpaceLeftAboveTheKeyboard() = assertEquals(120, EmojiSheet.gridHeight(available = 200, above = 80, min = min, max = max))

    @Test
    fun keepsOneRowWhenAlmostNothingIsLeft() = assertEquals(min, EmojiSheet.gridHeight(available = 100, above = 80, min = min, max = max))
}
