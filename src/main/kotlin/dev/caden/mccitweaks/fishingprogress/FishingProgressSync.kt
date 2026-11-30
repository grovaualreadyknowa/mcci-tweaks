package dev.caden.mccitweaks.fishingprogress

import dev.caden.mccitweaks.McciTweaksConfigStore
import java.util.Locale
import java.util.UUID
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft

/**
 * Keeps one cached Fish Collection per session. Synced when joining MCC Island and again when the A.N.G.L.R. Panel's
 * Fishing Progress page is opened, so the rows follow along as trophies are claimed, without hammering the API.
 */
internal object FishingProgressSync {
    private const val AUTOMATIC_COOLDOWN_MS = 60_000L
    private val LOCK = Any()
    private val API_CLIENT by lazy { FishingProgressApiClient() }

    @Volatile
    private var syncInProgress = false

    @Volatile
    private var status = StatusSnapshot(DisplayStatus.READY, "Enter an API key, then sync.")

    /** island id -> group key -> trophies claimed. */
    @Volatile
    private var earned: Map<String, Map<String, Int>> = emptyMap()

    @Volatile
    private var cachedFor: UUID? = null

    private var lastAutomaticAttempt = 0L

    fun register() {
        ClientPlayConnectionEvents.JOIN.register(ClientPlayConnectionEvents.Join { _, _, client ->
            requestAutomatic(client)
        })
        ClientPlayConnectionEvents.DISCONNECT.register(ClientPlayConnectionEvents.Disconnect { _, _ ->
            synchronized(LOCK) { lastAutomaticAttempt = 0L }
        })
    }

    /** The cached rows for one island, or null when nothing has been synced for the current player yet. */
    fun earnedFor(islandId: String): Map<String, Int>? {
        if (cachedFor == null || cachedFor != Minecraft.getInstance().gameProfile?.id()) return null
        return earned[islandId] ?: emptyMap()
    }

    fun hasData(): Boolean =
        cachedFor != null && cachedFor == Minecraft.getInstance().gameProfile?.id()

    fun requestAutomatic(client: Minecraft): Boolean {
        val config = McciTweaksConfigStore.get().fishingProgress
        if (!config.enabled || !config.usesApi() || apiKey().isBlank() || !isOnMccServer(client)) return false

        val now = System.currentTimeMillis()
        synchronized(LOCK) {
            if (syncInProgress || now - lastAutomaticAttempt < AUTOMATIC_COOLDOWN_MS) return false
            lastAutomaticAttempt = now
        }
        return start(client)
    }

    fun requestManual(): Boolean {
        val config = McciTweaksConfigStore.get().fishingProgress
        val problem = when {
            !config.enabled -> "Enable Fishing Progress Rows first."
            !config.usesApi() -> "Select API as the progress source."
            apiKey().isBlank() -> "Enter an MCC Island API key."
            else -> null
        }
        if (problem != null) {
            status = StatusSnapshot(DisplayStatus.NOT_CONFIGURED, problem)
            return false
        }
        synchronized(LOCK) { lastAutomaticAttempt = System.currentTimeMillis() }
        return start(Minecraft.getInstance())
    }

    fun keyChanged() {
        if (!syncInProgress) {
            status = StatusSnapshot(DisplayStatus.READY, "API key changed; sync to test it.")
        }
    }

    fun clearCachedData() {
        earned = emptyMap()
        cachedFor = null
        synchronized(LOCK) { lastAutomaticAttempt = 0L }
        status = StatusSnapshot(DisplayStatus.READY, "Cached collection cleared.")
    }

    fun isSyncInProgress(): Boolean = syncInProgress

    fun status(): StatusSnapshot = status

    /** The feature's own key, or the Material Market one, which is the same MCC Island account key. */
    fun apiKey(): String {
        val config = McciTweaksConfigStore.get()
        val own = config.fishingProgress.apiKey.trim()
        return if (own.isNotEmpty()) own else config.materialMarket.apiKey.trim()
    }

    private fun start(client: Minecraft): Boolean {
        val playerId: UUID? = client.gameProfile?.id()
        if (playerId == null) {
            status = StatusSnapshot(DisplayStatus.ERROR, "Minecraft profile UUID is unavailable.")
            return false
        }

        synchronized(LOCK) {
            if (syncInProgress) return false
            syncInProgress = true
        }
        status = StatusSnapshot(DisplayStatus.SYNCING, "Syncing Fish Collection...")

        API_CLIENT.fetchCollection(playerId, apiKey()).thenAccept { result ->
            try {
                client.execute { finish(playerId, result) }
            } catch (_: RuntimeException) {
                status = StatusSnapshot(DisplayStatus.ERROR, "Could not apply the API response.")
                markFinished()
            }
        }
        return true
    }

    private fun finish(playerId: UUID, result: FishingProgressApiClient.SyncResult) {
        try {
            status = if (result.successful()) {
                earned = result.earned
                cachedFor = playerId
                val islands = result.earned.size
                StatusSnapshot(
                    DisplayStatus.SUCCESS,
                    "Synced ${result.weights} weights across $islands island${if (islands == 1) "" else "s"}."
                )
            } else {
                failureStatus(result.status)
            }
        } finally {
            markFinished()
        }
    }

    private fun markFinished() {
        synchronized(LOCK) { syncInProgress = false }
    }

    private fun failureStatus(result: FishingProgressApiClient.Status): StatusSnapshot = when (result) {
        FishingProgressApiClient.Status.MISSING_KEY ->
            StatusSnapshot(DisplayStatus.NOT_CONFIGURED, "Enter an MCC Island API key.")
        FishingProgressApiClient.Status.INVALID_KEY ->
            StatusSnapshot(DisplayStatus.ERROR, "The MCC Island API key was rejected.")
        FishingProgressApiClient.Status.RATE_LIMITED ->
            StatusSnapshot(DisplayStatus.ERROR, "API rate limit reached; try again later.")
        FishingProgressApiClient.Status.PERMISSION_REQUIRED ->
            StatusSnapshot(DisplayStatus.ERROR, "Enable MCCI's in-game Collections API setting.")
        FishingProgressApiClient.Status.PLAYER_NOT_FOUND ->
            StatusSnapshot(DisplayStatus.ERROR, "MCC Island player data was not found.")
        FishingProgressApiClient.Status.CONNECTION_ERROR ->
            StatusSnapshot(DisplayStatus.ERROR, "Could not reach the MCC Island API.")
        FishingProgressApiClient.Status.MALFORMED_RESPONSE ->
            StatusSnapshot(DisplayStatus.ERROR, "The API returned an unreadable response.")
        FishingProgressApiClient.Status.API_ERROR ->
            StatusSnapshot(DisplayStatus.ERROR, "The MCC Island API returned an error.")
        FishingProgressApiClient.Status.SUCCESS ->
            StatusSnapshot(DisplayStatus.SUCCESS, "Fish Collection synced.")
    }

    private fun isOnMccServer(client: Minecraft): Boolean =
        client.currentServer?.ip?.lowercase(Locale.ROOT)?.contains("mccisland.net") == true

    enum class DisplayStatus {
        READY,
        NOT_CONFIGURED,
        SYNCING,
        SUCCESS,
        ERROR
    }

    data class StatusSnapshot(val type: DisplayStatus, val message: String)
}
