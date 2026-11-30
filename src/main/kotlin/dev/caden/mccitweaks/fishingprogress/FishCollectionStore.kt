package dev.caden.mccitweaks.fishingprogress

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import dev.caden.mccitweaks.McciTweaksMod
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import net.fabricmc.loader.api.FabricLoader

/**
 * What scraping has read so far, kept on disk per player.
 *
 * Scraping only sees the fish on the screen that is open, so this fills in as the player browses and has to survive
 * restarts; otherwise every session would start blank and the rows would stay empty until each island was reopened.
 * Entries are keyed by the fish name MCCI shows, which is the only stable id a screen gives.
 */
object FishCollectionStore {
    const val FILE_NAME = "mcci-tweaks-fish-collection.json"

    private val GSON: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private var state = State()

    @JvmStatic
    @Synchronized
    fun load() {
        state = loadFromDirectory(FabricLoader.getInstance().configDir)
    }

    @JvmStatic
    @Synchronized
    fun entriesFor(playerId: String): Map<String, FishEntry> = LinkedHashMap(state.players[playerId] ?: emptyMap())

    /** Stores one scraped fish; returns true when it added or changed something worth saving. */
    @JvmStatic
    @Synchronized
    fun put(playerId: String, key: String, entry: FishEntry): Boolean {
        val forPlayer = state.players.getOrPut(playerId) { LinkedHashMap() }
        val existing = forPlayer[key]
        if (existing != null &&
            existing.island == entry.island &&
            existing.group == entry.group &&
            existing.earned == entry.earned &&
            existing.max == entry.max
        ) {
            return false
        }
        forPlayer[key] = entry
        return true
    }

    /** Claimed trophies per group for one island, summed over everything scraped for it. */
    @JvmStatic
    @Synchronized
    fun earnedFor(playerId: String, islandId: String): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        state.players[playerId]?.values
            ?.filter { it.island == islandId }
            ?.forEach { entry -> out.merge(entry.group, entry.earned, Int::plus) }
        return out
    }

    /** How many fish have been scraped for one island, for the progress the config screen shows. */
    @JvmStatic
    @Synchronized
    fun countFor(playerId: String, islandId: String): Int =
        state.players[playerId]?.values?.count { it.island == islandId } ?: 0

    @JvmStatic
    @Synchronized
    fun totalCount(playerId: String): Int = state.players[playerId]?.size ?: 0

    @JvmStatic
    @Synchronized
    fun clear(playerId: String) {
        state.players.remove(playerId)
        save()
    }

    @JvmStatic
    @Synchronized
    fun save() {
        saveToDirectory(FabricLoader.getInstance().configDir, state)
    }

    internal fun loadFromDirectory(configDirectory: Path): State {
        val path = configDirectory.resolve(FILE_NAME)
        if (!path.exists()) return State()
        return try {
            normalize(GSON.fromJson(path.readText(), State::class.java))
        } catch (exception: Exception) {
            McciTweaksMod.LOGGER.warn(
                "Failed to load the scraped fish collection from {}; using empty state.", path, exception
            )
            State()
        }
    }

    internal fun saveToDirectory(configDirectory: Path, value: State) {
        val path = configDirectory.resolve(FILE_NAME)
        try {
            Files.createDirectories(configDirectory)
            path.writeText(GSON.toJson(normalize(value)))
        } catch (exception: Exception) {
            McciTweaksMod.LOGGER.error("Failed to save the scraped fish collection to {}", path, exception)
        }
    }

    @Suppress("SENSELESS_COMPARISON", "UNCHECKED_CAST")
    internal fun normalize(value: State?): State {
        if (value == null) return State()
        if (value.players == null) value.players = LinkedHashMap()
        val players = value.players as MutableMap<String, MutableMap<String, FishEntry>?>
        players.replaceAll { _, entries -> entries ?: LinkedHashMap() }
        value.players.values.forEach { entries ->
            entries.values.removeIf { entry -> entry == null || entry.island.isEmpty() || entry.group.isEmpty() }
        }
        return value
    }

    class State {
        var players: MutableMap<String, MutableMap<String, FishEntry>> = LinkedHashMap()
    }

    class FishEntry() {
        var island: String = ""
        var group: String = ""
        var earned: Int = 0
        var max: Int = 0
        var updatedAt: Long = 0

        constructor(island: String, group: String, earned: Int, max: Int, updatedAt: Long) : this() {
            this.island = island
            this.group = group
            this.earned = earned
            this.max = max
            this.updatedAt = updatedAt
        }
    }
}
