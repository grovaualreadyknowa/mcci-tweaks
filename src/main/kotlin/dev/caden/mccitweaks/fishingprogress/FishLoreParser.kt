package dev.caden.mccitweaks.fishingprogress

import java.util.Locale

/**
 * Reads one fish's claimed trophies off its A.N.G.L.R. Panel lore.
 *
 * Works on the plain text of the lore lines, so it needs no colours and no Minecraft classes. MCCI pads its lore with
 * glyphs from its own font, including between a label and its number, so every pattern here skips non-digits after the
 * label rather than expecting the number to follow immediately.
 *
 * The lore states the island, catch time and type, so a fish is placed from its own tooltip wherever possible; the
 * bundled [FishData] is only consulted when one of those rows is missing.
 */
internal object FishLoreParser {
    private val TROPHIES = Regex("""Angler\s+Trophies\s*:\D*?([\d,]+)\s*/\s*([\d,]+)""", RegexOption.IGNORE_CASE)
    private val WEIGHTS_CAUGHT = Regex("""Weights\s+Caught\s*:\D*?(\d+)\s*/\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val ISLAND = Regex("""Island\s*:\s*(.+)""", RegexOption.IGNORE_CASE)
    private val TIME = Regex("""Time\s*:\s*(.+)""", RegexOption.IGNORE_CASE)
    private val TYPE = Regex("""Type\s*:\s*(.+)""", RegexOption.IGNORE_CASE)

    /** A fish read from a screen, already placed in one of its island's tooltip rows. */
    data class Parsed(val island: String, val group: String, val earned: Int, val max: Int)

    /**
     * @param name the fish's display name, used only to fall back on the bundled data.
     * @param lore the plain text of the item's lore lines.
     * @return the parsed fish, or null when these lines are not a fish the rows can use.
     */
    fun parse(name: String, lore: List<String>): Parsed? {
        val island = island(lore) ?: FishData.fishByName(name)?.let { FishData.island(it.island) } ?: return null

        val time = time(lore)
        val elusive = elusive(lore)
        val group = if (time != null && elusive != null) {
            island.groupOf(time, elusive)
        } else {
            island.groupOf(FishData.fishByName(name) ?: return null)
        }

        val trophies = trophies(lore) ?: return null
        return Parsed(island.id, group, trophies.first, trophies.second)
    }

    /**
     * Claimed and total trophies. Taken from the "Angler Trophies" row when it is there; otherwise derived from
     * "Weights Caught", which only pins the numbers down when none or all of the weights are caught.
     */
    internal fun trophies(lore: List<String>): Pair<Int, Int>? {
        for (line in lore) {
            val match = TROPHIES.find(line) ?: continue
            val earned = number(match.groupValues[1]) ?: continue
            val max = number(match.groupValues[2]) ?: continue
            if (max <= 0 || earned > max) continue
            return earned to max
        }
        return fromWeightsCaught(lore)
    }

    private fun fromWeightsCaught(lore: List<String>): Pair<Int, Int>? {
        for (line in lore) {
            val match = WEIGHTS_CAUGHT.find(line) ?: continue
            val caught = number(match.groupValues[1]) ?: continue
            val total = number(match.groupValues[2]) ?: continue
            if (total <= 0 || caught > total) continue
            // Which weights are caught decides how many trophies they are worth, and this row does not say; only an
            // empty or complete fish is unambiguous. Anything between is left for the "Angler Trophies" row.
            val maxTrophies = weightTrophies(lore) ?: continue
            if (caught == 0) return 0 to maxTrophies
            if (caught == total) return maxTrophies to maxTrophies
        }
        return null
    }

    /** Total trophies from the per-weight rows, e.g. "Average - 6" through "Gargantuan - 12". */
    private fun weightTrophies(lore: List<String>): Int? {
        var total = 0
        var found = 0
        for (weight in FishData.WEIGHTS) {
            val pattern = Regex("""\b$weight\b\s*[-–]\s*(\d+)""", RegexOption.IGNORE_CASE)
            val value = lore.firstNotNullOfOrNull { line -> pattern.find(line)?.groupValues?.get(1) } ?: continue
            total += value.toIntOrNull() ?: continue
            found++
        }
        return if (found == FishData.WEIGHTS.size) total else null
    }

    private fun island(lore: List<String>): FishData.Island? =
        lore.firstNotNullOfOrNull { line ->
            ISLAND.find(line)?.groupValues?.get(1)?.let { FishData.islandByDisplayName(clean(it)) }
        }

    private fun time(lore: List<String>): String? =
        lore.firstNotNullOfOrNull { line ->
            TIME.find(line)?.groupValues?.get(1)?.let { value ->
                when (clean(value).lowercase(Locale.ROOT)) {
                    "day" -> "day"
                    "night" -> "night"
                    "any time", "anytime", "always", "any" -> "always"
                    else -> null
                }
            }
        }

    private fun elusive(lore: List<String>): Boolean? =
        lore.firstNotNullOfOrNull { line ->
            TYPE.find(line)?.groupValues?.get(1)?.let { value ->
                when {
                    clean(value).contains("elusive", ignoreCase = true) -> true
                    clean(value).contains("normal", ignoreCase = true) -> false
                    else -> null
                }
            }
        }

    /** Drops MCCI's private-use glyphs and collapses the whitespace they leave behind. */
    internal fun clean(value: String): String =
        value.filter { it.code < 0xE000 || it.code > 0xF8FF }.replace(Regex("\\s+"), " ").trim()

    private fun number(value: String): Int? = value.replace(",", "").toIntOrNull()
}
