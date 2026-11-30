package dev.caden.mccitweaks.fishingprogress

import net.minecraft.ChatFormatting
import net.minecraft.client.gui.Font
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent

/**
 * The tooltip rows: Angler Trophies claimed from an island's day, night and elusive fish, each with a segmented bar in
 * MCCI's own `progress_counter` glyphs, so it is easy to see which time of day still has the most trophies left. The
 * row that is further from complete is marked. Grottos group their fish by Normal and Elusive instead.
 *
 * Ported from holy_water's `TimeTrophies`, which renders the same rows on its own island items.
 */
internal object TimeTrophyRows {
    private const val SEGMENTS = 20

    /** Gap between one column and the next, in pixels. */
    private const val COLUMN_GAP = 3

    private const val EMPTY_SEGMENT = ""

    /** Group key, label, icon glyph, full segment, half segment, text colour. */
    private data class Row(
        val key: String,
        val label: String,
        val icon: String,
        val full: String,
        val half: String,
        val color: Int
    )

    private const val ELUSIVE_COLOR = 0xFF5555

    // Segment glyphs are coloured bitmaps, so a row's bar colour is the pair it uses, not a tint. These are the
    // ascent-7 pairs from the pack's mcc:icon font (assets/mcc/font/icon.json), which is the ascent tooltips want;
    // the same textures also sit at ascent -14 and -26 for the HUD.
    private const val RED_FULL = ""
    private const val RED_HALF = ""

    private val DAY = Row("day", "Day", "", "", "", 0xFFAA00)
    private val NIGHT = Row("night", "Night", "", "", "", 0x55CCFF)
    private val ANY_TIME = Row("always", "Any Time", "", "", "", 0x55FF55)
    private val ELUSIVE_ANY_TIME =
        ANY_TIME.copy(label = "Elusive", full = RED_FULL, half = RED_HALF, color = ELUSIVE_COLOR)
    private val GROTTO_NORMAL = Row("normal", "Normal", "", "", "", 0x55FF55)
    private val GROTTO_ELUSIVE = Row("elusive", "Elusive", "", RED_FULL, RED_HALF, ELUSIVE_COLOR)

    data class Count(val earned: Int, val max: Int) {
        val fraction: Double get() = if (max <= 0) 0.0 else (earned.toDouble() / max).coerceIn(0.0, 1.0)
        val percent: Int get() = Math.floor(fraction * 100).toInt()
    }

    private fun rowsFor(island: FishData.Island): List<Row> = if (island.grotto) {
        listOf(GROTTO_NORMAL, GROTTO_ELUSIVE)
    } else {
        listOf(DAY, NIGHT, if (island.anyTimeIsAllElusive) ELUSIVE_ANY_TIME else ANY_TIME)
    }

    /**
     * Claimed trophies and the maximum for each row of one island.
     *
     * @param earnedByGroup trophies the player has claimed, keyed by the island's group keys.
     */
    fun counts(island: FishData.Island, earnedByGroup: Map<String, Int>): Map<String, Count> {
        val out = LinkedHashMap<String, Count>()
        for (row in rowsFor(island)) {
            val max = island.groupMaximums[row.key] ?: 0
            if (max == 0) continue
            out[row.key] = Count((earnedByGroup[row.key] ?: 0).coerceIn(0, max), max)
        }
        return out
    }

    /** The tooltip lines for one island, or an empty list when the bundled data has no rows for it. */
    fun lines(
        island: FishData.Island,
        earnedByGroup: Map<String, Int>,
        font: Font,
        showBars: Boolean
    ): List<Component> {
        val counts = counts(island, earnedByGroup)
        if (counts.isEmpty()) return emptyList()

        // "behind" = the row with the larger share of its trophies still missing; only meaningful for day vs night.
        var behind: String? = null
        val day = counts["day"]
        val night = counts["night"]
        if (!island.grotto && day != null && night != null) {
            if (day.fraction < night.fraction) {
                behind = "day"
            } else if (night.fraction < day.fraction) {
                behind = "night"
            }
        }

        val rows = rowsFor(island).filter { counts.containsKey(it.key) }

        // Column positions are measured, not assumed. The row icons share a 16x16 cell in MCCI's pack, but a bitmap
        // font provider trims each glyph's blank trailing columns, so their advances differ; offsetting the label by a
        // fixed amount would stagger the labels and the bars behind them.
        val icons = rows.associate { it.key to McciGlyphs.icon(it.icon) }
        val labels = rows.associate { it.key to Component.literal(it.label).withColor(it.color) }
        val counters = rows.associate { it.key to counterText(counts.getValue(it.key)) }

        val labelColumn = (icons.values.maxOfOrNull { font.width(it) } ?: 0) + COLUMN_GAP
        val barColumn = labelColumn + (labels.values.maxOfOrNull { font.width(it) } ?: 0) + COLUMN_GAP
        val percentGap = (counters.values.maxOfOrNull { font.width(it) } ?: 0) + COLUMN_GAP

        val lines = ArrayList<Component>()
        lines += Component.empty()
        lines += Component.literal(if (island.grotto) "Trophies by Type:" else "Trophies by Time:")
            .withStyle(ChatFormatting.GOLD)
        for (row in rows) {
            val count = counts.getValue(row.key)
            val icon = icons.getValue(row.key)
            val label = labels.getValue(row.key)
            val counter = counters.getValue(row.key)

            val line: MutableComponent = Component.empty().withStyle { style -> style.withItalic(false) }
                .append(icon)
                .append(McciGlyphs.pad((labelColumn - font.width(icon)).toFloat()))
                .append(label)
                .append(McciGlyphs.pad((barColumn - labelColumn - font.width(label)).toFloat()))
            if (showBars) {
                line.append(bar(count, row))
            }
            line.append(Component.literal(counter).withStyle(ChatFormatting.WHITE))
                .append(McciGlyphs.pad((percentGap - font.width(counter)).toFloat()))
                .append(Component.literal("(${count.percent}%)").withColor(row.color))
            if (row.key == behind) {
                line.append(Component.literal(" ◀ fewer").withStyle(ChatFormatting.GREEN))
            }
            lines += line
        }
        return lines
    }

    /** The claimed-of-total text, with the leading space that separates it from the bar. */
    private fun counterText(count: Count): String = " ${count.earned}/${count.max}"

    private fun bar(count: Count, row: Row): MutableComponent {
        val filled = count.fraction * SEGMENTS
        var full = Math.floor(filled).toInt()
        var half = filled - full >= 0.5 && full < SEGMENTS
        // Any trophy at all shows at least half a segment; only a complete set fills the last one.
        if (count.earned > 0 && full == 0 && !half) half = true
        if (full == SEGMENTS && count.earned < count.max) {
            full--
            half = true
        }
        val builder = StringBuilder()
        for (index in 0 until SEGMENTS) {
            builder.append(
                when {
                    index < full -> row.full
                    index == full && half -> row.half
                    else -> EMPTY_SEGMENT
                }
            )
        }
        return McciGlyphs.icon(builder.toString())
    }
}
