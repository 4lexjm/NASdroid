package com.nasdroid.api.websocket.jsonrpc

import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketExtension
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.CoroutineContext

internal data class RecordedRpcRequest(
    val id: Int,
    val method: String,
    val params: JsonArray,
)

internal sealed interface FakeRpcResponse {
    data class Result(val value: JsonElement) : FakeRpcResponse
    data class Error(
        val code: Int,
        val message: String,
        val data: JsonElement? = null,
    ) : FakeRpcResponse
    data object NoReply : FakeRpcResponse
}

internal class FakeWebSocketSession(
    parentContext: CoroutineContext,
    private val onRequest: suspend FakeWebSocketSession.(RecordedRpcRequest) -> FakeRpcResponse = {
        FakeRpcResponse.Result(JsonNull)
    },
) : WebSocketSession {
    private val job = SupervisorJob(parentContext[Job])
    override val coroutineContext: CoroutineContext = parentContext + job

    override var masking: Boolean = true
    override var maxFrameSize: Long = Long.MAX_VALUE
    override val extensions: List<WebSocketExtension<*>> = emptyList()

    private val incomingChannel = Channel<Frame>(Channel.UNLIMITED)
    private val outgoingChannel = Channel<Frame>(Channel.UNLIMITED)

    override val incoming: ReceiveChannel<Frame> = incomingChannel
    override val outgoing: SendChannel<Frame> = outgoingChannel

    val recordedRequests = mutableListOf<RecordedRpcRequest>()

    override suspend fun send(frame: Frame) {
        when (frame) {
            is Frame.Text -> handleTextFrame(frame.readText())
            is Frame.Close -> terminate()
            else -> Unit
        }
    }

    override suspend fun flush() = Unit

    @Suppress("OVERRIDE_DEPRECATION")
    override fun terminate() {
        incomingChannel.close()
        outgoingChannel.close()
        job.cancel()
    }

    fun emitResult(id: Int, result: JsonElement) {
        val payload = buildJsonObject {
            put("jsonrpc", JsonPrimitive("2.0"))
            put("id", JsonPrimitive(id))
            put("result", result)
        }
        emitServerText(JsonRpcSerializer.encodeToString(JsonObject.serializer(), payload))
    }

    fun emitError(id: Int, code: Int, message: String, data: JsonElement? = null) {
        val errorObject = buildJsonObject {
            put("code", JsonPrimitive(code))
            put("message", JsonPrimitive(message))
            if (data != null) {
                put("data", data)
            }
        }
        val payload = buildJsonObject {
            put("jsonrpc", JsonPrimitive("2.0"))
            put("id", JsonPrimitive(id))
            put("error", errorObject)
        }
        emitServerText(JsonRpcSerializer.encodeToString(JsonObject.serializer(), payload))
    }

    fun emitNotification(method: String, params: JsonObject) {
        val payload = buildJsonObject {
            put("jsonrpc", JsonPrimitive("2.0"))
            put("method", JsonPrimitive(method))
            put("params", params)
        }
        emitServerText(JsonRpcSerializer.encodeToString(JsonObject.serializer(), payload))
    }

    fun emitServerText(text: String) {
        incomingChannel.trySend(Frame.Text(text))
    }

    fun closeFromServer(cause: Throwable? = null) {
        incomingChannel.close(cause)
    }

    private suspend fun handleTextFrame(rawText: String) {
        val obj = JsonRpcSerializer.parseToJsonElement(rawText).jsonObject
        val request = RecordedRpcRequest(
            id = obj.getValue("id").jsonPrimitive.int,
            method = obj.getValue("method").jsonPrimitive.content,
            params = obj["params"]?.jsonArray ?: JsonArray(emptyList()),
        )
        recordedRequests += request
        when (val response = onRequest(request)) {
            is FakeRpcResponse.Result -> emitResult(request.id, response.value)
            is FakeRpcResponse.Error -> emitError(request.id, response.code, response.message, response.data)
            FakeRpcResponse.NoReply -> Unit
        }
    }
}
