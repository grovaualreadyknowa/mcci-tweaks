package dev.caden.mccitweaks.fishingprogress

import dev.caden.mccitweaks.McciTweaksConfigStore
import java.util.Locale
import java.util.function.Consumer
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/**
 * Adds a Day / Night / Elusive trophy breakdown to the island items in A.N.G.L.R. Panel -> Fishing Progress.
 *
 * MCCI's own island tooltip ends with the island's overall "Angler Trophies: x/y" and a bar; these rows split that
 * same total by catch time, which is the part the panel does not show. Ported from holy_water, which renders the same
 * rows on its own island items.
 *
 * The numbers behind the rows come from whichever source is configured: scraping MCCI's Fish Collection screens, or
 * the MCC Island API.
 */
object FishingProgress {
    /** MCCI's screen titles are glyph-padded, so match on the plain words they still contain. */
    private const val PANEL_TITLE = "A.N.G.L.R. PANEL"
    private const val PROGRESS_TITLE = "FISHING PROGRESS"

    @JvmStatic
    fun register() {
        FishCollectionScraper.register()
        FishingProgressSync.register()
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (isFishingProgress(screen) && McciTweaksConfigStore.get().fishingProgress.usesApi()) {
                FishingProgressSync.requestAutomatic(Minecraft.getInstance())
            }
        }
    }

    @JvmStatic
    fun modifyTooltip(stack: ItemStack, consumer: Consumer<Component>) {
        val config = McciTweaksConfigStore.get().fishingProgress
        if (!config.enabled || !isOnMccServer()) return

        val client = Minecraft.getInstance()
        if (!isFishingProgress(client.gui.screen())) return

        // Island items are named after the island; the crab pot and research items in the same panel do not match.
        val island = FishData.islandByDisplayName(stack.hoverName.string) ?: return

        val earned = earnedFor(config, island.id)
        if (earned.isNullOrEmpty()) {
            consumer.accept(Component.empty())
            consumer.accept(Component.literal(guidance(config, island.id)).withStyle(ChatFormatting.GRAY))
            return
        }

        val font = client.font ?: return
        TimeTrophyRows.lines(island, earned, font, config.showBars).forEach(consumer::accept)

        if (config.usesScraping()) {
            val (scraped, total) = FishCollectionScraper.progressFor(island.id)
            if (scraped < total) {
                consumer.accept(
                    Component.literal("MCCI Tweaks: $scraped/$total fish scanned; open this island's collection.")
                        .withStyle(ChatFormatting.GRAY)
                )
            }
        }
    }

    private fun earnedFor(config: FishingProgressConfig, islandId: String): Map<String, Int>? =
        if (config.usesScraping()) {
            FishCollectionScraper.earnedFor(islandId)
        } else {
            FishingProgressSync.earnedFor(islandId)
        }

    private fun guidance(config: FishingProgressConfig, islandId: String): String = if (config.usesScraping()) {
        val (_, total) = FishCollectionScraper.progressFor(islandId)
        "MCCI Tweaks: 0/$total fish scanned; open this island's collection once."
    } else {
        "MCCI Tweaks: no collection cached; open settings and sync."
    }

    private fun isFishingProgress(screen: Screen?): Boolean {
        val title = screen?.title?.string?.uppercase(Locale.ROOT) ?: return false
        return title.contains(PANEL_TITLE) && title.contains(PROGRESS_TITLE)
    }

    private fun isOnMccServer(): Boolean =
        Minecraft.getInstance().currentServer?.ip?.lowercase(Locale.ROOT)?.contains("mccisland.net") == true
}
