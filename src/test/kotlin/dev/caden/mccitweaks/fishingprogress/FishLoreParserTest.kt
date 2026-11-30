package dev.caden.mccitweaks.fishingprogress

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FishLoreParserTest {
    @Test
    fun `places a fish from its own lore`() {
        val parsed = FishLoreParser.parse("Plain Goby", loreOf("Verdant Woods", "Normal", "Day", 14, 36))

        assertEquals(FishLoreParser.Parsed("verdant_woods", "day", 14, 36), parsed)
    }

    @Test
    fun `an elusive any-time fish lands in the island's elusive row`() {
        val parsed = FishLoreParser.parse("Stone Salmon", loreOf("Verdant Woods", "Elusive", "Any Time", 36, 36))

        assertEquals(FishLoreParser.Parsed("verdant_woods", "always", 36, 36), parsed)
    }

    @Test
    fun `a grotto fish is grouped by type, not by time`() {
        val normal = FishLoreParser.parse("Mirror Carp", loreOf("Mirrored Oasis", "Normal", "Any Time", 10, 72))
        val elusive = FishLoreParser.parse("Glass Eel", loreOf("Mirrored Oasis", "Elusive", "Any Time", 20, 72))

        assertEquals("normal", normal?.group)
        assertEquals("elusive", elusive?.group)
    }

    @Test
    fun `reads numbers through MCCI's glyph padding and thousands separators`() {
        val lore = listOf(
            "Island: Verdant Woods",
            "Type: Normal",
            "Time: Day",
            "Angler Trophies: 1,620/1,620"
        )

        val parsed = FishLoreParser.parse("Plain Goby", lore)

        assertEquals(1620, parsed?.earned)
        assertEquals(1620, parsed?.max)
    }

    @Test
    fun `falls back to the bundled data when the lore omits island and time`() {
        val lore = listOf("Weights Caught: 1/4", "Angler Trophies: 6/36")

        val parsed = FishLoreParser.parse("Plain Goby", lore)

        assertEquals(FishLoreParser.Parsed("verdant_woods", "day", 6, 36), parsed)
    }

    @Test
    fun `derives trophies from weights caught when none or all are caught`() {
        val empty = weightRowsLore(caught = 0)
        val full = weightRowsLore(caught = 4)

        assertEquals(0 to 36, FishLoreParser.trophies(empty))
        assertEquals(36 to 36, FishLoreParser.trophies(full))
    }

    @Test
    fun `a partial weights-caught row alone is not enough to place the trophies`() {
        // Which weights are caught decides their worth, and this row does not say.
        assertNull(FishLoreParser.trophies(weightRowsLore(caught = 2)))
    }

    @Test
    fun `an inconsistent trophy row is ignored`() {
        assertNull(FishLoreParser.trophies(listOf("Angler Trophies: 40/36")))
        assertNull(FishLoreParser.trophies(listOf("Angler Trophies: 5/0")))
    }

    @Test
    fun `lore without any trophy numbers does not parse`() {
        assertNull(FishLoreParser.parse("Plain Goby", listOf("Island: Verdant Woods", "Type: Normal", "Time: Day")))
    }

    @Test
    fun `an unknown island does not parse`() {
        assertNull(FishLoreParser.parse("Shore Crab", loreOf("Temperate Crab Pots", "Normal", "Day", 6, 36)))
    }

    @Test
    fun `clean strips private-use glyphs and collapses the gaps they leave`() {
        assertEquals("Verdant Woods", FishLoreParser.clean(" Verdant   Woods "))
    }

    private fun loreOf(island: String, type: String, time: String, earned: Int, max: Int): List<String> = listOf(
        "Island: $island",
        "Type: $type",
        "Time: $time",
        "",
        "Weights Caught: 2/4",
        " Average - 6",
        " Large - 8",
        " Massive - 10",
        " Gargantuan - 12",
        "",
        "Angler Trophies: $earned/$max"
    )

    /** Lore with the per-weight rows but no "Angler Trophies" row, which is the fallback path. */
    private fun weightRowsLore(caught: Int): List<String> = listOf(
        "Weights Caught: $caught/4",
        " Average - 6",
        " Large - 8",
        " Massive - 10",
        " Gargantuan - 12"
    )
}
