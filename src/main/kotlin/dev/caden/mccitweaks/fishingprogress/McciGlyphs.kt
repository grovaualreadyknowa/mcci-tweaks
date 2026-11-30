package dev.caden.mccitweaks.fishingprogress

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.MutableComponent
import net.minecraft.resources.Identifier

/**
 * The two fonts from MCC Island's own resource pack that the tooltip rows need: `mcc:icon` for the bar and label
 * glyphs, and vanilla's `minecraft:padding` space glyphs for lining the bars up in a column.
 */
internal object McciGlyphs {
    private val ICON: FontDescription = FontDescription.Resource(Identifier.parse("mcc:icon"))
    private val PADDING: FontDescription = FontDescription.Resource(Identifier.parse("minecraft:padding"))

    private val STEPS = floatArrayOf(
        500f, 400f, 300f, 200f, 100f, 90f, 80f, 70f, 60f, 50f, 40f, 30f, 20f, 10f,
        9f, 8f, 7f, 6f, 5f, 4f, 3f, 2f, 1f, 0.5f
    )
    private val POSITIVE = charArrayOf(
        '', '', '', '', '', '', '', '',
        '', '', '', '', '', '', '', '',
        '', '', '', '', '', '', '', ''
    )
    private val NEGATIVE = charArrayOf(
        '', '', '', '', '', '', '', '',
        '', '', '', '', '', '', '', '',
        '', '', '', '', '', '', '', ''
    )

    /** A run of `mcc:icon` glyphs, drawn untinted so the pack's own colours show through. */
    fun icon(glyphs: String): MutableComponent =
        Component.literal(glyphs).withStyle { style -> style.withFont(ICON).withColor(0xFFFFFF).withItalic(false) }

    /** Horizontal move using the pack's `minecraft:padding` space glyphs, rounded to half a pixel. */
    fun pad(amount: Float): MutableComponent {
        var left = Math.round(Math.abs(amount) * 2) / 2f
        val table = if (amount < 0) NEGATIVE else POSITIVE
        val builder = StringBuilder()
        for (index in STEPS.indices) {
            while (left >= STEPS[index]) {
                builder.append(table[index])
                left -= STEPS[index]
            }
        }
        return Component.literal(builder.toString()).withStyle { style -> style.withFont(PADDING) }
    }
}
