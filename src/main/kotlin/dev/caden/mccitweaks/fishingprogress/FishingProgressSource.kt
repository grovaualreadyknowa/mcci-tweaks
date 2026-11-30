package dev.caden.mccitweaks.fishingprogress

/** Where the claimed-trophy numbers behind the tooltip rows come from. */
enum class FishingProgressSource {
    /** Read off MCCI's own Fish Collection screens as they are opened. No API key needed. */
    SCRAPE,

    /** Fetched from the MCC Island API in one request. Needs an API key and MCCI's Collections API setting. */
    API
}
