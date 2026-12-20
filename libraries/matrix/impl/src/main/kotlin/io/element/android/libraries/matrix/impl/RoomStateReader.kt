/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl

import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.matrix.rustcomponents.sdk.Session
import timber.log.Timber
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Reads the current state of a room straight from the homeserver, for the state the Rust SDK does not expose, such as widgets.
 */
internal object RoomStateReader {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Reads the state events of type [eventType] in [roomId].
     *
     * [sessionProvider] gives the session to use. It is asked again after an expired token, because the
     * SDK rotates tokens on its own: a snapshot taken before the call can already be rejected by the homeserver.
     */
    suspend fun read(sessionProvider: () -> Session, roomId: String, eventType: String): List<String> {
        val encodedRoomId = URLEncoder.encode(roomId, Charsets.UTF_8.name())
        val body = get(sessionProvider, "/_matrix/client/v3/rooms/$encodedRoomId/state")
        return json.parseToJsonElement(body)
            .let { it as? JsonArray }
            .orEmpty()
            .filterIsInstance<JsonObject>()
            .filter { event -> event["type"]?.jsonPrimitive?.content == eventType }
            // A state event with empty content is a deleted one
            .filter { event -> (event["content"] as? JsonObject)?.isNotEmpty() == true }
            .map { it.toString() }
    }

    /**
     * Reads the current state events of the [eventTypes] in every joined room at once, with a filtered initial `/sync`.
     *
     * @return the raw JSON of the events, by room id, for the rooms that have at least one of them.
     */
    suspend fun readAcrossJoinedRooms(sessionProvider: () -> Session, eventTypes: List<String>): Map<String, List<String>> {
        val types = JsonArray(eventTypes.map(::JsonPrimitive))
        val nothing = buildJsonObject { put("not_types", JsonArray(listOf(JsonPrimitive("*")))) }
        val filter = buildJsonObject {
            put("presence", nothing)
            put("account_data", nothing)
            put(
                "room",
                buildJsonObject {
                    put("state", buildJsonObject {
                        put("types", types)
                        put("lazy_load_members", JsonPrimitive(false))
                    })
                    put("timeline", buildJsonObject {
                        put("types", types)
                        put("limit", JsonPrimitive(1))
                    })
                    put("ephemeral", nothing)
                    put("account_data", nothing)
                    put("include_leave", JsonPrimitive(false))
                }
            )
        }
        val query = "filter=" + URLEncoder.encode(filter.toString(), Charsets.UTF_8.name()) + "&timeout=0&set_presence=offline"
        val body = get(sessionProvider, "/_matrix/client/v3/sync?$query", SYNC_READ_TIMEOUT_MS)
        return parseJoinedRoomsState(body, eventTypes)
    }

    /** Picks the current state events of the [eventTypes] out of a `/sync` response, by room. */
    internal fun parseJoinedRoomsState(body: String, eventTypes: List<String>): Map<String, List<String>> {
        val joined = (json.parseToJsonElement(body) as? JsonObject)
            ?.let { it["rooms"] as? JsonObject }
            ?.let { it["join"] as? JsonObject }
            .orEmpty()
        return joined.mapValues { (_, room) ->
            val sections = listOf("state", "timeline").mapNotNull { ((room as? JsonObject)?.get(it) as? JsonObject)?.get("events") as? JsonArray }
            sections.flatten()
                .filterIsInstance<JsonObject>()
                .filter { event -> event["state_key"] != null && event["type"]?.jsonPrimitive?.content in eventTypes }
                // The latest event wins for each type and state key
                .associateBy { event -> event["type"]?.jsonPrimitive?.content to event["state_key"]?.jsonPrimitive?.content }
                .values
                .filter { event -> (event["content"] as? JsonObject)?.isNotEmpty() == true }
                .map { it.toString() }
        }.filterValues { it.isNotEmpty() }
    }

    /** Reads the TURN servers the homeserver offers this user, as its raw JSON. */
    suspend fun readTurnServers(sessionProvider: () -> Session): String {
        return get(sessionProvider, "/_matrix/client/v3/voip/turnServer")
    }

    private suspend fun get(sessionProvider: () -> Session, path: String, readTimeoutMs: Int = READ_TIMEOUT_MS): String {
        return try {
            getOnce(sessionProvider(), path, readTimeoutMs)
        } catch (expired: ExpiredTokenException) {
            Timber.w("The token was rejected, trying again with a fresh one")
            // Give the SDK, which rotates the token on its own, a moment to publish the new one
            delay(TOKEN_REFRESH_DELAY_MS)
            getOnce(sessionProvider(), path, readTimeoutMs)
        }
    }

    private const val TOKEN_REFRESH_DELAY_MS = 500L
    private const val READ_TIMEOUT_MS = 30_000

    // An initial sync can take the homeserver a while on a big account, even filtered
    private const val SYNC_READ_TIMEOUT_MS = 120_000

    private class ExpiredTokenException : Exception()

    private fun getOnce(session: Session, path: String, readTimeoutMs: Int): String {
        val url = URL("${session.homeserverUrl.trimEnd('/')}$path")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15_000
            connection.readTimeout = readTimeoutMs
            connection.setRequestProperty("Authorization", "Bearer ${session.accessToken}")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED) {
                throw ExpiredTokenException()
            }
            if (code !in 200..299) {
                error("Failed to read $path: HTTP $code")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
