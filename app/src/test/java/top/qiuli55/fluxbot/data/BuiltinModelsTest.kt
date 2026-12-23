package top.qiuli55.fluxbot.data

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinModelsTest {
    private class MemorySecrets : SecretStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String): Boolean {
            values[key] = value
            return true
        }
        override fun remove(key: String) { values.remove(key) }
        override fun removePrefix(prefix: String) {
            values.keys.filter { it.startsWith(prefix) }.forEach(values::remove)
        }
        override fun getJson(key: String): JSONObject? = get(key)?.let(::JSONObject)
        override fun putJson(key: String, value: JSONObject): Boolean = put(key, value.toString())
    }

    private class FakeTransport(
        private val handler: (HttpRequest) -> HttpResponse,
    ) : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        override fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return handler(request)
        }
    }

    private class MemoryTokens(private var session: CloudSession?) : CloudTokenStore {
        override fun load(): CloudSession? = session
        override fun save(session: CloudSession) { this.session = session }
        override fun clear() { session = null }
    }

    private fun response(
        state: String = "ready",
        balance: Any? = 1234,
        models: JSONArray = JSONArray().put(
            JSONObject().put("id", "flux-chat").put("display_name", "Flux Chat"),
        ),
    ) = JSONObject()
        .put("state", state)
        .put("reason", if (state == "blocked") "identity_conflict" else "")
        .put("balance_minor", balance ?: JSONObject.NULL)
        .put("currency", if (balance == null) "" else "CNY")
        .put("observed_at", "2026-12-22T10:00:00Z")
        .put("models", models)
        .put("available_actions", JSONArray().put("top_up").put("refresh"))
        .put(
            "action_links",
            JSONObject()
                .put("top_up", "https://account.example.test/billing")
                .put("refresh", "https://account.example.test/api/me/builtin-models/status"),
        )

    private fun bot(source: String = MODEL_SOURCE_BUILTIN) = Bot(
        id = "bot-1", name = "Flux", seed = "seed", shape = "round", palette = "blue",
        preview = "", time = "", unread = null, working = false, hero = false,
        computer = "", messages = emptyList(), memories = emptyList(), routines = emptyList(),
        permissions = emptyMap(), autoMemory = true, model = "flux-chat", modelSource = source,
    )

    private fun view(status: BuiltinModelStatus?) = BuiltinStatusView("cloud-42", status = status)

    @Test
    fun readyResponseExposesModelsBalanceAndAllowedActionsWithoutKey() {
        val status = parseBuiltinModelStatus(response())
        assertEquals(BuiltinProvisionState.READY, status.state)
        assertEquals(1234L, status.balanceMinor)
        assertEquals("12.34 CNY", formatBuiltinBalance(status))
        assertEquals("flux-chat", status.models.single().id)
        assertEquals("https://account.example.test/billing", status.actionLinks["top_up"])
        assertFalse(status.toString().contains("sk-", ignoreCase = true))
    }

    @Test
    fun pendingRetryingBlockedDisabledAndZeroBalanceBlockSending() {
        listOf("pending", "retrying", "blocked", "disabled").forEach { state ->
            val status = parseBuiltinModelStatus(response(state = state, balance = null).put("observed_at", JSONObject.NULL))
            assertNotNull(state, builtinSendBlock(bot(), "cloud-42", view(status)))
        }
        val zero = parseBuiltinModelStatus(response(balance = 0))
        assertEquals("内置模型额度不足，请先在账户页充值", builtinSendBlock(bot(), "cloud-42", view(zero)))
    }

    @Test
    fun readyWithPositiveBalanceStillRequiresBotPermitProtocol() {
        val status = parseBuiltinModelStatus(response())
        assertTrue(builtinSendBlock(bot(), "cloud-42", view(status))!!.contains("授权服务尚未完成联调"))
        assertNotNull(builtinSendBlock(bot().copy(model = "other"), "cloud-42", view(status)))
        assertNotNull(
            builtinSendBlock(
                bot(),
                "cloud-42",
                view(parseBuiltinModelStatus(response(models = JSONArray()))),
            ),
        )
    }

    @Test
    fun unauthenticatedLoadingErrorAndWrongOwnerFailClosedWithoutChangingSource() {
        val status = parseBuiltinModelStatus(response())
        assertNotNull(builtinSendBlock(bot(), "", view(status)))
        assertNotNull(builtinSendBlock(bot(), "cloud-42", BuiltinStatusView("cloud-42", loading = true)))
        assertNotNull(builtinSendBlock(bot(), "cloud-42", BuiltinStatusView("cloud-42", error = "offline")))
        assertNotNull(builtinSendBlock(bot(), "cloud-42", view(status).copy(ownerId = "cloud-other")))
        assertNull(builtinSendBlock(bot(MODEL_SOURCE_KEY), "", BuiltinStatusView()))
        assertNull(builtinSendBlock(bot(MODEL_SOURCE_DEFAULT), "", BuiltinStatusView()))
    }

    @Test
    fun malformedBalanceUnknownStateAndSecretFieldsAreRejected() {
        assertNull(parseBuiltinModelStatus(response(balance = null)).balanceMinor)
        assertEquals("余额未提供", formatBuiltinBalance(parseBuiltinModelStatus(response(balance = null))))
        assertTrue(runCatching { parseBuiltinModelStatus(response(balance = -1)) }.isFailure)
        assertTrue(runCatching { parseBuiltinModelStatus(response(balance = "0")) }.isFailure)
        assertTrue(runCatching { parseBuiltinModelStatus(response(balance = 1.5)) }.isFailure)
        assertTrue(runCatching {
            parseBuiltinModelStatus(response().put("currency", ""))
        }.isFailure)
        assertTrue(runCatching { parseBuiltinModelStatus(response(state = "unknown", balance = null)) }.isFailure)
        assertTrue(runCatching {
            parseBuiltinModelStatus(response().put("managed_key", "sk-secret"))
        }.isFailure)
    }

    @Test
    fun actionUrlsRequireHttpHostNoUserInfoAndDeclaredAction() {
        assertTrue(isSafeBuiltinActionUrl("https://account.example.test/billing?from=bot"))
        assertTrue(isSafeBuiltinActionUrl("http://localhost:8080/billing"))
        assertFalse(isSafeBuiltinActionUrl("javascript:alert(1)"))
        assertFalse(isSafeBuiltinActionUrl("https://user:pass@account.example.test/billing"))
        assertFalse(isSafeBuiltinActionUrl("/billing"))
        assertFalse(isSafeBuiltinActionUrl("http://account.example.test/billing"))
        assertFalse(isSafeBuiltinActionUrl("https://account.example.test:99999/billing"))
        val invalid = response().put(
            "action_links",
            JSONObject().put("recharge", "https://user@account.example.test/billing"),
        )
        assertTrue(runCatching { parseBuiltinModelStatus(invalid) }.isFailure)
    }

    @Test
    fun legacyActionsNormalizeAndExplicitCanonicalLinksWin() {
        val status = parseBuiltinModelStatus(response().apply {
            put("available_actions", JSONArray(listOf("recharge", "usage_records", "top_up", "refresh")))
            put("action_links", JSONObject()
                .put("recharge", "https://account.example.test/old-billing")
                .put("usage_records", "https://account.example.test/old-refresh")
                .put("top_up", "https://account.example.test/billing")
                .put("refresh", "https://account.example.test/refresh"))
        })
        assertEquals(listOf("top_up", "refresh"), status.availableActions)
        assertEquals("https://account.example.test/billing", status.actionLinks["top_up"])
        assertEquals("https://account.example.test/refresh", status.actionLinks["refresh"])
    }

    @Test
    fun legacyUsageRecordsGainRefreshAliasWithoutReplacingUsageCapability() {
        val status = parseBuiltinModelStatus(response().apply {
            put("available_actions", JSONArray(listOf("top_up", "usage_records")))
            put("action_links", JSONObject().put("usage_records", "https://account.example.test/refresh"))
        })
        assertEquals(listOf("top_up", "usage_records"), status.availableActions)
        assertEquals("https://account.example.test/refresh", status.actionLinks["refresh"])
    }

    @Test
    fun cacheRejectsStaleResponsesAndClearInvalidatesInFlightResult() {
        val cache = BuiltinStatusCache()
        val first = cache.begin("cloud-42")
        val second = cache.begin("cloud-42")
        cache.succeed("cloud-42", first, parseBuiltinModelStatus(response(balance = 1)))
        assertTrue(cache.view("cloud-42").loading)
        cache.succeed("cloud-42", second, parseBuiltinModelStatus(response(balance = 200)))
        assertEquals(200L, cache.view("cloud-42").status?.balanceMinor)
        val third = cache.begin("cloud-42")
        cache.clear()
        cache.succeed("cloud-42", third, parseBuiltinModelStatus(response()))
        assertNull(cache.view("cloud-42").status)
    }

    @Test
    fun failedRefreshDoesNotKeepAnOldBalance() {
        val cache = BuiltinStatusCache()
        val generation = cache.begin("cloud-42")
        cache.succeed("cloud-42", generation, parseBuiltinModelStatus(response()))
        val refresh = cache.begin("cloud-42")
        cache.fail("cloud-42", refresh, "offline")
        assertNull(cache.view("cloud-42").status)
        assertEquals("offline", cache.view("cloud-42").error)
    }

    @Test
    fun cloudRequestUsesBearerAndParsesOnlyRealResponse() = runBlocking {
        val transport = FakeTransport { request ->
            assertEquals("GET", request.method)
            assertEquals("https://account.example.test/api/me/builtin-models/status", request.url)
            assertEquals("Bearer ACCESS", request.headers["Authorization"])
            assertNull(request.body)
            HttpResponse(200, response().toString())
        }
        val user = CloudUser("42", "me@example.test", "flux", "Flux")
        val session = CloudSession("ACCESS", "REFRESH", Long.MAX_VALUE, user)
        val auth = CloudAuthManager(CloudClient(transport) { "https://account.example.test" }, MemoryTokens(session))
        val repository = BuiltinModelRepository(auth, CloudClient(transport) { "https://account.example.test" })

        val result = repository.refresh("cloud-42")

        assertEquals(1234L, result.status?.balanceMinor)
        assertEquals(1, transport.requests.size)
        auth.clearLocalSession()
        repository.clear()
        assertNull(repository.view("cloud-42").status)
    }

    @Test
    fun draftsAreIsolatedByFluxAccountAndBotAndNeverSend() {
        val secrets = MemorySecrets()
        val drafts = ChatDraftStore(secrets)
        assertTrue(drafts.save("cloud-42", "bot-1", "  保留这条草稿  "))
        assertTrue(drafts.save("cloud-42", "bot-2", "另一个 Bot"))
        assertTrue(drafts.save("cloud-other", "bot-1", "另一个账号"))
        assertEquals("  保留这条草稿  ", drafts.load("cloud-42", "bot-1"))
        assertEquals("另一个 Bot", drafts.load("cloud-42", "bot-2"))
        assertEquals("另一个账号", drafts.load("cloud-other", "bot-1"))
        assertTrue(secrets.values.keys.all { it.startsWith("acc.cloud-") })
        assertFalse(secrets.values.keys.any { "send-outbox" in it })
        drafts.clear("cloud-42", "bot-1")
        assertEquals("", drafts.load("cloud-42", "bot-1"))
        assertEquals("另一个账号", drafts.load("cloud-other", "bot-1"))
    }

    @Test
    fun modelSourceRoundTripsAndLegacyJsonKeepsDefaultSource() {
        val builtin = bot()
        assertEquals(MODEL_SOURCE_BUILTIN, botFromJson(builtin.toJson()).modelSource)
        val legacy = builtin.toJson().apply { remove("modelSource") }
        assertEquals(MODEL_SOURCE_DEFAULT, botFromJson(legacy).modelSource)
        val unknown = builtin.toJson().apply { put("modelSource", "unexpected") }
        assertEquals(MODEL_SOURCE_DEFAULT, botFromJson(unknown).modelSource)
    }

    @Test
    fun everyBackendStateParsesAndObservedAtMayBeNull() {
        listOf("pending", "retrying", "ready", "zero_balance", "rate_limited", "unavailable", "failed", "blocked", "disabled").forEach { state ->
            val status = parseBuiltinModelStatus(response(state = state, balance = null).put("observed_at", JSONObject.NULL))
            assertEquals(state, status.state.wireValue)
            assertNull(status.observedAt)
            assertNotNull(builtinSendBlock(bot(), "cloud-42", view(status)))
        }
    }

    @Test
    fun accountCloudFixturesThroughCloudClient() = runBlocking {
        val cases = JSONArray(requireNotNull(BuiltinModelsTest::class.java.getResourceAsStream("/builtin-status.json"))
            .bufferedReader().use { it.readText() })
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val wire = case.getJSONObject("wire")
            val transport = FakeTransport { request ->
                assertEquals("Bearer TEST", request.headers["Authorization"])
                assertEquals("GET", request.method)
                assertEquals("https://account.example.test/api/me/builtin-models/status", request.url)
                HttpResponse(200, wire.toString())
            }
            val result = CloudClient(transport) { "https://account.example.test" }.builtinModelsStatus("TEST")
            assertEquals(wire.getString("state"), result.state.wireValue)
            val actions = case.getJSONArray("actions")
            assertEquals((0 until actions.length()).map { actions.getString(it) }, result.availableActions)
            val links = case.getJSONObject("links")
            assertEquals(links.keys().asSequence().associateWith { links.getString(it) }, result.actionLinks)
            assertEquals(wire.isNull("balance_minor"), result.balanceMinor == null)
            assertEquals(wire.isNull("observed_at"), result.observedAt == null)
            assertEquals(wire.getJSONArray("models").length(), result.models.size)
        }
    }

    @Test
    fun rejectsInvalidObservationAndUnsafeInteger() {
        assertTrue(runCatching { parseBuiltinModelStatus(response().put("observed_at", "2026-12-23")) }.isFailure)
        assertTrue(runCatching { parseBuiltinModelStatus(response(balance = Long.MAX_VALUE)) }.isFailure)
    }
}
