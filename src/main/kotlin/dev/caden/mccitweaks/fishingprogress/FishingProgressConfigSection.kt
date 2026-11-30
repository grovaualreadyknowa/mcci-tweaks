package dev.caden.mccitweaks.fishingprogress

import dev.caden.mccitweaks.ui.ConfigList
import dev.caden.mccitweaks.ui.CycleWidget
import dev.caden.mccitweaks.ui.ToggleWidget
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.util.FormattedCharSequence

/** Builds the Fishing Progress rows of the config screen; lives here so the API sync stays internal. */
object FishingProgressConfigSection {
    private const val HINT_COLOR = 0xFFB8C4E0.toInt()
    private val API_KEY_LABEL: Component = Component.literal("MCC Island API Key")
    private val SYNC_LABEL: Component = Component.literal("Sync Now / Test API")

    @JvmStatic
    fun addTo(list: ConfigList, config: FishingProgressConfig, font: Font) {
        config.applyDefaults()

        list.beginSection(Component.literal("Trophies by Time"))
        list.addOption(ToggleWidget(Component.literal("Enabled"), { config.enabled }, { config.enabled = it }, true))
        list.addOption(
            ToggleWidget(Component.literal("Show Progress Bars"), { config.showBars }, { config.showBars = it }, true)
        )
        list.addOption(
            CycleWidget(
                Component.literal("Progress Source"),
                FishingProgressSource.entries,
                { config.source },
                { value ->
                    config.source = value
                    list.refresh()
                },
                { value -> Component.literal(if (value == FishingProgressSource.API) "API" else "Scrape") },
                FishingProgressSource.SCRAPE
            )
        )
        list.addOption(
            ToggleWidget(
                Component.literal("Debug Logging"),
                { config.debugLogging },
                { config.debugLogging = it },
                false
            )
        )
        list.addText(
            { Component.literal("Splits an island's Angler Trophies by Day, Night and Elusive") },
            { HINT_COLOR }
        )
        list.addText(
            { Component.literal("on its A.N.G.L.R. Panel -> Fishing Progress tooltip.") },
            { HINT_COLOR }
        )

        addScrapeRows(list, config)
        addApiRows(list, config, font)
    }

    private fun addScrapeRows(list: ConfigList, config: FishingProgressConfig) {
        list.beginSection(Component.literal("Scraping"), config::usesScraping)
        list.addText(
            { Component.literal("Reads your Fish Collection off MCCI's own screens, so no") },
            { HINT_COLOR },
            config::usesScraping
        )
        list.addText(
            { Component.literal("API key is needed. Open each island's collection once; what") },
            { HINT_COLOR },
            config::usesScraping
        )
        list.addText(
            { Component.literal("it reads is saved, and updates as you claim more trophies.") },
            { HINT_COLOR },
            config::usesScraping
        )

        val clearScrape = Button.builder(scrapeClearText()) { button ->
            FishCollectionScraper.clearScrapedData()
            button.message = scrapeClearText()
        }.build()
        list.addWidget(clearScrape, config::usesScraping)

        list.addText({ Component.literal(scrapeStatus()) }, { scrapeStatusColor() }, config::usesScraping)

        list.addTickHandler {
            if (config.usesScraping()) {
                clearScrape.active = FishCollectionScraper.scrapedCount() > 0
                clearScrape.message = scrapeClearText()
            }
        }
    }

    private fun addApiRows(list: ConfigList, config: FishingProgressConfig, font: Font) {
        list.beginSection(API_KEY_LABEL, config::usesApi)

        val apiKeyBox = MaskedEditBox(font).apply {
            setMaxLength(256)
            setHint(Component.literal("Blank: reuse the Material Market key"))
            value = config.apiKey
            setResponder { value ->
                config.apiKey = value
                FishingProgressSync.keyChanged()
            }
        }
        list.addWidget(apiKeyBox, config::usesApi)

        val syncButton = Button.builder(SYNC_LABEL) {
            config.apiKey = apiKeyBox.value.trim()
            apiKeyBox.value = config.apiKey
            FishingProgressSync.requestManual()
        }.build()
        list.addWidget(syncButton, config::usesApi)

        val clearButton = Button.builder(Component.literal("Clear Cached Collection")) {
            FishingProgressSync.clearCachedData()
        }.build()
        list.addWidget(clearButton, config::usesApi)

        list.addText({ Component.literal("Get a key at gateway.noxcrew.com") }, { HINT_COLOR }, config::usesApi)
        list.addText(
            { Component.literal("In MCCI, enable the Collections API setting.") },
            { HINT_COLOR },
            config::usesApi
        )
        list.addText(
            { Component.literal(FishingProgressSync.status().message) },
            { statusColor(FishingProgressSync.status().type) },
            config::usesApi
        )

        list.addTickHandler {
            if (!config.usesApi()) return@addTickHandler
            val syncing = FishingProgressSync.isSyncInProgress()
            apiKeyBox.setEditable(!syncing)
            clearButton.active = !syncing && FishingProgressSync.hasData()
            syncButton.active = config.enabled && FishingProgressSync.apiKey().isNotBlank() && !syncing
            syncButton.message = if (syncing) Component.literal("Syncing...") else SYNC_LABEL
        }
    }

    /** Lets the config screen tell the sync task that the stored key was replaced from outside this section. */
    @JvmStatic
    fun notifyApiKeyChanged() {
        FishingProgressSync.keyChanged()
    }

    private fun scrapeClearText(): Component =
        Component.literal("Clear Scanned Fish (${FishCollectionScraper.scrapedCount()} scanned)")

    private fun scrapeStatus(): String {
        val scanned = FishCollectionScraper.scrapedCount()
        return if (scanned == 0) {
            "Nothing scanned yet; open a Fish Collection screen on MCCI."
        } else {
            "$scanned of 216 fish scanned."
        }
    }

    private fun scrapeStatusColor(): Int =
        if (FishCollectionScraper.scrapedCount() > 0) 0xFF80E080.toInt() else HINT_COLOR

    private fun statusColor(status: FishingProgressSync.DisplayStatus): Int = when (status) {
        FishingProgressSync.DisplayStatus.SUCCESS -> 0xFF80E080.toInt()
        FishingProgressSync.DisplayStatus.ERROR -> 0xFFFF8080.toInt()
        FishingProgressSync.DisplayStatus.SYNCING -> 0xFFFFFF80.toInt()
        FishingProgressSync.DisplayStatus.READY, FishingProgressSync.DisplayStatus.NOT_CONFIGURED -> HINT_COLOR
    }

    private class MaskedEditBox(font: Font) : EditBox(font, 0, 0, 310, 20, API_KEY_LABEL) {
        init {
            addFormatter { text, _ -> FormattedCharSequence.forward("*".repeat(text.length), Style.EMPTY) }
        }

        override fun createNarrationMessage(): MutableComponent =
            Component.literal("MCC Island API key field; contents hidden")
    }
}
