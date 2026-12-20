package com.nasdroid.api.websocket.app

import com.nasdroid.api.websocket.jsonrpc.FakeRpcResponse
import com.nasdroid.api.websocket.jsonrpc.FakeWebSocketSession
import com.nasdroid.api.websocket.jsonrpc.JsonRpcSerializer
import com.nasdroid.api.websocket.jsonrpc.JsonRpcWebsocketClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class JsonRpcAppApiTest {

    @Test
    fun `available categories and query parse docker compose DTOs including date variants`() = runTest {
        val availableJson = JsonRpcSerializer.parseToJsonElement(
            """
            [
              {
                "name": "plex",
                "title": "Plex",
                "categories": ["media"],
                "last_update": "2025-05-01T12:00:00Z",
                "catalog": "TRUENAS",
                "train": "stable"
              },
              {
                "name": "nextcloud",
                "title": "Nextcloud",
                "categories": ["productivity"],
                "last_update": 1700000000000,
                "catalog": "TRUENAS",
                "train": "community"
              },
              {
                "name": "jellyfin",
                "title": "Jellyfin",
                "categories": ["media"],
                "last_update": { "${'$'}date": 1700000001000 },
                "catalog": "TRUENAS",
                "train": "stable"
              }
            ]
            """.trimIndent()
        )
        val installedJson = JsonRpcSerializer.parseToJsonElement(
            """
            [
              {
                "id": "plex",
                "name": "plex",
                "state": "RUNNING",
                "human_version": "1.41.0_1.0.0",
                "version": "1.0.0",
                "upgrade_available": true,
                "metadata": {
                  "name": "plex",
                  "train": "stable",
                  "app_version": "1.41.0"
                }
              }
            ]
            """.trimIndent()
        )
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "app.available" -> FakeRpcResponse.Result(availableJson)
                "app.categories" -> FakeRpcResponse.Result(
                    buildJsonArray {
                        add(JsonPrimitive("media"))
                        add(JsonPrimitive("productivity"))
                    }
                )
                "app.query" -> FakeRpcResponse.Result(installedJson)
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAppApi(client)

        val apps = api.available()
        assertEquals(3, apps.size)
        assertEquals(1700000000000L, apps[1].lastUpdate)
        assertEquals(1700000001000L, apps[2].lastUpdate)
        assertEquals(listOf("media", "productivity"), api.categories())

        val installed = api.query()
        assertEquals(1, installed.size)
        assertEquals(InstalledApp.State.RUNNING, installed[0].state)
        assertEquals(true, installed[0].upgradeAvailable)
        client.disconnect()
    }

    @Test
    fun `start stop delete rollbackVersions and rollback send expected params`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "app.start" -> {
                    assertEquals("plex", request.params[0].jsonPrimitive.content)
                    FakeRpcResponse.Result(JsonPrimitive(10))
                }
                "app.stop" -> {
                    assertEquals("plex", request.params[0].jsonPrimitive.content)
                    FakeRpcResponse.Result(JsonPrimitive(11))
                }
                "app.delete" -> {
                    assertEquals("plex", request.params[0].jsonPrimitive.content)
                    val options = request.params[1].jsonObject
                    assertEquals(false, options["remove_images"]?.jsonPrimitive?.boolean)
                    assertEquals(true, options["remove_ix_volumes"]?.jsonPrimitive?.boolean)
                    FakeRpcResponse.Result(JsonPrimitive(12))
                }
                "app.rollback_versions" -> FakeRpcResponse.Result(
                    buildJsonArray { add(JsonPrimitive("1.0.0")) }
                )
                "app.rollback" -> {
                    assertEquals("plex", request.params[0].jsonPrimitive.content)
                    val options = request.params[1].jsonObject
                    assertEquals("1.0.0", options["app_version"]?.jsonPrimitive?.content)
                    assertEquals(true, options["rollback_snapshot"]?.jsonPrimitive?.boolean)
                    FakeRpcResponse.Result(JsonPrimitive(13))
                }
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAppApi(client)

        assertEquals(10, api.start("plex"))
        assertEquals(11, api.stop("plex"))
        assertEquals(12, api.delete("plex", removeImages = false, removeIxVolumes = true))
        assertEquals(listOf("1.0.0"), api.rollbackVersions("plex"))
        assertEquals(13, api.rollback("plex", appVersion = "1.0.0", rollbackSnapshot = true))
        client.disconnect()
    }

    @Test
    fun `containerIds falls back to getInstance active workloads on MethodCallError`() = runTest {
        val instanceJson = JsonRpcSerializer.parseToJsonElement(
            """
            {
              "id": "plex",
              "name": "plex",
              "state": "RUNNING",
              "active_workloads": {
                "container_details": [
                  {
                    "id": "cid-1",
                    "service_name": "plex-svc",
                    "image": "plexinc/pms-docker:latest",
                    "state": "running"
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "app.container_ids" -> FakeRpcResponse.Error(-32601, "Method not available")
                "app.get_instance" -> FakeRpcResponse.Result(instanceJson)
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAppApi(client)

        val containers = api.containerIds("plex")
        assertEquals(setOf("cid-1"), containers.keys)
        assertEquals("plex-svc", containers.getValue("cid-1").serviceName)
        client.disconnect()
    }
}
