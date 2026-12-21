package top.qiuli55.fluxbot.data

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class ApiContractTest {
    private class MemoryPrefs : KeyValueStore {
        val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) { values[key] = value }
        override fun remove(key: String) { values.remove(key) }
    }

    private class MemorySecrets : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String): Boolean { values[key] = value; return true }
        override fun remove(key: String) { values.remove(key) }
        override fun removePrefix(prefix: String) {
            values.keys.filter { it.startsWith(prefix) }.forEach(values::remove)
        }
        override fun getJson(key: String): JSONObject? = get(key)?.let(::JSONObject)
        override fun putJson(key: String, value: JSONObject): Boolean = put(key, value.toString())
    }

    private class FakeTransport(
        private val response: String,
    ) : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        override fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return HttpResponse(200, response)
        }
    }

    private fun api(transport: HttpTransport): Api = Api(
        MemoryPrefs(), MemorySecrets(), requestTransport = transport,
    ).apply {
        baseUrl = "https://node.example.test"
        token = "device-token"
    }

    @Test
    fun uploadSendsUnmodifiedBytesAndEncodedNameAndMime() = runBlocking {
        val transport = FakeTransport("""{"success":true,"data":{"upload_id":"up-1"}}""")
        val bytes = byteArrayOf(0, -1, 13, 10, 127)
        assertEquals("up-1", api(transport).upload("报告 一+.pdf", "application/pdf+x", bytes))
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertArrayEquals(bytes, request.bodyBytes)
        assertNull(request.body)
        assertEquals("application/octet-stream", request.headers["Content-Type"])
        val query = request.url.substringAfter('?').split('&').associate {
            val parts = it.split('=', limit = 2)
            parts[0] to URLDecoder.decode(parts[1], "UTF-8")
        }
        assertEquals("报告 一+.pdf", query["name"])
        assertEquals("application/pdf+x", query["mime"])
        assertEquals("Bearer device-token", request.headers["Authorization"])
    }

    @Test
    fun pendingTurnDoesNotFabricateEmptyUserOrAssistantMessages() = runBlocking {
        val transport = FakeTransport("""{"success":true,"data":{"turn":{"id":"turn-1","status":"running","client_turn_id":"client-1"}}}""")
        val turn = api(transport).startTurn("bot-1", "请检查", "client-1")
        assertEquals("turn-1", turn.id)
        assertNull(turn.userMessage)
        assertNull(turn.replyMessage)
        assertTrue(transport.requests.single().body.orEmpty().contains("client-1"))
    }

    @Test
    fun workActionReusesClientActionIdAndDecisionUsesItsOwnTaskId() = runBlocking {
        val transport = FakeTransport("""{"success":true,"data":{}}""")
        val client = api(transport)
        repeat(2) {
            client.workAction("work-1", "retry_delivery", "action-1", 4, "delivery-1")
        }
        client.chooseDecision("task-from-card", "decision-1", "允许", 3, "decision-action-1")
        val requests = transport.requests
        assertEquals(3, requests.size)
        assertTrue(requests.take(2).all { it.url.endsWith("/api/v1/works/work-1/actions") })
        assertEquals(requests[0].body, requests[1].body)
        assertTrue(requests.last().url.endsWith("/api/v1/tasks/task-from-card/decisions/choose"))
        val decision = JSONObject(requests.last().body.orEmpty())
        assertEquals("decision-1", decision.getString("decision_id"))
        assertEquals(3, decision.getInt("expected_revision"))
    }
}
