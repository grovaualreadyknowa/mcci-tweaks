package dev.caden.mccitweaks.fishingprogress

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FishDataTest {
    @Test
    fun `bundled data covers every fishing island`() {
        assertEquals(12, FishData.islandIds().size)
        assertEquals(216, FishData.islandIds().sumOf { FishData.island(it)!!.fish.size })
    }

    @Test
    fun `island totals match the panel's own angler trophy count`() {
        // MCCI's own island tooltip reports 1,620 trophies for a full island and 18 fish in it.
        val island = FishData.island("verdant_woods")
        assertNotNull(island)
        assertEquals(18, island!!.fish.size)
        assertEquals(1620, island.groupMaximums.values.sum())
    }

    @Test
    fun `regular islands split by catch time and their any-time fish are all elusive`() {
        val island = FishData.island("coral_shores")!!
        assertFalse(island.grotto)
        assertEquals(setOf("day", "night", "always"), island.groupMaximums.keys)
        assertTrue(island.anyTimeIsAllElusive)
        assertEquals("day", island.groupOf("day", elusive = false))
        assertEquals("always", island.groupOf("always", elusive = true))
    }

    @Test
    fun `grottos split by normal and elusive`() {
        val island = FishData.island("sunken_swamp")!!
        assertTrue(island.grotto)
        assertEquals(setOf("normal", "elusive"), island.groupMaximums.keys)
        assertEquals("elusive", island.groupOf("always", elusive = true))
        assertEquals("normal", island.groupOf("always", elusive = false))
    }

    @Test
    fun `islands are matched by the display name on the panel item`() {
        assertEquals("verdant_woods", FishData.islandByDisplayName("Verdant Woods")?.id)
        assertEquals("mirrored_oasis", FishData.islandByDisplayName("Mirrored Oasis")?.id)
        // Crab pot items sit in the same panel and must not match an island.
        assertNull(FishData.islandByDisplayName("Temperate Crab Pots"))
    }

    @Test
    fun `trophy values follow the rarity`() {
        assertEquals(listOf(6, 8, 10, 12), FishData.trophiesFor("common").toList())
        assertEquals(listOf(30, 40, 50, 60), FishData.trophiesFor("mythic").toList())
        // Unknown rarities fall back to the lowest table rather than throwing.
        assertEquals(listOf(6, 8, 10, 12), FishData.trophiesFor("brand_new_rarity").toList())
    }
}
