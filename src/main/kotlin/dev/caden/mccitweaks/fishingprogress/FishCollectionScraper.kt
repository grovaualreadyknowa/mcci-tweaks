package dev.caden.mccitweaks.fishingprogress

import dev.caden.mccitweaks.McciTweaksConfigStore
import dev.caden.mccitweaks.McciTweaksMod
import java.util.Locale
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack

/**
 * Reads the Fish Collection off MCCI's own screens, so the rows work without an API key.
 *
 * Any container screen is a candidate: a slot counts when its lore parses as a fish, which keeps this working whatever
 * MCCI titles the page and wherever in the panel it sits. Slots arrive a little after a screen opens and change as
 * pages are flipped, so the scan keeps running on a tick while the screen is open rather than firing once.
 */
internal object FishCollectionScraper {
    private const val SCAN_INTERVAL_TICKS = 10

    private var ticksUntilScan = 0
    private var dirty = false

    /** Fish read since the client started, for the config screen's status line. */
    @Volatile
    private var lastScanAdded = 0

    fun register() {
        FishCollectionStore.load()
        ClientTickEvents.END_CLIENT_TICK.register { client -> handleTick(client) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { flush() }
    }

    fun earnedFor(islandId: String): Map<String, Int>? {
        val playerId = currentPlayerId() ?: return null
        return FishCollectionStore.earnedFor(playerId, islandId)
    }

    /** How many of an island's fish have been scraped, against how many it has. */
    fun progressFor(islandId: String): Pair<Int, Int> {
        val island = FishData.island(islandId) ?: return 0 to 0
        val playerId = currentPlayerId() ?: return 0 to island.fish.size
        return FishCollectionStore.countFor(playerId, islandId) to island.fish.size
    }

    fun scrapedCount(): Int = currentPlayerId()?.let(FishCollectionStore::totalCount) ?: 0

    fun lastScanAdded(): Int = lastScanAdded

    fun clearScrapedData() {
        currentPlayerId()?.let(FishCollectionStore::clear)
        lastScanAdded = 0
        dirty = false
    }

    private fun handleTick(client: Minecraft) {
        val config = McciTweaksConfigStore.get().fishingProgress
        if (!config.enabled || config.source != FishingProgressSource.SCRAPE) return
        if (!isOnMccServer(client)) {
            flush()
            return
        }

        val screen = client.gui.screen() as? AbstractContainerScreen<*>
        if (screen == null) {
            flush()
            return
        }

        if (ticksUntilScan-- > 0) return
        ticksUntilScan = SCAN_INTERVAL_TICKS
        scan(screen, config.debugLogging)
    }

    private fun scan(screen: AbstractContainerScreen<*>, debugLogging: Boolean) {
        val playerId = currentPlayerId() ?: return
        var added = 0
        for (slot in screen.menu.slots) {
            val stack = slot.item
            if (stack.isEmpty) continue
            val parsed = parse(stack)
            if (parsed == null) {
                if (debugLogging) logUnparsed(stack)
                continue
            }
            val key = FishData.slug(FishLoreParser.clean(stack.hoverName.string))
            if (key.isEmpty()) continue
            val entry = FishCollectionStore.FishEntry(
                parsed.island,
                parsed.group,
                parsed.earned,
                parsed.max,
                System.currentTimeMillis()
            )
            if (FishCollectionStore.put(playerId, key, entry)) {
                added++
                dirty = true
            }
        }
        if (added > 0) {
            lastScanAdded = added
            if (debugLogging) {
                McciTweaksMod.LOGGER.info("Fishing progress scraped {} fish from '{}'.", added, screen.title.string)
            }
        }
    }

    private fun parse(stack: ItemStack): FishLoreParser.Parsed? {
        val lore = stack.get(DataComponents.LORE) ?: return null
        val lines = lore.styledLines().map { it.string }
        if (lines.isEmpty()) return null
        return FishLoreParser.parse(FishLoreParser.clean(stack.hoverName.string), lines)
    }

    /**
     * Logs the lore of an item that looks like a fish but did not parse, so a lore layout this parser does not know
     * can be read out of the log instead of guessed at.
     */
    private fun logUnparsed(stack: ItemStack) {
        val lore = stack.get(DataComponents.LORE) ?: return
        val lines = lore.styledLines().map { FishLoreParser.clean(it.string) }
        val looksLikeFish = lines.any { line ->
            line.contains("Weights Caught", ignoreCase = true) || line.contains("Angler Trophies", ignoreCase = true)
        }
        if (!looksLikeFish) return
        McciTweaksMod.LOGGER.info(
            "Fishing progress could not read '{}'; lore was {}.",
            FishLoreParser.clean(stack.hoverName.string),
            lines.filter { it.isNotEmpty() }
        )
    }

    private fun flush() {
        ticksUntilScan = 0
        if (dirty) {
            dirty = false
            FishCollectionStore.save()
        }
    }

    private fun currentPlayerId(): String? = Minecraft.getInstance().gameProfile?.id()?.toString()

    private fun isOnMccServer(client: Minecraft): Boolean =
        client.currentServer?.ip?.lowercase(Locale.ROOT)?.contains("mccisland.net") == true
}
