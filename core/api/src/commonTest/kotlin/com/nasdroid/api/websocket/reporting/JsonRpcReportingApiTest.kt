package com.nasdroid.api.websocket.reporting

import com.nasdroid.api.websocket.jsonrpc.FakeRpcResponse
import com.nasdroid.api.websocket.jsonrpc.FakeWebSocketSession
import com.nasdroid.api.websocket.jsonrpc.JsonRpcSerializer
import com.nasdroid.api.websocket.jsonrpc.JsonRpcWebsocketClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class JsonRpcReportingApiTest {

    private val sampleGraphData = JsonRpcSerializer.parseToJsonElement(
        """
        [
          {
            "name": "cpu",
            "identifier": null,
            "data": [[1700000000, 12.5, 87.5]],
            "start": 1700000000,
            "end": 1700000060,
            "step": 1,
            "legend": ["time", "user", "idle"],
            "aggregations": null
          }
        ]
        """.trimIndent()
    )

    private val sampleGraphs = JsonRpcSerializer.parseToJsonElement(
        """
        [
          {
            "name": "cpu",
            "title": "CPU Usage",
            "vertical_label": "%",
            "identifiers": null
          }
        ]
        """.trimIndent()
    )

    @Test
    fun `getData retries without legacy ARC graphs when netdata_get_data fails`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            val requested = request.params[0].jsonArray
            if (request.method == "reporting.netdata_get_data" && requested.size == 2) {
                FakeRpcResponse.Error(-32000, "Unknown graph arcrate")
            } else if (request.method == "reporting.netdata_get_data" && requested.size == 1) {
                FakeRpcResponse.Result(sampleGraphData)
            } else {
                error("Unexpected call ${request.method} with $requested")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcReportingApi(client)

        val data = api.getData(
            graphs = listOf(
                RequestedGraph(RequestedGraph.GraphName.CpuUsage),
                RequestedGraph(RequestedGraph.GraphName.ArcRate),
            ),
            unit = GraphUnit.Hour,
        )
        assertEquals(1, data.size)
        assertEquals("cpu", data[0].name)
        assertEquals(2, session.recordedRequests.size)
        client.disconnect()
    }

    @Test
    fun `getData falls back to legacy reporting get_data`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "reporting.netdata_get_data" -> FakeRpcResponse.Error(-32601, "Method not found")
                "reporting.get_data" -> FakeRpcResponse.Result(sampleGraphData)
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcReportingApi(client)

        val data = api.getData(listOf(RequestedGraph(RequestedGraph.GraphName.CpuUsage)))
        assertEquals(1, data.size)
        assertEquals(
            listOf("reporting.netdata_get_data", "reporting.get_data"),
            session.recordedRequests.map { it.method },
        )
        client.disconnect()
    }

    @Test
    fun `graphs passes pagination params and falls back to legacy reporting graphs`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "reporting.netdata_graphs" -> {
                    if (request.params.isNotEmpty()) {
                        assertEquals(JsonArray(emptyList()), request.params[0])
                        val options = request.params[1].jsonObject
                        assertEquals("10", options["limit"]?.jsonPrimitive?.content)
                        assertEquals("5", options["offset"]?.jsonPrimitive?.content)
                        FakeRpcResponse.Error(-32601, "Method not found")
                    } else {
                        FakeRpcResponse.Result(sampleGraphs)
                    }
                }
                "reporting.graphs" -> FakeRpcResponse.Result(sampleGraphs)
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcReportingApi(client)

        assertEquals("cpu", api.graphs()[0].name)
        assertEquals("cpu", api.graphs(limit = 10, offset = 5)[0].name)
        client.disconnect()
    }

    @Test
    fun `graph calls netdata_graph and falls back to reporting graph`() = runTest {
        val session = FakeWebSocketSession(backgroundScope.coroutineContext) { request ->
            when (request.method) {
                "reporting.netdata_graph" -> FakeRpcResponse.Error(-32601, "Method not found")
                "reporting.graph" -> {
                    assertEquals("cpu", request.params[0].jsonPrimitive.content)
                    FakeRpcResponse.Result(sampleGraphData)
                }
                else -> error("Unexpected method ${request.method}")
            }
        }
        val client = JsonRpcWebsocketClient { _ -> session }
        client.connect("wss://nas.local/api/current")
        val api = JsonRpcReportingApi(client)

        val result = api.graph("cpu", unit = GraphUnit.Day)
        assertEquals(1, result.size)
        assertEquals(
            listOf("reporting.netdata_graph", "reporting.graph"),
            session.recordedRequests.map { it.method },
        )
        client.disconnect()
    }
}
