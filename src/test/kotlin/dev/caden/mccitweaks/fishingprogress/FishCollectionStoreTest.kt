package dev.caden.mccitweaks.fishingprogress

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class FishCollectionStoreTest {
    @Test
    fun `sums scraped fish into the island's rows`() {
        val state = FishCollectionStore.State()
        state.players[PLAYER] = linkedMapOf(
            "plain_goby" to entry("verdant_woods", "day", 14),
            "sand_dab" to entry("verdant_woods", "day", 6),
            "forest_cod" to entry("verdant_woods", "night", 36),
            "reef_perch" to entry("coral_shores", "day", 12)
        )

        assertEquals(mapOf("day" to 20, "night" to 36), earnedFrom(state, "verdant_woods"))
        assertEquals(mapOf("day" to 12), earnedFrom(state, "coral_shores"))
    }

    @Test
    fun `rewriting the same numbers reports nothing to save`() {
        val directory = createIsolatedStore()
        try {
            assertTrue(FishCollectionStore.put(PLAYER, "plain_goby", entry("verdant_woods", "day", 14)))
            assertFalse(FishCollectionStore.put(PLAYER, "plain_goby", entry("verdant_woods", "day", 14)))
            // Claiming another weight changes the numbers, so it has to be stored.
            assertTrue(FishCollectionStore.put(PLAYER, "plain_goby", entry("verdant_woods", "day", 22)))
        } finally {
            FishCollectionStore.saveToDirectory(directory, FishCollectionStore.State())
        }
    }

    @Test
    fun `counts what has been scraped for one island`() {
        createIsolatedStore()
        FishCollectionStore.put(PLAYER, "plain_goby", entry("verdant_woods", "day", 14))
        FishCollectionStore.put(PLAYER, "forest_cod", entry("verdant_woods", "night", 6))
        FishCollectionStore.put(PLAYER, "reef_perch", entry("coral_shores", "day", 12))

        assertEquals(2, FishCollectionStore.countFor(PLAYER, "verdant_woods"))
        assertEquals(3, FishCollectionStore.totalCount(PLAYER))
        assertEquals(0, FishCollectionStore.countFor("someone-else", "verdant_woods"))
    }

    @Test
    fun `survives a round trip through disk`(@TempDir directory: Path) {
        val state = FishCollectionStore.State()
        state.players[PLAYER] = linkedMapOf("plain_goby" to entry("verdant_woods", "day", 14))

        FishCollectionStore.saveToDirectory(directory, state)
        val loaded = FishCollectionStore.loadFromDirectory(directory)

        val reloaded = loaded.players.getValue(PLAYER).getValue("plain_goby")
        assertEquals("verdant_woods", reloaded.island)
        assertEquals("day", reloaded.group)
        assertEquals(14, reloaded.earned)
    }

    @Test
    fun `a corrupt or half-written file loads as empty rather than throwing`(@TempDir directory: Path) {
        directory.resolve(FishCollectionStore.FILE_NAME).writeText("{ not json")

        assertTrue(FishCollectionStore.loadFromDirectory(directory).players.isEmpty())
    }

    @Test
    fun `entries without an island or group are dropped`(@TempDir directory: Path) {
        directory.resolve(FishCollectionStore.FILE_NAME).writeText(
            """
            {"players":{"$PLAYER":{
              "good":{"island":"verdant_woods","group":"day","earned":14,"max":36},
              "no_island":{"island":"","group":"day","earned":14,"max":36},
              "no_group":{"island":"verdant_woods","group":"","earned":14,"max":36}
            }}}
            """.trimIndent()
        )

        val loaded = FishCollectionStore.loadFromDirectory(directory)

        assertEquals(setOf("good"), loaded.players.getValue(PLAYER).keys)
    }

    /** Points the shared store at an empty temporary directory so the tests do not touch a real config file. */
    private fun createIsolatedStore(): Path {
        val directory = Files.createTempDirectory("mcci-tweaks-fish")
        setState(FishCollectionStore.loadFromDirectory(directory))
        return directory
    }

    private fun setState(state: FishCollectionStore.State) {
        val field = FishCollectionStore::class.java.getDeclaredField("state")
        field.isAccessible = true
        field.set(FishCollectionStore, state)
    }

    private fun earnedFrom(state: FishCollectionStore.State, islandId: String): Map<String, Int> {
        setState(state)
        return FishCollectionStore.earnedFor(PLAYER, islandId)
    }

    private fun entry(island: String, group: String, earned: Int) =
        FishCollectionStore.FishEntry(island, group, earned, 36, 0L)

    private companion object {
        const val PLAYER = "0c97e0ef-39c4-4c30-82fa-a2a1ba2224c5"
    }
}
