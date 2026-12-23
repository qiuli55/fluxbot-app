package top.qiuli55.fluxbot.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class OutboxEntry(
    val botId: String,
    val clientTurnId: String = UUID.randomUUID().toString(),
    val content: String,
    val attachmentIds: List<String> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("bot_id", botId)
        .put("client_turn_id", clientTurnId)
        .put("content", content)
        .put("attachment_ids", JSONArray(attachmentIds))

    companion object {
        fun from(value: JSONObject): OutboxEntry? {
            val botId = value.optString("bot_id")
            val clientTurnId = value.optString("client_turn_id")
            val content = value.optString("content")
            val ids = value.optJSONArray("attachment_ids")?.let { array ->
                (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
            }.orEmpty()
            if (botId.isBlank() || clientTurnId.isBlank() || (content.isBlank() && ids.isEmpty())) return null
            return OutboxEntry(botId, clientTurnId, content, ids)
        }
    }
}

fun interface TurnSender {
    suspend fun start(entry: OutboxEntry): RemoteTurn
}

interface SendOutboxListener {
    fun changed(entries: List<OutboxEntry>)
    fun accepted(entry: OutboxEntry, turn: RemoteTurn)
    fun failed(entry: OutboxEntry, error: Throwable)
}

class SendOutbox(
    private val secure: SecretStore,
    accountId: String,
    private val botId: String,
    private val sender: TurnSender,
    private val listener: SendOutboxListener,
) {
    private val key = "acc.$accountId.send-outbox.v2.$botId"
    private val entriesLock = Mutex()
    private val flushLock = Mutex()
    private var entries = listOf<OutboxEntry>()
    private val volatileIds = mutableSetOf<String>()
    private val failedIds = mutableSetOf<String>()
    private var stopped = false
    private var clearOnStop = false

    fun load(): List<OutboxEntry> = secure.getJson(key)?.optJSONArray("entries")?.let { array ->
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(OutboxEntry::from)
        }
    }.orEmpty().filter { it.botId == botId }

    suspend fun restore(): List<OutboxEntry> = entriesLock.withLock {
        entries = load()
        volatileIds.clear()
        failedIds.clear()
        listener.changed(entries)
        entries
    }.also { flush() }

    suspend fun enqueue(
        content: String,
        attachmentIds: List<String> = emptyList(),
        sensitive: Boolean = false,
        clientTurnId: String = UUID.randomUUID().toString(),
    ): OutboxEntry {
        check(!stopped) { "会话已关闭" }
        require(content.isNotBlank() || attachmentIds.isNotEmpty()) { "消息不能为空" }
        require(clientTurnId.isNotBlank()) { "请求 ID 不能为空" }
        val entry = OutboxEntry(
            botId = botId,
            clientTurnId = clientTurnId,
            content = content,
            attachmentIds = attachmentIds,
        )
        if (sensitive) volatileIds += entry.clientTurnId
        entriesLock.withLock { persist(entries + entry) }
        flush()
        return entry
    }

    /** 重试不重排已接收的顺序。第一条失败项先恢复，再依次发送其余草稿。 */
    suspend fun retry(clientTurnId: String) {
        entriesLock.withLock {
            check(entries.any { it.clientTurnId == clientTurnId }) { "待发消息不存在" }
            failedIds -= clientTurnId
        }
        flush()
    }

    /** 网络恢复后重试未确认的请求，原 clientTurnId 保持不变。 */
    suspend fun reconnect() {
        entriesLock.withLock { failedIds.clear() }
        flush()
    }

    suspend fun discard(clientTurnId: String) {
        entriesLock.withLock {
            volatileIds -= clientTurnId
            failedIds -= clientTurnId
            persist(entries.filterNot { it.clientTurnId == clientTurnId })
        }
    }

    suspend fun clear() {
        clearOnStop = true
        stop()
        secure.remove(key)
    }

    fun stop() {
        stopped = true
        entries = emptyList()
        volatileIds.clear()
        failedIds.clear()
    }

    private fun persist(next: List<OutboxEntry>) {
        val durable = next.filterNot { it.clientTurnId in volatileIds }
        val json = JSONObject().put("entries", JSONArray(durable.map { it.toJson() }))
        check(secure.putJson(key, json)) { "无法安全保存待发消息，请检查设备存储" }
        entries = next
        listener.changed(entries)
    }

    suspend fun flush() {
        flushLock.withLock {
            while (!stopped) {
                val entry = entries.firstOrNull()?.takeUnless { it.clientTurnId in failedIds } ?: break
                try {
                    val turn = sender.start(entry)
                    require(turn.id.isNotBlank()) { "服务器未返回有效的会话回合" }
                    volatileIds -= entry.clientTurnId
                    failedIds -= entry.clientTurnId
                    entriesLock.withLock {
                        val remaining = entries.filterNot { it.clientTurnId == entry.clientTurnId }
                        // stop() 仅停止旧页面的回调。服务器已经确认的请求仍需清除持久队列，
                        // 同时从磁盘重读，保留切页前已保存但不在当前内存列表中的后续消息。
                        if (clearOnStop) secure.remove(key)
                        else if (stopped) {
                            val durable = load().filterNot { it.clientTurnId == entry.clientTurnId }
                            secure.putJson(key, JSONObject().put("entries", JSONArray(durable.map { it.toJson() })))
                        } else persist(remaining)
                        entries = if (stopped) emptyList() else remaining
                    }
                    if (stopped) break
                    listener.accepted(entry, turn)
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    if (!stopped) {
                        failedIds += entry.clientTurnId
                        listener.failed(entry, error)
                    }
                    break
                }
            }
        }
    }
}
