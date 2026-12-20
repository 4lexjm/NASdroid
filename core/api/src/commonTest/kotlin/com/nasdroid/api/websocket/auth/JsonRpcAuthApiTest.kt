package com.nasdroid.api.websocket.auth

import com.nasdroid.api.websocket.jsonrpc.FakeRpcResponse
import com.nasdroid.api.websocket.jsonrpc.FakeWebSocketSession
import com.nasdroid.api.websocket.jsonrpc.JsonRpcWebsocketClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsonRpcAuthApiTest {

    @Test
    fun `logIn uses auth login_ex with PASSWORD_PLAIN`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            assertEquals("auth.login_ex", request.method)
            val param = request.params[0].jsonObject
            assertEquals("PASSWORD_PLAIN", param["mechanism"]?.jsonPrimitive?.content)
            assertEquals("admin", param["username"]?.jsonPrimitive?.content)
            assertEquals("secret", param["password"]?.jsonPrimitive?.content)
            FakeRpcResponse.Result(buildJsonObject { put("response_type", JsonPrimitive("SUCCESS")) })
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAuthApi(client)

        assertTrue(api.logIn("admin", "secret"))
        client.disconnect()
    }

    @Test
    fun `logIn handles OTP_REQUIRED with and without otp token`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "auth.login_ex" -> FakeRpcResponse.Result(
                    buildJsonObject { put("response_type", JsonPrimitive("OTP_REQUIRED")) }
                )
                "auth.login_ex_continue" -> {
                    val param = request.params[0].jsonObject
                    assertEquals("OTP_TOKEN", param["mechanism"]?.jsonPrimitive?.content)
                    assertEquals("123456", param["otp_token"]?.jsonPrimitive?.content)
                    FakeRpcResponse.Result(buildJsonObject { put("response_type", JsonPrimitive("SUCCESS")) })
                }
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAuthApi(client)

        assertFalse(api.logIn("admin", "secret", otpToken = null))
        assertTrue(api.logIn("admin", "secret", otpToken = "123456"))
        client.disconnect()
    }

    @Test
    fun `logIn falls back to legacy auth login when login_ex fails`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "auth.login_ex" -> FakeRpcResponse.Error(-32601, "Method does not exist")
                "auth.login" -> FakeRpcResponse.Result(JsonPrimitive(true))
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAuthApi(client)

        assertTrue(api.logIn("admin", "secret"))
        assertEquals(listOf("auth.login_ex", "auth.login"), session.recordedRequests.map { it.method })
        client.disconnect()
    }

    @Test
    fun `logInWithApiKey supports username login_ex legacy method and default admin fallback`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "auth.login_ex" -> {
                    val param = request.params[0].jsonObject
                    assertEquals("API_KEY_PLAIN", param["mechanism"]?.jsonPrimitive?.content)
                    val user = param["username"]?.jsonPrimitive?.content
                    if (user == "custom" || user == "truenas_admin") {
                        FakeRpcResponse.Result(buildJsonObject { put("response_type", JsonPrimitive("SUCCESS")) })
                    } else {
                        FakeRpcResponse.Error(-32000, "Denied")
                    }
                }
                "auth.login_with_api_key" -> FakeRpcResponse.Error(-32601, "Method removed")
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAuthApi(client)

        assertTrue(api.logInWithApiKey(apiKey = "key-1", username = "custom"))
        assertTrue(api.logInWithApiKey(apiKey = "key-2", username = null))
        client.disconnect()
    }

    @Test
    fun `logInWithToken uses TOKEN_PLAIN and falls back to legacy auth login_with_token`() = runTest {
        var failLoginEx = false
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "auth.login_ex" -> {
                    if (failLoginEx) {
                        FakeRpcResponse.Error(-32601, "Method not found")
                    } else {
                        val param = request.params[0].jsonObject
                        assertEquals("TOKEN_PLAIN", param["mechanism"]?.jsonPrimitive?.content)
                        assertEquals("tok-1", param["token"]?.jsonPrimitive?.content)
                        FakeRpcResponse.Result(buildJsonObject { put("response_type", JsonPrimitive("SUCCESS")) })
                    }
                }
                "auth.login_with_token" -> {
                    assertEquals("tok-2", request.params[0].jsonPrimitive.content)
                    FakeRpcResponse.Result(JsonPrimitive(true))
                }
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAuthApi(client)

        assertTrue(api.logInWithToken("tok-1"))
        failLoginEx = true
        assertTrue(api.logInWithToken("tok-2"))
        client.disconnect()
    }

    @Test
    fun `me deserializes AuthenticatedUser`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            assertEquals("auth.me", request.method)
            FakeRpcResponse.Result(
                buildJsonObject {
                    put("pw_name", JsonPrimitive("truenas_admin"))
                    put("pw_uid", JsonPrimitive("950"))
                    put("pw_gid", JsonPrimitive("950"))
                    put("local", JsonPrimitive(true))
                    put("source", JsonPrimitive("LOCAL"))
                }
            )
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcAuthApi(client)

        val user = api.me()
        assertEquals("truenas_admin", user.name)
        assertEquals("950", user.uid)
        assertEquals(AuthenticatedUser.Source.Local, user.source)
        assertTrue(user.isLocal)
        client.disconnect()
    }
}
