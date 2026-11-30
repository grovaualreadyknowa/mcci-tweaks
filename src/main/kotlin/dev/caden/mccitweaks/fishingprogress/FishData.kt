package dev.caden.mccitweaks.fishingprogress

import com.google.gson.JsonParser
import dev.caden.mccitweaks.McciTweaksMod
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * The static MCC Island fish list, bundled as `/mcci_tweaks/fishing/fish.json`.
 *
 * The API only reports the fish a player has already caught, so the totals a percentage needs have to come from
 * somewhere else. This gives them: every fish, which island it belongs to, whether it is elusive, and when it can be
 * caught. Angler trophy values follow from the rarity alone, so they are not stored per fish.
 */
internal object FishData {
    private const val RESOURCE = "/mcci_tweaks/fishing/fish.json"

    /** Weight tiers in the order MCCI lists them; the trophy tables below use the same order. */
    val WEIGHTS: List<String> = listOf("average", "large", "massive", "gargantuan")

    /** Angler trophies awarded per weight tier, by fish rarity. */
    private val TROPHIES: Map<String, IntArray> = mapOf(
        "common" to intArrayOf(6, 8, 10, 12),
        "uncommon" to intArrayOf(9, 12, 15, 18),
        "rare" to intArrayOf(12, 16, 20, 24),
        "epic" to intArrayOf(15, 20, 25, 30),
        "legendary" to intArrayOf(18, 24, 30, 36),
        "mythic" to intArrayOf(30, 40, 50, 60)
    )

    data class Fish(
        val id: String,
        val name: String,
        val island: String,
        val grotto: Boolean,
        val rarity: String,
        val elusive: Boolean,
        val time: String
    ) {
        val trophies: IntArray get() = trophiesFor(rarity)

        /** Total trophies for every weight of this fish. */
        val maxTrophies: Int get() = trophies.sum()
    }

    /**
     * One island's fish, plus the row grouping the tooltip uses. Grottos split their fish into Normal and Elusive;
     * every other island splits by catch time, and its any-time row is labelled Elusive when every any-time fish there
     * is elusive (which is how MCCI's islands are laid out today).
     */
    data class Island(val id: String, val grotto: Boolean, val fish: List<Fish>) {
        val groupMaximums: Map<String, Int> =
            fish.groupBy(::groupOf).mapValues { (_, inGroup) -> inGroup.sumOf { it.maxTrophies } }

        /** Every any-time fish here is elusive, so the any-time row can simply say "Elusive". */
        val anyTimeIsAllElusive: Boolean =
            fish.any { it.time == "always" } && fish.filter { it.time == "always" }.all { it.elusive }

        fun groupOf(fish: Fish): String = if (grotto) {
            if (fish.elusive) "elusive" else "normal"
        } else {
            fish.time
        }

        /** The group an API record falls into, from the catch time and elusive flag the API reports. */
        fun groupOf(time: String, elusive: Boolean): String = if (grotto) {
            if (elusive) "elusive" else "normal"
        } else {
            time
        }
    }

    private val islands: Map<String, Island> by lazy { load() }

    /**
     * Fish by slugged name. The bundled names come from the wiki and carry a few spellings MCCI does not use, so this
     * is only a fallback for lore that does not state the island and catch time itself.
     */
    private val fishByName: Map<String, Fish> by lazy {
        islands.values.asSequence().flatMap { it.fish }.associateBy { slug(it.name) }
    }

    fun fishByName(name: String?): Fish? = fishByName[slug(name ?: return null)]

    /** Island ids, for callers that want to know what the bundled data covers. */
    fun islandIds(): Set<String> = islands.keys

    fun island(id: String?): Island? = if (id == null) null else islands[id]

    /** Matches an island by the display name MCCI puts on its A.N.G.L.R. Panel item, e.g. "Verdant Woods". */
    fun islandByDisplayName(name: String?): Island? = island(slug(name ?: return null))

    fun trophiesFor(rarity: String?): IntArray =
        TROPHIES[rarity?.lowercase(Locale.ROOT)] ?: TROPHIES.getValue("common")

    /** "Verdant Woods" -> "verdant_woods", the same ids the bundled data uses. */
    fun slug(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace("'", "")
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')

    private fun load(): Map<String, Island> {
        val all = ArrayList<Fish>()
        try {
            val stream = FishData::class.java.getResourceAsStream(RESOURCE)
            if (stream == null) {
                McciTweaksMod.LOGGER.warn("Fishing progress data {} is missing; the feature will stay idle.", RESOURCE)
                return emptyMap()
            }
            stream.use { input ->
                val array = JsonParser.parseReader(InputStreamReader(input, StandardCharsets.UTF_8)).asJsonArray
                for (element in array) {
                    val entry = element.asJsonObject
                    all += Fish(
                        id = entry.get("id").asString,
                        name = entry.get("name").asString,
                        island = entry.get("island").asString,
                        grotto = entry.get("grotto").asBoolean,
                        rarity = entry.get("rarity").asString.lowercase(Locale.ROOT),
                        elusive = entry.get("elusive").asBoolean,
                        time = entry.get("time").asString.lowercase(Locale.ROOT)
                    )
                }
            }
        } catch (error: Exception) {
            McciTweaksMod.LOGGER.warn("Could not read fishing progress data {}: {}", RESOURCE, error.toString())
            return emptyMap()
        }

        return all.groupBy { it.island }
            .mapValues { (id, fish) -> Island(id, fish.all { it.grotto }, fish) }
    }
}
