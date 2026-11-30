package dev.caden.mccitweaks.fishingprogress

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.caden.mccitweaks.McciTweaksMod
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CompletableFuture
import net.fabricmc.loader.api.FabricLoader

/**
 * Reads a player's Fish Collection from the MCC Island API (https://api.mccisland.net/graphql).
 *
 * The API reports each fish the player has caught together with its island, rarity, catch time and elusive flag, so
 * the trophies claimed per row can be summed straight from the response; the bundled [FishData] supplies the totals
 * those are measured against.
 */
internal class FishingProgressApiClient(
    private val transport: Transport = JdkTransport(),
    private val userAgent: String = createUserAgent()
) {
    fun fetchCollection(playerId: UUID, apiKey: String?): CompletableFuture<SyncResult> {
        val normalizedKey = apiKey?.trim().orEmpty()
        if (normalizedKey.isEmpty()) {
            return CompletableFuture.completedFuture(SyncResult.failure(Status.MISSING_KEY))
        }

        val requestBody = JsonObject().apply {
            addProperty("query", QUERY)
            add("variables", JsonObject().apply { addProperty("uuid", playerId.toString()) })
        }

        val headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "X-API-Key" to normalizedKey,
            "User-Agent" to userAgent
        )

        return try {
            transport.post(ENDPOINT, headers, requestBody.toString())
                .handle { response, failure ->
                    if (failure != null) SyncResult.failure(Status.CONNECTION_ERROR) else parseResponse(response)
                }
        } catch (_: Exception) {
            CompletableFuture.completedFuture(SyncResult.failure(Status.CONNECTION_ERROR))
        }
    }

    enum class Status {
        SUCCESS,
        MISSING_KEY,
        INVALID_KEY,
        RATE_LIMITED,
        PERMISSION_REQUIRED,
        PLAYER_NOT_FOUND,
        API_ERROR,
        CONNECTION_ERROR,
        MALFORMED_RESPONSE
    }

    /**
     * @param earned trophies claimed, keyed by island id then by that island's row group key.
     * @param weights how many fish weights the response covered, for the status line.
     * @param unknownIslands collections the API named that the bundled data does not know.
     */
    data class SyncResult(
        val status: Status,
        val earned: Map<String, Map<String, Int>>,
        val weights: Int = 0,
        val unknownIslands: Set<String> = emptySet()
    ) {
        fun successful(): Boolean = status == Status.SUCCESS

        companion object {
            fun success(earned: Map<String, Map<String, Int>>, weights: Int, unknownIslands: Set<String>) =
                SyncResult(Status.SUCCESS, earned, weights, unknownIslands)

            fun failure(status: Status) = SyncResult(status, emptyMap())
        }
    }

    data class Response(val statusCode: Int, val body: String)

    fun interface Transport {
        fun post(endpoint: URI, headers: Map<String, String>, body: String): CompletableFuture<Response>
    }

    private class JdkTransport : Transport {
        private val client: HttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()

        override fun post(endpoint: URI, headers: Map<String, String>, body: String): CompletableFuture<Response> {
            val builder = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(body))
            headers.forEach { (name, value) -> builder.header(name, value) }
            return client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString())
                .thenApply { response -> Response(response.statusCode(), response.body()) }
        }
    }

    companion object {
        val ENDPOINT: URI = URI.create("https://api.mccisland.net/graphql")

        val QUERY: String = """
            query FishingProgress(${'$'}uuid: UUID!) {
              player(uuid: ${'$'}uuid) {
                collections {
                  fish {
                    fish {
                      name
                      collection
                      rarity
                      catchTime
                      elusive
                    }
                    weights {
                      weight
                    }
                  }
                }
              }
            }
            """.trimIndent() + "\n"

        internal fun parseResponse(response: Response): SyncResult {
            when {
                response.statusCode == 401 || response.statusCode == 403 -> return SyncResult.failure(Status.INVALID_KEY)
                response.statusCode == 429 -> return SyncResult.failure(Status.RATE_LIMITED)
                response.statusCode !in 200..299 -> return SyncResult.failure(Status.API_ERROR)
            }

            return try {
                val root = JsonParser.parseString(response.body).asJsonObject
                val errors = optionalArray(root, "errors")
                if (errors != null && !errors.isEmpty) {
                    return SyncResult.failure(classifyGraphQlErrors(errors))
                }

                val data = requiredObject(root, "data")
                val playerElement = data.get("player")
                if (playerElement == null || playerElement.isJsonNull) {
                    return SyncResult.failure(Status.PLAYER_NOT_FOUND)
                }

                val collections = optionalObject(playerElement.asJsonObject, "collections")
                    ?: return SyncResult.failure(Status.PERMISSION_REQUIRED)
                val records = optionalArray(collections, "fish")
                    ?: return SyncResult.failure(Status.PERMISSION_REQUIRED)

                val earned = LinkedHashMap<String, MutableMap<String, Int>>()
                val unknownIslands = LinkedHashSet<String>()
                var weights = 0
                for (element in records) {
                    weights += mergeRecord(element.asJsonObject, earned, unknownIslands)
                }
                SyncResult.success(earned, weights, unknownIslands)
            } catch (_: Exception) {
                SyncResult.failure(Status.MALFORMED_RESPONSE)
            }
        }

        /** Adds one API record's trophies to [earned]; returns how many weights it contributed. */
        private fun mergeRecord(
            record: JsonObject,
            earned: MutableMap<String, MutableMap<String, Int>>,
            unknownIslands: MutableSet<String>
        ): Int {
            val fish = optionalObject(record, "fish") ?: return 0
            val weights = optionalArray(record, "weights") ?: return 0
            if (weights.isEmpty) return 0

            // Crabs share this collection; they report no island the bundled fish data knows, so they drop out here.
            val collection = optionalString(fish, "collection") ?: return 0
            val island = FishData.island(FishData.slug(collection))
            if (island == null) {
                unknownIslands += collection
                return 0
            }

            val time = optionalString(fish, "catchTime")?.lowercase(Locale.ROOT) ?: return 0
            val elusive = fish.get("elusive")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
            val trophies = FishData.trophiesFor(optionalString(fish, "rarity"))
            val group = island.groupOf(time, elusive)

            var counted = 0
            val seen = HashSet<String>()
            for (weightElement in weights) {
                val weight = optionalString(weightElement.asJsonObject, "weight")?.lowercase(Locale.ROOT) ?: continue
                val index = FishData.WEIGHTS.indexOf(weight)
                if (index < 0 || !seen.add(weight)) continue
                earned.getOrPut(island.id) { LinkedHashMap() }
                    .merge(group, trophies[index], Int::plus)
                counted++
            }
            return counted
        }

        private fun requiredObject(parent: JsonObject, name: String): JsonObject {
            val element = parent.get(name)
            require(element != null && !element.isJsonNull && element.isJsonObject) { "Missing object: $name" }
            return element.asJsonObject
        }

        private fun optionalObject(parent: JsonObject, name: String): JsonObject? {
            val element = parent.get(name)
            if (element == null || element.isJsonNull) return null
            require(element.isJsonObject) { "Expected object: $name" }
            return element.asJsonObject
        }

        private fun optionalArray(parent: JsonObject, name: String): JsonArray? {
            val element = parent.get(name)
            if (element == null || element.isJsonNull) return null
            require(element.isJsonArray) { "Expected array: $name" }
            return element.asJsonArray
        }

        private fun optionalString(parent: JsonObject, name: String): String? {
            val element = parent.get(name)
            if (element == null || element.isJsonNull) return null
            return element.asString.trim().takeIf { it.isNotEmpty() }
        }

        private fun classifyGraphQlErrors(errors: JsonArray): Status {
            val combined = errors
                .filter { it.isJsonObject }
                .mapNotNull { it.asJsonObject.get("message") }
                .filter { it.isJsonPrimitive }
                .joinToString("") { " " + it.asString.lowercase(Locale.ROOT) }

            return when {
                combined.contains("rate") && combined.contains("limit") -> Status.RATE_LIMITED
                listOf("api key", "unauthor", "forbidden", "authentication").any(combined::contains) -> Status.INVALID_KEY
                listOf("collection", "permission", "disabled").any(combined::contains) -> Status.PERMISSION_REQUIRED
                else -> Status.API_ERROR
            }
        }

        private fun createUserAgent(): String {
            val version = FabricLoader.getInstance()
                .getModContainer(McciTweaksMod.MOD_ID)
                .map { it.metadata.version.friendlyString }
                .orElse("unknown")
            return "MCCI-Tweaks/$version (Minecraft client mod)"
        }
    }
}
