package com.nasdroid.api.websocket.core

import com.nasdroid.api.websocket.jsonrpc.FakeRpcResponse
import com.nasdroid.api.websocket.jsonrpc.FakeWebSocketSession
import com.nasdroid.api.websocket.jsonrpc.JsonRpcSerializer
import com.nasdroid.api.websocket.jsonrpc.JsonRpcWebsocketClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class JsonRpcCoreApiTest {

    @Test
    fun `getJob filters core get_jobs by id and returns matching job`() = runTest {
        val jobsJson = JsonRpcSerializer.parseToJsonElement(
            """
            [
              {
                "id": 7,
                "method": "pool.import_pool",
                "progress": { "percent": 100.0 },
                "state": "SUCCESS",
                "time_started": 1700000000000
              }
            ]
            """.trimIndent()
        )
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "core.get_jobs" -> {
                    val filter = request.params[0].jsonArray[0].jsonArray
                    assertEquals("id", filter[0].jsonPrimitive.content)
                    assertEquals("=", filter[1].jsonPrimitive.content)
                    assertEquals("7", filter[2].jsonPrimitive.content)
                    FakeRpcResponse.Result(jobsJson)
                }
                "core.ping" -> FakeRpcResponse.Result(JsonPrimitive("pong"))
                "core.job_abort" -> {
                    assertEquals("7", request.params[0].jsonPrimitive.content)
                    FakeRpcResponse.Result(buildJsonObject {})
                }
                "core.job_wait" -> {
                    assertEquals("7", request.params[0].jsonPrimitive.content)
                    FakeRpcResponse.Result(JsonPrimitive(8))
                }
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcCoreApi(client)

        val job = api.getJob(7)
        assertEquals(7, job.id)
        assertEquals(Job.State.Success, job.state)
        assertEquals("pong", api.ping())
        api.jobAbort(7)
        assertEquals(8, api.jobWait(7))
        client.disconnect()
    }
}
