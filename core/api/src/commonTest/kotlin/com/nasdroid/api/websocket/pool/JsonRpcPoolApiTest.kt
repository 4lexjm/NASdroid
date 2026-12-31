package com.nasdroid.api.websocket.pool

import com.nasdroid.api.websocket.jsonrpc.FakeRpcResponse
import com.nasdroid.api.websocket.jsonrpc.FakeWebSocketSession
import com.nasdroid.api.websocket.jsonrpc.JsonRpcSerializer
import com.nasdroid.api.websocket.jsonrpc.JsonRpcWebsocketClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class JsonRpcPoolApiTest {

    private val poolJson = JsonRpcSerializer.parseToJsonElement(
        """
        {
          "id": 1,
          "name": "tank",
          "status": "ONLINE",
          "size": 4000000000000,
          "allocated": 1000000000000,
          "free": 3000000000000
        }
        """.trimIndent()
    )

    @Test
    fun `getPools getPool findPoolsToImport importPool and scrubPool call expected methods`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "pool.query" -> FakeRpcResponse.Result(
                    JsonRpcSerializer.parseToJsonElement("[$poolJson]")
                )
                "pool.get_instance" -> {
                    assertEquals("1", request.params[0].jsonPrimitive.content)
                    FakeRpcResponse.Result(poolJson)
                }
                "pool.import_find" -> FakeRpcResponse.Result(JsonPrimitive(101))
                "pool.import_pool" -> {
                    val params = request.params[0].jsonObject
                    assertEquals("guid-123", params["guid"]?.jsonPrimitive?.content)
                    assertEquals("backup", params["name"]?.jsonPrimitive?.content)
                    FakeRpcResponse.Result(JsonPrimitive(102))
                }
                "pool.scrub" -> {
                    assertEquals("1", request.params[0].jsonPrimitive.content)
                    assertEquals("START", request.params[1].jsonPrimitive.content)
                    FakeRpcResponse.Result(JsonPrimitive(103))
                }
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcPoolApi(client)

        assertEquals(listOf("tank"), api.getPools().map { it.name })
        assertEquals("tank", api.getPool(1).name)
        assertEquals(101, api.findPoolsToImport())
        assertEquals(102, api.importPool(ImportPoolParams(guid = "guid-123", name = "backup")))
        assertEquals(103, api.scrubPool(1, ScrubAction.Start))
        client.disconnect()
    }
}
