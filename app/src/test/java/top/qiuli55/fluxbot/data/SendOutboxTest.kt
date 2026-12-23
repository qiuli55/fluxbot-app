package top.qiuli55.fluxbot.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SendOutboxTest {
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

    private class Listener : SendOutboxListener {
        val accepted = mutableListOf<OutboxEntry>()
        val failed = mutableListOf<OutboxEntry>()
        override fun changed(entries: List<OutboxEntry>) = Unit
        override fun accepted(entry: OutboxEntry, turn: RemoteTurn) { accepted += entry }
        override fun failed(entry: OutboxEntry, error: Throwable) { failed += entry }
    }

    @Test
    fun retriesOriginalRequestIdAndSendsSubsequentMessagesInOrder() = runBlocking {
        val store = MemorySecretStore()
        val firstListener = Listener()
        val sent = mutableListOf<OutboxEntry>()
        val first = SendOutbox(store, "account", "bot", TurnSender { entry ->
            sent += entry
            throw IOException("response lost")
        }, firstListener)
        first.enqueue("第一条", listOf("attachment-1"))
        first.enqueue("第二条")
        assertEquals(listOf("第一条"), sent.map { it.content })
        val original = firstListener.failed.single()
        val id = original.clientTurnId

        val secondListener = Listener()
        val restored = SendOutbox(store, "account", "bot", TurnSender { entry ->
            sent += entry
            RemoteTurn(id = "remote-${entry.content}", status = "queued")
        }, secondListener)
        assertEquals(listOf("第一条", "第二条"), restored.load().map { it.content })
        restored.restore()
        assertEquals(id, sent[1].clientTurnId)
        assertEquals(listOf("attachment-1"), sent[1].attachmentIds)
        assertEquals(listOf("第一条", "第一条", "第二条"), sent.map { it.content })
        assertEquals(listOf("第一条", "第二条"), secondListener.accepted.map { it.content })
        assertTrue(restored.load().isEmpty())
    }

    @Test
    fun logoutClearsEncryptedEntriesWithoutReplayingThem() = runBlocking {
        val store = MemorySecretStore()
        val listener = Listener()
        val outbox = SendOutbox(store, "account", "bot", TurnSender {
            throw IOException("offline")
        }, listener)
        outbox.enqueue("保留到恢复")
        assertTrue(store.values.isNotEmpty())
        outbox.clear()
        assertTrue(store.values.isEmpty())
        assertTrue(outbox.load().isEmpty())
    }

    @Test
    fun corruptOrIncompleteEntriesCannotBeSent() {
        assertEquals(null, OutboxEntry.from(org.json.JSONObject().put("bot_id", "bot")))
        assertEquals(null, OutboxEntry.from(org.json.JSONObject().put("bot_id", "bot").put("client_turn_id", "id")))
    }

    @Test
    fun sensitiveContentStaysInMemoryAndCanRetryOnline() = runBlocking {
        val store = MemorySecretStore()
        val listener = Listener()
        val outbox = SendOutbox(store, "account", "bot", TurnSender {
            throw IOException("offline")
        }, listener)
        val entry = outbox.enqueue("密码是 secret", sensitive = true)
        assertTrue(outbox.load().isEmpty())
        assertTrue(store.values.values.none { it.contains("secret") })
        var delivered = false
        val restored = SendOutbox(store, "account", "bot", TurnSender {
            delivered = true
            RemoteTurn(id = "remote-sensitive", status = "queued")
        }, listener)
        // 敏感正文不会跨进程恢复。同一存活页面只能重试自己的内存项。
        assertTrue(restored.restore().isEmpty())
        assertTrue(!delivered)
        assertTrue(listener.failed.single().clientTurnId == entry.clientTurnId)
        val online = SendOutbox(store, "account", "bot", TurnSender {
            delivered = true
            RemoteTurn(id = "remote-sensitive", status = "queued")
        }, listener)
        online.enqueue("密码是 secret", sensitive = true, clientTurnId = entry.clientTurnId)
        assertTrue(delivered)
        assertTrue(store.values.values.none { it.contains("secret") })
    }

    @Test
    fun stoppedOutboxStillClearsAcceptedPersistentEntryWithoutCallbacks() = runBlocking {
        val store = MemorySecretStore()
        val listener = Listener()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val outbox = SendOutbox(store, "account", "bot", TurnSender {
            started.complete(Unit)
            finish.await()
            RemoteTurn(id = "accepted", status = "queued")
        }, listener)
        val sending = launch { outbox.enqueue("稍后确认") }
        started.await()
        outbox.stop()
        finish.complete(Unit)
        sending.join()
        assertTrue(store.values.isNotEmpty())
        assertTrue(outbox.load().isEmpty())
        assertTrue(listener.accepted.isEmpty())
    }

    @Test
    fun clearOnStopCannotBeRecreatedByLateAcceptedResponse() = runBlocking {
        val store = MemorySecretStore()
        val listener = Listener()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val outbox = SendOutbox(store, "account", "bot", TurnSender {
            started.complete(Unit)
            finish.await()
            RemoteTurn(id = "accepted", status = "queued")
        }, listener)
        val sending = launch { outbox.enqueue("退出前发送") }
        started.await()
        outbox.clear()
        finish.complete(Unit)
        sending.join()
        assertTrue(store.values.isEmpty())
        assertTrue(outbox.load().isEmpty())
        assertTrue(listener.accepted.isEmpty())
    }

    @Test
    fun explicitReconnectRetriesFailedItemWithoutChangingRequestId() = runBlocking {
        val store = MemorySecretStore()
        val listener = Listener()
        var online = false
        val sent = mutableListOf<String>()
        val outbox = SendOutbox(store, "account", "bot", TurnSender { entry ->
            sent += entry.clientTurnId
            if (!online) throw IOException("offline")
            RemoteTurn(id = "accepted", status = "queued")
        }, listener)
        val entry = outbox.enqueue("断线前")
        outbox.enqueue("继续输入")
        assertEquals(1, sent.size)
        online = true
        outbox.reconnect()
        assertEquals(listOf(entry.clientTurnId, entry.clientTurnId, sent.last()), sent)
        assertEquals(listOf("断线前", "继续输入"), listener.accepted.map { it.content })
        assertTrue(outbox.load().isEmpty())
    }
}
