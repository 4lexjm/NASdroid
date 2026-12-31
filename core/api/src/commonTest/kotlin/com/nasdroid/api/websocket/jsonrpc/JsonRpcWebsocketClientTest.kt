package com.nasdroid.api.websocket.jsonrpc

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class JsonRpcWebsocketClientTest {

    @Test
    fun `connect transitions state to Connected and disconnect returns to Disconnected`() = runTest {
        val client = JsonRpcWebsocketClient { _ ->
            FakeWebSocketSession(backgroundScope.coroutineContext)
        }
        assertIs<JsonRpcWebsocketClient.State.Disconnected>(client.state.value)

        client.connect("wss://nas.local/api/current")
        assertIs<JsonRpcWebsocketClient.State.Connected>(client.state.value)

        client.disconnect()
        assertIs<JsonRpcWebsocketClient.State.Disconnected>(client.state.value)
    }

    @Test
    fun `connect falls back from websocket path to api current`() = runTest {
        val attemptedUrls = mutableListOf<String>()
        val client = JsonRpcWebsocketClient { url ->
            attemptedUrls += url
            if (url.endsWith("/websocket")) {
                error("legacy path rejected")
            }
            FakeWebSocketSession(backgroundScope.coroutineContext)
        }

        client.connect("wss://nas.local/websocket")
        assertEquals(
            listOf("wss://nas.local/websocket", "wss://nas.local/api/current"),
            attemptedUrls,
        )
        assertIs<JsonRpcWebsocketClient.State.Connected>(client.state.value)
        client.disconnect()
    }

    @Test
    fun `connect falls back from api current path to websocket`() = runTest {
        val attemptedUrls = mutableListOf<String>()
        val client = JsonRpcWebsocketClient { url ->
            attemptedUrls += url
            if (url.endsWith("/api/current")) {
                error("new path rejected")
            }
            FakeWebSocketSession(backgroundScope.coroutineContext)
        }

        client.connect("wss://nas.local/api/current")
        assertEquals(
            listOf("wss://nas.local/api/current", "wss://nas.local/websocket"),
            attemptedUrls,
        )
        assertIs<JsonRpcWebsocketClient.State.Connected>(client.state.value)
        client.disconnect()
    }

    @Test
    fun `connect failure resets state to Disconnected`() = runTest {
        val client = JsonRpcWebsocketClient { _ ->
            error("connection refused")
        }

        assertFailsWith<IllegalStateException> {
            client.connect("wss://nas.local/api/current")
        }
        assertIs<JsonRpcWebsocketClient.State.Disconnected>(client.state.value)
    }

    @Test
    fun `callMethod throws IllegalStateException when disconnected`() = runTest {
        val client = JsonRpcWebsocketClient { _ ->
            FakeWebSocketSession(backgroundScope.coroutineContext)
        }

        assertFailsWith<IllegalStateException> {
            client.callMethod<String>("core.ping")
        }
    }

    @Test
    fun `callMethod sends valid request and deserializes result`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            assertEquals("core.ping", request.method)
            assertTrue(request.params.isEmpty())
            FakeRpcResponse.Result(JsonPrimitive("pong"))
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")

        val result: String = client.callMethod("core.ping")
        assertEquals("pong", result)
        client.disconnect()
    }

    @Test
    fun `callMethod multiplexes concurrent out-of-order responses by id`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) {
            FakeRpcResponse.NoReply
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")

        val first = async { client.callMethod<String>("first.method") }
        val second = async { client.callMethod<String>("second.method") }
        runCurrent()

        assertEquals(2, session.recordedRequests.size)
        val firstReq = session.recordedRequests[0]
        val secondReq = session.recordedRequests[1]

        // Reply out of order
        session.emitResult(secondReq.id, JsonPrimitive("second-reply"))
        session.emitResult(firstReq.id, JsonPrimitive("first-reply"))

        assertEquals("first-reply", first.await())
        assertEquals("second-reply", second.await())
        client.disconnect()
    }

    @Test
    fun `callMethod throws MethodCallError on jsonrpc error response`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) {
            FakeRpcResponse.Error(code = -32001, message = "Not authenticated")
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")

        val error = assertFailsWith<MethodCallError> {
            client.callMethod<String>("system.info")
        }
        assertEquals(-32001, error.errorCode)
        assertEquals("Not authenticated", error.message)
        client.disconnect()
    }

    @Test
    fun `callMethod throws DeserializeError on incompatible result payload`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) {
            FakeRpcResponse.Result(JsonPrimitive("not-an-integer"))
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")

        assertFailsWith<DeserializeError> {
            client.callMethod<Int>("system.debug")
        }
        client.disconnect()
    }

    @Test
    fun `unexpected socket drop fails pending requests and sets Disconnected`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) {
            FakeRpcResponse.NoReply
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")

        supervisorScope {
            val pending = async { client.callMethod<String>("core.ping") }
            runCurrent()

            session.closeFromServer()

            assertFailsWith<IllegalStateException> {
                pending.await()
            }
        }
        assertIs<JsonRpcWebsocketClient.State.Disconnected>(client.state.value)
    }

    @Test
    fun `reconnect connects again to last connected url and fails if never connected`() = runTest {
        val openedUrls = mutableListOf<String>()
        val client = JsonRpcWebsocketClient { url ->
            openedUrls += url
            FakeWebSocketSession(backgroundScope.coroutineContext)
        }

        assertFailsWith<IllegalStateException> {
            client.reconnect()
        }

        client.connect("wss://nas.local/api/current")
        client.disconnect()
        assertIs<JsonRpcWebsocketClient.State.Disconnected>(client.state.value)

        client.reconnect()
        assertEquals(
            listOf("wss://nas.local/api/current", "wss://nas.local/api/current"),
            openedUrls,
        )
        assertIs<JsonRpcWebsocketClient.State.Connected>(client.state.value)
        client.disconnect()
    }

    @Test
    fun `subscribe emits matching collection updates and unsubscribes on completion`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "core.subscribe" -> FakeRpcResponse.Result(JsonPrimitive("sub-42"))
                "core.unsubscribe" -> FakeRpcResponse.Result(JsonPrimitive(true))
                else -> FakeRpcResponse.NoReply
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")

        val collectedDeferred = async {
            client.subscribe<TestEvent>("reporting.processes").take(2).toList()
        }
        runCurrent()

        // Non-matching collection should be ignored
        session.emitNotification(
            method = "collection_update",
            params = buildJsonObject {
                put("collection", JsonPrimitive("other.collection"))
                put("fields", buildJsonObject { put("value", JsonPrimitive(99)) })
            },
        )
        session.emitNotification(
            method = "collection_update",
            params = buildJsonObject {
                put("collection", JsonPrimitive("reporting.processes"))
                put("fields", buildJsonObject { put("value", JsonPrimitive(1)) })
            },
        )
        session.emitNotification(
            method = "collection_update",
            params = buildJsonObject {
                put("collection", JsonPrimitive("reporting.processes"))
                put("fields", buildJsonObject { put("value", JsonPrimitive(2)) })
            },
        )

        val items = collectedDeferred.await()
        assertEquals(listOf(TestEvent(1), TestEvent(2)), items)
        assertEquals(
            listOf("core.subscribe", "core.unsubscribe"),
            session.recordedRequests.map { it.method },
        )
        client.disconnect()
    }

    @Test
    fun `subscribe terminates with error on unexpected disconnect`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            if (request.method == "core.subscribe") {
                FakeRpcResponse.Result(JsonPrimitive("sub-99"))
            } else {
                FakeRpcResponse.NoReply
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")

        var caughtError: Throwable? = null
        val job = launch {
            try {
                client.subscribe<TestEvent>("reporting.realtime").first()
            } catch (error: Throwable) {
                caughtError = error
            }
        }
        runCurrent()

        session.closeFromServer()
        job.join()

        assertIs<IllegalStateException>(caughtError)
        assertIs<JsonRpcWebsocketClient.State.Disconnected>(client.state.value)
    }

    @Serializable
    private data class TestEvent(val value: Int)
}
