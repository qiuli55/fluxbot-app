package top.qiuli55.fluxbot.data

import org.json.JSONObject

const val STREAMING_MESSAGE_ID = "flux-streaming-assistant"
const val CONVERSATION_STREAM_EVENT = "conversation.event"
const val TURN_STREAM_EVENT = "turn.event"

fun nextReconnectDelay(currentDelay: Long, connectedForMs: Long): Long =
    if (connectedForMs >= 30_000) 800L else (currentDelay * 2).coerceAtMost(5_000L)

data class TaskStreamEvent(val seq: Long, val type: String, val data: JSONObject)

fun parseTaskStreamEvent(raw: String): TaskStreamEvent? {
    val parsed = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    val seq = when (val value = parsed.opt("seq")) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    } ?: return null
    val type = parsed.optStringOrEmpty("type")
    if (type.isEmpty()) return null
    return TaskStreamEvent(seq, type, parsed.optJSONObject("data") ?: JSONObject())
}

/** activeTurnId 仅为旧轮询调用保留，不能用来丢弃其他回合的完整流事件。 */
data class ConversationCursor(
    val lastSeq: Long = 0,
    val streaming: Boolean = false,
    val streamTurnId: String = "",
    val activeTurnId: String = "",
)

data class ChatStreamState(
    val messages: List<RemoteMessage> = emptyList(),
    val cursor: ConversationCursor = ConversationCursor(),
    val works: List<RemoteWork> = emptyList(),
    val activeTurns: Map<String, String> = emptyMap(),
    /** 单轮流和完整会话流使用各自的事件命名空间，不能互相跳过相同 seq。 */
    val seenEventKeys: List<String> = emptyList(),
)

fun createChatStreamState(messages: List<RemoteMessage> = emptyList()): ChatStreamState =
    ChatStreamState(messages = mergeSubtaskMessages(messages))

private fun textOf(value: Any?): String = value as? String ?: ""
private fun turnIdOf(data: JSONObject): String = data.optStringOrEmpty("turn_id")
fun streamingMessageId(turnId: String): String = "$STREAMING_MESSAGE_ID-${turnId.ifEmpty { "unknown" }}"
private fun isStreaming(message: RemoteMessage): Boolean =
    message.id.startsWith("$STREAMING_MESSAGE_ID-") || message.id == STREAMING_MESSAGE_ID

private fun mergeMessage(old: RemoteMessage, incoming: RemoteMessage): RemoteMessage =
    incoming.copy(
        component = incoming.component ?: old.component,
        fallbackText = incoming.fallbackText.ifBlank { old.fallbackText },
        createdAt = incoming.createdAt.ifBlank { old.createdAt },
        clientTurnId = incoming.clientTurnId.ifBlank { old.clientTurnId },
    )

private fun upsertMessage(messages: List<RemoteMessage>, message: RemoteMessage): List<RemoteMessage> {
    val index = messages.indexOfFirst { it.id == message.id }
    if (index < 0) return messages + message
    return messages.toMutableList().also { it[index] = mergeMessage(it[index], message) }
}

private fun streamMessage(raw: JSONObject?): RemoteMessage? {
    if (raw == null) return null
    if (raw.optStringOrEmpty("id").isEmpty() || raw.optStringOrEmpty("role").isEmpty()) return null
    return parseRemoteMessage(raw)
}

fun subtaskIdOf(message: RemoteMessage): String = message.payload["subtask_id"].orEmpty()

fun mergeSubtaskMessages(messages: List<RemoteMessage>): List<RemoteMessage> {
    val result = ArrayList<RemoteMessage>(messages.size)
    val positions = HashMap<String, Int>()
    for (message in messages) {
        val subtaskId = if (message.kind == "subtask") subtaskIdOf(message) else ""
        if (subtaskId.isEmpty()) {
            result.add(message)
            continue
        }
        val known = positions[subtaskId]
        if (known != null) result[known] = message
        else {
            positions[subtaskId] = result.size
            result.add(message)
        }
    }
    return result
}

