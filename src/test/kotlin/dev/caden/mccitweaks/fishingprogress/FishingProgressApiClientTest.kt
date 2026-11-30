package dev.caden.mccitweaks.fishingprogress

import java.net.URI
import java.util.UUID
import java.util.concurrent.CompletableFuture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FishingProgressApiClientTest {
    @Test
    fun `sends the key in the header only`() {
        var endpoint: URI? = null
        var headers: Map<String, String> = emptyMap()
        var body = ""
        val client = FishingProgressApiClient({ uri, sentHeaders, sentBody ->
            endpoint = uri
            headers = sentHeaders
            body = sentBody
            CompletableFuture.completedFuture(response(collection("[]")))
        }, "MCCI-Tweaks/test")

        val result = client.fetchCollection(PLAYER_ID, "secret-api-key").join()

        assertTrue(result.successful())
        assertEquals(FishingProgressApiClient.ENDPOINT, endpoint)
        assertEquals("secret-api-key", headers["X-API-Key"])
        assertEquals("MCCI-Tweaks/test", headers["User-Agent"])
        assertFalse(body.contains("secret-api-key"))
        assertTrue(body.contains(PLAYER_ID.toString()))
    }

    @Test
    fun `missing key never reaches the network`() {
        var called = false
        val client = FishingProgressApiClient({ _, _, _ ->
            called = true
            CompletableFuture.completedFuture(response(collection("[]")))
        }, "MCCI-Tweaks/test")

        val result = client.fetchCollection(PLAYER_ID, "   ").join()

        assertFalse(called)
        assertEquals(FishingProgressApiClient.Status.MISSING_KEY, result.status)
    }

    @Test
    fun `sums trophies into the island's day night and elusive rows`() {
        val records = """
            [
              ${record("Plain Goby", "Verdant Woods", "COMMON", "DAY", false, listOf("AVERAGE", "LARGE"))},
              ${record("Forest Cod", "Verdant Woods", "COMMON", "NIGHT", false, listOf("AVERAGE"))},
              ${record("Stone Salmon", "Verdant Woods", "COMMON", "ALWAYS", true, listOf("GARGANTUAN"))}
            ]
        """.trimIndent()

        val result = parse(collection(records))

        assertTrue(result.successful())
        assertEquals(4, result.weights)
        val island = result.earned.getValue("verdant_woods")
        assertEquals(14, island.getValue("day")) // common average + large = 6 + 8
        assertEquals(6, island.getValue("night"))
        assertEquals(12, island.getValue("always"))
    }

    @Test
    fun `grotto records land in the normal and elusive rows`() {
        val records = """
            [
              ${record("Mirror Carp", "Mirrored Oasis", "RARE", "ALWAYS", false, listOf("AVERAGE"))},
              ${record("Glass Eel", "Mirrored Oasis", "RARE", "ALWAYS", true, listOf("MASSIVE"))}
            ]
        """.trimIndent()

        val island = parse(collection(records)).earned.getValue("mirrored_oasis")

        assertEquals(12, island.getValue("normal"))
        assertEquals(20, island.getValue("elusive"))
    }

    @Test
    fun `records the bundled data does not know are reported, not counted`() {
        val records = "[${record("Shore Crab", "Temperate Crab Pots", "COMMON", "DAY", false, listOf("AVERAGE"))}]"

        val result = parse(collection(records))

        assertTrue(result.successful())
        assertEquals(0, result.weights)
        assertTrue(result.earned.isEmpty())
        assertEquals(setOf("Temperate Crab Pots"), result.unknownIslands)
    }

    @Test
    fun `a duplicate weight is only counted once`() {
        val records = "[${record("Plain Goby", "Verdant Woods", "COMMON", "DAY", false, listOf("AVERAGE", "AVERAGE"))}]"

        val result = parse(collection(records))

        assertEquals(1, result.weights)
        assertEquals(6, result.earned.getValue("verdant_woods").getValue("day"))
    }

    @Test
    fun `a hidden collection asks the player to turn the API setting on`() {
        val hidden = """{"data":{"player":{"collections":null}}}"""

        assertEquals(FishingProgressApiClient.Status.PERMISSION_REQUIRED, parse(hidden).status)
    }

    @Test
    fun `transport and graphql failures map to their own statuses`() {
        assertEquals(
            FishingProgressApiClient.Status.INVALID_KEY,
            parse("", statusCode = 401).status
        )
        assertEquals(
            FishingProgressApiClient.Status.RATE_LIMITED,
            parse("", statusCode = 429).status
        )
        assertEquals(
            FishingProgressApiClient.Status.PLAYER_NOT_FOUND,
            parse("""{"data":{"player":null}}""").status
        )
        assertEquals(
            FishingProgressApiClient.Status.RATE_LIMITED,
            parse("""{"errors":[{"message":"Rate limit exceeded"}]}""").status
        )
        assertEquals(
            FishingProgressApiClient.Status.MALFORMED_RESPONSE,
            parse("not json").status
        )
    }

    private fun parse(body: String, statusCode: Int = 200): FishingProgressApiClient.SyncResult =
        FishingProgressApiClient.parseResponse(FishingProgressApiClient.Response(statusCode, body))

    private fun response(body: String) = FishingProgressApiClient.Response(200, body)

    private fun collection(records: String): String =
        """{"data":{"player":{"collections":{"fish":$records}}}}"""

    private fun record(
        name: String,
        collection: String,
        rarity: String,
        catchTime: String,
        elusive: Boolean,
        weights: List<String>
    ): String {
        val weightJson = weights.joinToString(",") { """{"weight":"$it"}""" }
        return """
            {"fish":{"name":"$name","collection":"$collection","rarity":"$rarity",
            "catchTime":"$catchTime","elusive":$elusive},"weights":[$weightJson]}
        """.trimIndent().replace("\n", "")
    }

    private companion object {
        val PLAYER_ID: UUID = UUID.fromString("0c97e0ef-39c4-4c30-82fa-a2a1ba2224c5")
    }
}
