package dev.caden.mccitweaks.fishingprogress

class FishingProgressConfig {
    var enabled: Boolean = true

    /** Where the claimed-trophy numbers come from. Scraping needs no key, so it is the default. */
    var source: FishingProgressSource = FishingProgressSource.SCRAPE

    /** Own MCC Island API key; blank means fall back to the Material Market key, since it is the same account key. */
    var apiKey: String = ""

    /** Draw the segmented bars. Off gives the same numbers as plain text, for packs without MCCI's icon font. */
    var showBars: Boolean = true

    /** Logs what scraping read, and the lore of anything that looked like a fish but did not parse. */
    var debugLogging: Boolean = false

    /** Gson can leave these null when the file has a missing or unknown value. */
    @Suppress("SENSELESS_COMPARISON")
    fun applyDefaults() {
        if (source == null) source = FishingProgressSource.SCRAPE
        if (apiKey == null) apiKey = ""
    }

    fun usesScraping(): Boolean = source == FishingProgressSource.SCRAPE

    fun usesApi(): Boolean = source == FishingProgressSource.API

    fun copy(): FishingProgressConfig = FishingProgressConfig().also { it.copyFrom(this) }

    fun copyFrom(other: FishingProgressConfig) {
        enabled = other.enabled
        source = other.source
        apiKey = other.apiKey
        showBars = other.showBars
        debugLogging = other.debugLogging
    }
}