private fun applyAssistantMessage(state: ChatStreamState, event: TaskStreamEvent): ChatStreamState {
    val turnId = turnIdOf(event.data)
    val message = streamMessage(event.data.optJSONObject("message"))
        ?: streamMessage(event.data.optJSONObject("assistant_message"))
    val streamId = streamingMessageId(turnId)
    val streamAt = state.messages.indexOfFirst { it.id == streamId }
    var messages = state.messages.filterNot { it.id == streamId }
    if (message != null) {
        val existing = messages.indexOfFirst { it.id == message.id }
        if (existing >= 0) messages = upsertMessage(messages, message)
        else if (streamAt >= 0) messages = messages.toMutableList().also {
            it.add(minOf(streamAt, it.size), message)
        }
        else messages = messages + message
    }
    return state.copy(
        messages = messages,
        activeTurns = if (turnId.isEmpty()) state.activeTurns else state.activeTurns + (turnId to "completed"),
        cursor = state.cursor.copy(streaming = messages.any(::isStreaming)),
    )
}

private fun applyUserMessage(state: ChatStreamState, event: TaskStreamEvent): ChatStreamState {
    val message = streamMessage(event.data.optJSONObject("message")) ?: return state
    val clientTurnId = message.clientTurnId.ifEmpty { event.data.optStringOrEmpty("client_turn_id") }
    val localAt = if (clientTurnId.isEmpty()) -1 else state.messages.indexOfFirst {
        it.id == "local-$clientTurnId"
    }
    if (localAt >= 0) {
        return state.copy(messages = state.messages.toMutableList().also {
            it[localAt] = message.copy(clientTurnId = clientTurnId)
        })
    }
    if (clientTurnId.isEmpty()) {
        val legacyAt = state.messages.indexOfFirst {
            it.id.startsWith("local-") && it.role == "user" &&
                it.clientTurnId.isEmpty() && it.content == message.content
        }
        if (legacyAt >= 0) {
            return state.copy(messages = state.messages.toMutableList().also {
                it[legacyAt] = message
            })
        }
    }
    return state.copy(messages = upsertMessage(state.messages, message))
}

private fun applySubtaskUpdate(state: ChatStreamState, event: TaskStreamEvent): ChatStreamState {
    val subtaskId = event.data.optStringOrEmpty("subtask_id")
    val status = event.data.optStringOrEmpty("status")
    val dataMessage = when (val raw = event.data.opt("message")) {
        is String -> raw
        is JSONObject -> raw.optStringOrEmpty("content")
        else -> ""
    }
    val summary = event.data.optStringOrEmpty("summary")
    val message = streamMessage(event.data.optJSONObject("message")) ?: RemoteMessage(
        id = if (subtaskId.isNotEmpty()) "subtask-$subtaskId" else "subtask-seq-${event.seq}",
        role = "assistant",
        kind = "subtask",
        content = dataMessage.ifBlank { summary },
    )
    val payload = LinkedHashMap(message.payload)
    if (subtaskId.isNotEmpty()) payload["subtask_id"] = subtaskId
    if (status.isNotEmpty()) payload["status"] = status
    if (!payload.containsKey("summary") && summary.isNotEmpty()) payload["summary"] = summary
    if (dataMessage.isNotEmpty()) payload["message"] = dataMessage
    val normalized = message.copy(content = message.content.ifBlank { dataMessage }.ifBlank { summary }, payload = payload)
    val index = if (subtaskId.isNotEmpty()) state.messages.indexOfFirst {
        it.kind == "subtask" && subtaskIdOf(it) == subtaskId
    } else state.messages.indexOfFirst { it.id == normalized.id }
    if (index < 0) return state.copy(messages = state.messages + normalized)
    return state.copy(messages = state.messages.toMutableList().also { it[index] = normalized })
}

