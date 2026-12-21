package top.qiuli55.fluxbot.data

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotCreationTest {
    private class MemorySecretStore : SecretStore {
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

    private class FakeRemote(private val supported: Boolean) : BotCreationRemote {
        var creates = 0
        var lists = 0
        var lastDraft: BotCreateDraft? = null
        override suspend fun features(): NodeFeatures =
            NodeFeatures(mapOf("bot_create_idempotency" to supported))
        override suspend fun create(draft: BotCreateDraft): RemoteBot {
            creates += 1
            lastDraft = draft
            return RemoteBot("remote-id", draft.name, draft.shape, draft.palette, "", "")
        }
        override suspend fun list(): List<RemoteBot> {
            lists += 1
            return emptyList()
        }
    }

    private val draft = BotCreateDraft("项目助手", "cloud", "mint", "request-1")

    @Test
    fun encryptedDraftKeepsTheOriginalRequestIdAcrossRecreation() {
        val store = MemorySecretStore()
        val coordinator = BotCreationCoordinator(store, { "cloud-42" }, FakeRemote(true))
        coordinator.save(draft)
        val restored = BotCreationCoordinator(store, { "cloud-42" }, FakeRemote(true))
        assertEquals(draft, restored.draft())
        assertEquals("request-1", restored.draft()?.toJson()?.getString("client_request_id"))
        assertTrue(store.values.containsKey("acc.cloud-42.bot-create.v1"))
    }

    @Test
    fun draftsAreIsolatedByAccountAndLogoutCanDestroyThem() {
        val store = MemorySecretStore()
        val coordinator = BotCreationCoordinator(store, { "cloud-42" }, FakeRemote(true))
        coordinator.save(draft)
        val other = BotCreationCoordinator(store, { "cloud-99" }, FakeRemote(true))
        assertNull(other.draft())
        coordinator.clear()
        assertNull(coordinator.draft())
    }

    @Test
    fun idempotentReconciliationUsesTheSameRequestIdAndClearsOnlyAfterRemoteBot() = runBlocking {
        val remote = FakeRemote(true)
        val coordinator = BotCreationCoordinator(MemorySecretStore(), { "cloud-42" }, remote)
        coordinator.save(draft)
        assertEquals("remote-id", coordinator.reconcile()?.id)
        assertEquals(1, remote.creates)
        assertEquals(draft, remote.lastDraft)
        assertEquals(0, remote.lists)
        assertNull(coordinator.draft())
    }

    @Test
    fun oldNodeChecksListWithoutCreatingOrMergingSameName() = runBlocking {
        val remote = FakeRemote(false)
        val coordinator = BotCreationCoordinator(MemorySecretStore(), { "cloud-42" }, remote)
        coordinator.save(draft)
        assertNull(coordinator.reconcile())
        assertEquals(0, remote.creates)
        assertEquals(1, remote.lists)
        assertEquals(draft, coordinator.draft())
    }

    @Test
    fun errorsDoNotTurnIntoSuccessfulCreation() {
        val coordinator = BotCreationCoordinator(MemorySecretStore(), { "cloud-42" }, FakeRemote(true))
        assertTrue(coordinator.isUncertain(ApiException("断开", 0)))
        assertTrue(coordinator.isUncertain(ApiException("服务暂不可用", 503)))
        assertFalse(coordinator.isUncertain(ApiException("未登录", 401)))
        assertFalse(coordinator.isUncertain(ApiException("同键不同参数", 409)))
    }
}