/** advanceCursor=false 用于单轮流，它的序号不得推进完整会话游标。 */
fun applyConversationEvent(
    state: ChatStreamState,
    event: TaskStreamEvent,
    advanceCursor: Boolean = true,
): ChatStreamState {
    val eventKey = "${if (advanceCursor) "conversation" else "turn"}:${event.seq}"
    if (eventKey in state.seenEventKeys) return state
    if (advanceCursor && event.seq <= state.cursor.lastSeq) return state
    val base = state.copy(
        cursor = if (advanceCursor) state.cursor.copy(lastSeq = event.seq) else state.cursor,
        seenEventKeys = (state.seenEventKeys + eventKey).takeLast(2000),
    )
    val turnId = turnIdOf(event.data)
    return when (event.type) {
        "assistant_start" -> if (turnId.isEmpty()) base else base.copy(
            activeTurns = base.activeTurns + (turnId to "streaming"),
        )
        "assistant_delta" -> {
            val text = textOf(event.data.opt("text"))
            if (turnId.isEmpty() || text.isEmpty() || base.activeTurns[turnId] in listOf("completed", "failed")) base
            else {
                val id = streamingMessageId(turnId)
                val previous = base.messages.firstOrNull { it.id == id }
                base.copy(
                    messages = upsertMessage(base.messages, RemoteMessage(
                        id = id, role = "assistant", content = (previous?.content.orEmpty()) + text,
                    )),
                    activeTurns = base.activeTurns + (turnId to "streaming"),
                    cursor = base.cursor.copy(streaming = true, streamTurnId = turnId),
                )
            }
        }
        "assistant_message", "turn.completed" -> applyAssistantMessage(base, event)
        "user_message" -> applyUserMessage(base, event)
        "subtask_update" -> applySubtaskUpdate(base, event)
        "work.updated" -> base.copy(works = mergeWork(base.works, event.data.optJSONObject("work")))
        "assistant_error", "turn.failed" -> base.copy(
            messages = base.messages.filterNot { it.id == streamingMessageId(turnId) },
            activeTurns = if (turnId.isEmpty()) base.activeTurns else base.activeTurns + (turnId to "failed"),
            cursor = base.cursor.copy(streaming = base.messages.any { isStreaming(it) && it.id != streamingMessageId(turnId) }),
        )
        else -> base
    }
}

fun setConversationMessages(
    state: ChatStreamState,
    messages: List<RemoteMessage>,
    works: List<RemoteWork> = state.works,
    snapshotSeq: Long? = null,
): ChatStreamState {
    val staleSnapshot = snapshotSeq != null && snapshotSeq < state.cursor.lastSeq
    val confirmedClientTurns = messages.mapNotNull {
        it.clientTurnId.takeIf(String::isNotEmpty)
    }.toSet()
    val merged = messages.toMutableList()
    // A legacy snapshot cannot invalidate live messages received during its fetch.
    val liveMessages = if (staleSnapshot || snapshotSeq == null) state.messages else state.messages.filter {
        it.id.startsWith("local-") || isStreaming(it)
    }
    liveMessages.forEach { live ->
        if (live.id.startsWith("local-") && live.clientTurnId in confirmedClientTurns) {
            return@forEach
        }
        val index = merged.indexOfFirst { it.id == live.id }
        if (index < 0) merged += live
        else if (staleSnapshot || snapshotSeq == null || isStreaming(live)) {
            merged[index] = mergeMessage(merged[index], live)
        }
    }
    return state.copy(
        messages = mergeSubtaskMessages(merged),
        works = works.fold(state.works) { acc, work -> mergeRemoteWork(acc, work) },
        cursor = if (snapshotSeq == null) state.cursor else state.cursor.copy(
            lastSeq = maxOf(state.cursor.lastSeq, snapshotSeq),
        ),
        seenEventKeys = if (snapshotSeq == null) state.seenEventKeys else state.seenEventKeys.filter { key ->
            !key.startsWith("conversation:") || key.substringAfter(':').toLong() > snapshotSeq
        },
    )
}

fun appendLocalMessage(state: ChatStreamState, message: RemoteMessage): ChatStreamState =
    state.copy(messages = upsertMessage(state.messages, message))

fun advanceConversationCursor(state: ChatStreamState, seq: Long): ChatStreamState {
    if (seq <= state.cursor.lastSeq) return state
    return state.copy(cursor = state.cursor.copy(lastSeq = seq))
}

fun removeMessage(state: ChatStreamState, messageId: String): ChatStreamState =
    state.copy(messages = state.messages.filterNot { it.id == messageId })

fun beginLocalTurn(state: ChatStreamState, turnId: String): ChatStreamState = state.copy(
    activeTurns = state.activeTurns + (turnId to "streaming"),
    cursor = state.cursor.copy(activeTurnId = turnId),
)

fun confirmTurnStart(state: ChatStreamState, clientTurnId: String, turn: RemoteTurn): ChatStreamState {
    var messages = state.messages
    val localId = "local-$clientTurnId"
    val confirmed = turn.userMessage?.copy(clientTurnId = clientTurnId)
    messages = if (confirmed != null && confirmed.id.isNotBlank()) {
        val index = messages.indexOfFirst { it.id == localId }
        val legacyAt = messages.indexOfFirst {
            it.id.startsWith("local-") && it.role == "user" &&
                it.clientTurnId.isEmpty() && it.content == confirmed.content
        }
        when {
            index >= 0 -> messages.toMutableList().also { it[index] = confirmed }
            legacyAt >= 0 -> messages.toMutableList().also { it[legacyAt] = confirmed }
            else -> upsertMessage(messages, confirmed)
        }
    } else messages.map { message ->
        if (message.id == localId) message.copy(clientTurnId = clientTurnId) else message
    }
    return state.copy(
        messages = messages,
        activeTurns = state.activeTurns + (turn.id to turn.status.ifBlank { "queued" }),
        cursor = state.cursor.copy(activeTurnId = turn.id),
    )
}

fun reconcileTurn(state: ChatStreamState, turn: RemoteTurn): ChatStreamState {
    if (turn.id.isBlank()) return state
    var next = state
    if (turn.userMessage != null) {
        next = confirmTurnStart(next, turn.clientTurnId, turn)
    }
    val terminal = turn.status in listOf("completed", "failed", "cancelled")
    next = next.copy(
        activeTurns = next.activeTurns + (turn.id to turn.status),
        cursor = next.cursor.copy(streaming = !terminal && next.cursor.streaming),
    )
    val reply = turn.replyMessage
    return if (terminal && reply != null && reply.id.isNotBlank()) {
        val streamingId = streamingMessageId(turn.id)
        val position = next.messages.indexOfFirst { it.id == streamingId }
        val withoutStreaming = next.messages.filterNot { it.id == streamingId }
        val messages = when {
            withoutStreaming.any { it.id == reply.id } -> upsertMessage(withoutStreaming, reply)
            position >= 0 -> withoutStreaming.toMutableList().also { it.add(minOf(position, it.size), reply) }
            else -> withoutStreaming + reply
        }
        next.copy(messages = messages)
    } else if (terminal) {
        next.copy(messages = next.messages.filterNot { it.id == streamingMessageId(turn.id) })
    } else next
}

fun mergeRemoteWork(works: List<RemoteWork>, work: RemoteWork?): List<RemoteWork> {
    if (work == null) return works
    val index = works.indexOfFirst { it.id == work.id }
    if (index < 0) return works + work
    if (works[index].revision >= work.revision) return works
    return works.toMutableList().also { it[index] = work }
}

fun isStreaming(messages: List<RemoteMessage>): Boolean = messages.any(::isStreaming)
fun streamingMessages(state: ChatStreamState): List<RemoteMessage> = state.messages.filter(::isStreaming)
fun streamingText(state: ChatStreamState): String =
    streamingMessages(state).firstOrNull()?.content.orEmpty()

fun hasActiveTurn(state: ChatStreamState): Boolean =
    state.activeTurns.values.any { it == "streaming" }

fun RemoteMessage.toAppMessage(time: String): Message = Message(
    id = id,
    role = if (role == "user") "user" else "bot",
    text = content,
    time = time,
    component = component,
    kind = kind,
    fallbackText = fallbackText,
    payload = payload + if (clientTurnId.isEmpty()) emptyMap() else mapOf("client_turn_id" to clientTurnId),
)

fun Message.toRemoteMessage(): RemoteMessage = RemoteMessage(
    id = id,
    role = if (role == "user") "user" else "assistant",
    content = text,
    kind = kind,
    component = component,
    fallbackText = fallbackText,
    payload = payload,
    clientTurnId = payload["client_turn_id"].orEmpty(),
)

/**
 * 历史归并仅保留仍在当前界面状态中的消息；权威快照返回后，旧乐观行和
 * 已删除的子任务卡不能仅凭本机持久缓存再次出现。
 */
fun reconcileHistory(
    fresh: List<Message>,
    existing: List<Message>,
    currentIds: Set<String>? = null,
): List<Message> {
    if (existing.isEmpty()) return fresh
    val byId = existing.associateBy { it.id }
    val byText = existing.groupBy { it.role to it.displayText().trim() }
    val merged = fresh.map { message ->
        val old = byId[message.id]
            ?: byText[message.role to message.displayText().trim()]?.firstOrNull()
        val local = old?.payload?.filterKeys { it.startsWith("choice_") }.orEmpty()
        if (local.isEmpty()) message else message.copy(payload = local + message.payload)
    }
    // 明确传入的 currentIds 包含待发乐观行和已接收的实时事件。
    // 未传集合的旧调用保留历史归并语义，不能用来过滤持久缓存。
    val freshIds = merged.mapTo(HashSet()) { it.id }
    val retainedIds = currentIds ?: existing.mapTo(HashSet()) { it.id }
    val extras = existing.filter { old -> old.id !in freshIds && old.id in retainedIds }
    return merged + extras
}
