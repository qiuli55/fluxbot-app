package top.qiuli55.fluxbot.screens

import android.provider.OpenableColumns
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.qiuli55.fluxbot.data.ApiException
import top.qiuli55.fluxbot.data.Bot
import top.qiuli55.fluxbot.data.CONVERSATION_STREAM_EVENT
import top.qiuli55.fluxbot.data.ChatStreamState
import top.qiuli55.fluxbot.data.HttpStream
import top.qiuli55.fluxbot.data.STREAMING_MESSAGE_ID
import top.qiuli55.fluxbot.data.SseDecoder
import top.qiuli55.fluxbot.data.TURN_STREAM_EVENT
import top.qiuli55.fluxbot.data.TaskStreamEvent
import top.qiuli55.fluxbot.data.appendLocalMessage
import top.qiuli55.fluxbot.data.applyConversationEvent
import top.qiuli55.fluxbot.data.beginLocalTurn
import top.qiuli55.fluxbot.data.createChatStreamState
import top.qiuli55.fluxbot.data.nextReconnectDelay
import top.qiuli55.fluxbot.data.parseTaskStreamEvent
import top.qiuli55.fluxbot.data.reconcileHistory
import top.qiuli55.fluxbot.data.removeMessage
import top.qiuli55.fluxbot.data.setConversationMessages
import top.qiuli55.fluxbot.data.streamingMessages
import top.qiuli55.fluxbot.data.toAppMessage
import top.qiuli55.fluxbot.data.toRemoteMessage
import org.json.JSONObject
import top.qiuli55.fluxbot.data.ComponentAction
import top.qiuli55.fluxbot.data.ComponentNode
import top.qiuli55.fluxbot.data.Message
import top.qiuli55.fluxbot.data.MODEL_SOURCE_BUILTIN
import top.qiuli55.fluxbot.data.PendingDecision
import top.qiuli55.fluxbot.data.OutboxEntry
import top.qiuli55.fluxbot.data.RemoteTurn
import top.qiuli55.fluxbot.data.RemoteWork
import top.qiuli55.fluxbot.data.canOpenFlux
import top.qiuli55.fluxbot.data.fluxOpenUri
import top.qiuli55.fluxbot.data.SendOutbox
import top.qiuli55.fluxbot.data.SendOutboxListener
import top.qiuli55.fluxbot.data.advanceConversationCursor
import top.qiuli55.fluxbot.data.reconcileTurn
import top.qiuli55.fluxbot.data.confirmTurnStart
import top.qiuli55.fluxbot.data.routineTriggerSummary
import top.qiuli55.fluxbot.data.updateRoutineDetail
import top.qiuli55.fluxbot.data.PendingAttachment
import top.qiuli55.fluxbot.data.selectAttachments
import top.qiuli55.fluxbot.nav.LocalStore
import top.qiuli55.fluxbot.nav.LocalUi
import top.qiuli55.fluxbot.nav.Route
import top.qiuli55.fluxbot.nav.Sheet
import top.qiuli55.fluxbot.ui.FIcon
import top.qiuli55.fluxbot.ui.Flux
import top.qiuli55.fluxbot.ui.FluxTheme
import top.qiuli55.fluxbot.ui.IconBtn
import top.qiuli55.fluxbot.ui.PageHead
import top.qiuli55.fluxbot.ui.Pill
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private val CHIPS = listOf("总结未读消息", "安排今天", "查一下资料", "写一条周报")
private val DockBg = Color(0xFF0D1013)

@Composable
fun ChatScreen(botId: String) {
    val store = LocalStore.current
    val ui = LocalUi.current
    val bot = store.bot(botId)

    if (bot == null) {
        Column(Modifier.fillMaxSize().background(Flux.bg)) {
            PageHead("对话", onBack = { ui.back() })
            Text(
                "这个 Bot 已经被删除。\n回首页看看其他的 Bot。",
                fontSize = 13.sp,
                color = Flux.text3,
                lineHeight = 20.sp,
                modifier = Modifier.padding(24.dp),
            )
        }
        return
    }

    val messages = bot.messages
    var input by remember(store.accountId, botId) { mutableStateOf(store.loadChatDraft(botId)) }
    LaunchedEffect(store.accountId, botId, input) {
        store.saveChatDraft(botId, input)
    }
    LaunchedEffect(botId, store.accountId) { store.refreshBuiltinStatus() }
    var typing by remember { mutableStateOf(false) }
    var pendingDecision by remember(botId) { mutableStateOf<PendingDecision?>(null) }
    var approving by remember(botId) { mutableStateOf(false) }
    var awaitingApproval by remember(botId) { mutableStateOf(false) }
    var activeTurnId by remember(botId) { mutableStateOf("") }
    var turnInFlight by remember(botId) { mutableStateOf(false) }
    var pendingEntries by remember(botId) { mutableStateOf<List<OutboxEntry>>(emptyList()) }
    var sendErrors by remember(botId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var chatTaskId by remember(botId) { mutableStateOf(bot.chatTaskId) }
    var streamError by remember(botId) { mutableStateOf("") }
    var conversationReady by remember(botId) { mutableStateOf(false) }
    var conversationEventsSupported by remember(botId) { mutableStateOf(true) }
    var conversationRefreshing by remember(botId) { mutableStateOf(false) }
    var attachments by remember(botId) { mutableStateOf<List<PendingAttachment>>(emptyList()) }
    var attachmentError by remember(botId) { mutableStateOf("") }
    var attachmentScope by remember(botId) { mutableIntStateOf(0) }
    var workBusy by remember(botId) { mutableStateOf("") }
    var workError by remember(botId) { mutableStateOf("") }
    var stopPickerOpen by remember(botId) { mutableStateOf(false) }
    var claimOpen by remember(botId) { mutableStateOf(false) }
    var claimInput by remember(botId) { mutableStateOf("") }
    var claimBusy by remember(botId) { mutableStateOf(false) }
    var followSupported by remember(botId) { mutableStateOf(false) }
    var claimNonce by remember(botId) { mutableIntStateOf(0) }
    val claimRequestId = remember(botId) { UUID.randomUUID().toString() }
    var followNextSend by remember(botId) { mutableStateOf(false) }
    val workActionIds = remember(botId) { mutableMapOf<String, String>() }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val contentResolver = context.contentResolver
    val uploadingAttachments = remember(botId) { mutableSetOf<String>() }

    val remoteChat = bot.remote && !bot.group && bot.id.isNotBlank()

    LaunchedEffect(botId, remoteChat) {
        followSupported = remoteChat && runCatching {
            store.api.nodeFeatures().features["flux_follow_v1"] == true
        }.getOrDefault(false)
    }

    fun uploadAttachment(key: String) {
        val item = attachments.firstOrNull { it.key == key } ?: return
        if (!uploadingAttachments.add(key)) return
        val expectedScope = attachmentScope
        attachments = attachments.map { if (it.key == key) it.copy(error = "") else it }
        ui.scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(item.uri)?.use { it.readBytes() }
                        ?: throw ApiException("无法读取这个文件，请重新选择")
                }
                val uploadId = store.api.upload(item.name, item.mime, bytes)
                if (expectedScope != attachmentScope || !uploadingAttachments.contains(key)) return@launch
                attachments = attachments.map {
                    if (it.key == key) it.copy(uploadId = uploadId, error = "") else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (expectedScope == attachmentScope && uploadingAttachments.contains(key)) {
                    attachments = attachments.map {
                        if (it.key == key) it.copy(error = e.message ?: "附件上传失败，请重试") else it
                    }
                }
            } finally {
                uploadingAttachments.remove(key)
            }
        }
    }

    fun addAttachments(uris: List<Uri>) {
        attachmentError = ""
        val candidates = uris.map { uri ->
            var name = "附件"
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) name = cursor.getString(column) ?: name
            }
            PendingAttachment(
                key = UUID.randomUUID().toString(),
                uri = uri,
                name = name,
                mime = contentResolver.getType(uri).orEmpty(),
            )
        }
        val selected = selectAttachments(attachments, candidates)
        attachments = selected.items
        if (selected.overflow) attachmentError = "每条消息最多添加 5 个附件"
        selected.added.forEach { uploadAttachment(it.key) }
    }

    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) addAttachments(uris)
    }

    /**
     * 事件流的纯状态：负责 seq 去重、增量拼接、子任务归并。
     * 渲染仍以 Store 为准，流事件在这里算完后按需写回 Store。
     */
    var streamState by remember(botId) {
        mutableStateOf(
            createChatStreamState(
                store.bot(botId)?.messages?.map { it.toRemoteMessage() }.orEmpty(),
            ),
        )
    }
    /** 已应用的最大 seq；重连时作为 after_seq。网络线程只读，主线程推进。 */
    val seenSeq = remember(botId) { AtomicLong(0L) }
    val outboxRef = remember(botId) { AtomicReference<SendOutbox?>(null) }
    /** 每次发消息后 +1，让对话流立即重连（新建对话任务后不用等退避）。 */
    var streamKick by remember(botId) { mutableIntStateOf(0) }
    /** 兜底回复的 turnId -> 本地消息 id：流里的最终消息到达时替换掉，避免重复正文。 */
    val fallbackReplies = remember(botId) { mutableMapOf<String, String>() }
    val turnStreamHandles = remember(botId) { ConcurrentHashMap.newKeySet<HttpStream>() }
    val turnStreamScope = rememberCoroutineScope()
    lateinit var syncStreamMessages: (ChatStreamState, ChatStreamState) -> Unit
    lateinit var handleStreamEvent: (TaskStreamEvent, Boolean) -> Unit
    lateinit var watchTurnStream: (String) -> Unit
    lateinit var waitTurn: suspend (String) -> Unit

    suspend fun installSnapshot(snapshot: top.qiuli55.fluxbot.data.ConversationSnapshot) {
        if (snapshot.chatTaskId.isNotBlank()) chatTaskId = snapshot.chatTaskId
        val previous = streamState
        var next = setConversationMessages(
            previous, snapshot.messages, snapshot.works, snapshot.snapshotSeq,
        )
        snapshot.activeTurns.forEach { turn -> next = reconcileTurn(next, turn) }
        streamState = next
        syncStreamMessages(previous, next)
        snapshot.snapshotSeq?.let { seenSeq.set(maxOf(seenSeq.get(), it)) }
    }

    suspend fun catchUpConversation() {
        if (!remoteChat || !conversationEventsSupported) return
        try {
            var after = seenSeq.get()
            while (true) {
                val page = store.api.conversationEvents(botId, after)
                if (page.resetRequired || (page.minAvailableSeq != null && after < page.minAvailableSeq - 1)) {
                    installSnapshot(store.api.conversationSnapshot(botId))
                    return
                }
                page.events.forEach { handleStreamEvent(it, true) }
                seenSeq.set(maxOf(seenSeq.get(), page.nextSeq))
                streamState = advanceConversationCursor(streamState, seenSeq.get())
                if (!page.hasMore || page.nextSeq <= after ||
                    (page.events.isEmpty() && page.nextSeq == after)
                ) return
                after = page.nextSeq
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 404) conversationEventsSupported = false
            else if (e.status == 401) throw e
            else streamError = e.message ?: "回复暂未同步"
        } catch (e: Exception) {
            streamError = e.message ?: "回复暂未同步，重连后会继续更新"
        }
    }

    suspend fun refreshConversation() {
        conversationRefreshing = true
        try {
        installSnapshot(store.api.conversationSnapshot(botId))
        store.reconcileMessages(
            botId,
            streamState.messages.map { it.toAppMessage(store.clock()) },
            streamState.messages.mapTo(HashSet()) { it.id },
        )
        catchUpConversation()
        } finally {
            conversationRefreshing = false
        }
    }

    fun workRequestId(key: String): String = workActionIds.getOrPut(key) { UUID.randomUUID().toString() }

    fun performWorkAction(work: RemoteWork, action: String, deliveryId: String = "") {
        val busyKey = work.id + action + deliveryId
        if (workBusy.isNotEmpty() || action !in listOf("cancel", "resume", "retry_delivery")) return
        workBusy = busyKey
        workError = ""
        val key = "work:${work.id}:$action:$deliveryId"
        ui.scope.launch {
            try {
                val accepted = store.api.workAction(
                    work.id, action, workRequestId(key), work.revision, deliveryId,
                )
                // 202 只表示操作已登记。查询权威工作视图后再更新卡片。
                val refreshed = accepted ?: store.api.work(work.id)
                    ?: throw ApiException("工作状态暂未同步，请稍后刷新")
                streamState = setConversationMessages(streamState, streamState.messages, listOf(refreshed))
                refreshConversation()
                workActionIds.remove(key)
                ui.showToast(when (action) {
                    "cancel" -> "停止请求已提交"
                    "resume" -> "已请求继续"
                    else -> "已请求重新发送"
                })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                workError = e.message ?: "操作暂未确认，请重试"
            } finally {
                workBusy = ""
            }
        }
    }

    fun chooseWorkOption(work: RemoteWork, option: String) {
        val decision = work.decision ?: return
        if (workBusy.isNotEmpty()) return
        workBusy = work.id + "decision"
        workError = ""
        val key = "decision:${decision.decisionId}:$option"
        ui.scope.launch {
            try {
                store.api.chooseDecision(
                    decision.taskId, decision.decisionId, option,
                    decision.expectedRevision, workRequestId(key),
                )
                refreshConversation()
                workActionIds.remove(key)
                ui.showToast(if (option == "拒绝") "已拒绝" else "决定已提交")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                workError = e.message ?: "决定暂未确认，请重试"
            } finally {
                workBusy = ""
            }
        }
    }

    fun openFlux(work: RemoteWork) {
        if (!canOpenFlux(work)) {
            workError = "这份分享已过期或暂时未同步，请先恢复连接"
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(fluxOpenUri(work.fluxFollow!!.openRef)))
        runCatching { context.startActivity(intent) }.onFailure {
            workError = "未找到 Flux 应用，请在已安装 Flux 的设备上打开原任务"
        }
    }

    fun unfollow(work: RemoteWork) {
        val follow = work.fluxFollow ?: return
        if (workBusy.isNotEmpty() || "unfollow" !in work.actions) return
        workBusy = work.id + "unfollow"
        ui.scope.launch {
            try {
                store.api.unfollowFluxLink(follow.linkRef)
                val redacted = RemoteWork(
                    id = work.id,
                    botId = work.botId,
                    revision = work.revision,
                    state = "revoked",
                    fluxFollow = follow.copy(sync = "revoked", revoked = true, openRef = ""),
                )
                streamState = setConversationMessages(
                    streamState,
                    streamState.messages,
                    emptyList(),
                )
                streamState = streamState.copy(
                    works = streamState.works.map { if (it.id == work.id) redacted else it },
                )
                refreshConversation()
                ui.showToast("已停止关注")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                workError = e.message ?: "停止关注暂未确认，请重试"
            } finally {
                workBusy = ""
            }
        }
    }

    fun claimFluxLink() {
        val invite = claimInput.trim()
        if (invite.isBlank() || claimBusy) return
        claimBusy = true
        ui.scope.launch {
            try {
                store.api.claimFluxLink(invite, claimRequestId)
                refreshConversation()
                claimInput = ""
                claimOpen = false
                ui.showToast("已关联到这段私聊")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                workError = e.message ?: "邀请暂未确认，请重试"
            } finally {
                claimBusy = false
            }
        }
    }

    DisposableEffect(botId) {
        onDispose {
            attachmentScope++
            uploadingAttachments.clear()
            outboxRef.getAndSet(null)?.stop()
            turnStreamHandles.toList().forEach { runCatching { it.close() } }
            turnStreamHandles.clear()
        }
    }

    LaunchedEffect(botId, remoteChat, store.accountId) {
        if (!remoteChat) return@LaunchedEffect
        lateinit var outbox: SendOutbox
        val listener = object : SendOutboxListener {
            override fun changed(entries: List<OutboxEntry>) {
                if (outboxRef.get() !== outbox) return
                pendingEntries = entries
                entries.forEach { entry ->
                    val local = Message(
                        id = "local-" + entry.clientTurnId, role = "user", text = entry.content,
                        time = store.clock(), payload = mapOf("client_turn_id" to entry.clientTurnId),
                    )
                    streamState = appendLocalMessage(streamState, local.toRemoteMessage())
                    store.upsertStreamMessage(botId, local.toRemoteMessage())
                }
            }

            override fun accepted(entry: OutboxEntry, turn: RemoteTurn) {
                if (outboxRef.get() !== outbox) return
                sendErrors = sendErrors - entry.clientTurnId
                val previous = streamState
                streamState = confirmTurnStart(streamState, entry.clientTurnId, turn)
                syncStreamMessages(previous, streamState)
                activeTurnId = turn.id
                streamKick++
                watchTurnStream(turn.id)
                ui.scope.launch {
                    waitTurn(turn.id)
                    if (store.bot(botId)?.remote == true) catchUpConversation()
                }
            }

            override fun failed(entry: OutboxEntry, error: Throwable) {
                if (outboxRef.get() === outbox) {
                    sendErrors = sendErrors + (entry.clientTurnId to (error.message ?: "发送暂未确认"))
                }
            }
        }
        outbox = store.createSendOutbox(botId, listener)
        outboxRef.set(outbox)
        try {
            outbox.restore()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            streamError = e.message ?: "无法恢复待发消息"
        }
    }

    /** 把本次事件真正改变的消息写回 Store；每段增量不落盘，最终消息才持久化。 */
    syncStreamMessages = { previous, next ->
        val before = previous.messages.associateBy { it.id }
        next.messages.forEach { message ->
        if (message.id.startsWith(STREAMING_MESSAGE_ID)) return@forEach
            if (before[message.id] != message) store.upsertStreamMessage(botId, message)
        }
    }

    /** 流里的最终消息到达时，撤掉之前补的兜底回复（按 turn_id 或同内容匹配）。 */
    fun dropFallbackReply(event: TaskStreamEvent) {
        if (event.type != "assistant_message" || fallbackReplies.isEmpty()) return
        val turnId = event.data.optString("turn_id")
        val incoming = event.data.optJSONObject("message")
            ?.optString("content")?.trim().orEmpty()
        val match = fallbackReplies.entries.firstOrNull { (id, messageId) ->
            (turnId.isNotEmpty() && id == turnId) ||
                (
                    incoming.isNotEmpty() &&
                        store.bot(botId)?.messages
                            ?.firstOrNull { it.id == messageId }
                            ?.displayText()?.trim() == incoming
                    )
        } ?: return
        fallbackReplies.remove(match.key)
        streamState = removeMessage(streamState, match.value)
        store.removeMessage(botId, match.value)
    }

    /** 在主线程应用一条事件；seq 已在网络线程推进过时这里会直接忽略重放。 */
    handleStreamEvent = handler@{ event, fullConversation ->
        if (fullConversation) {
            if (event.seq <= seenSeq.get()) return@handler
            seenSeq.set(event.seq)
        }
        dropFallbackReply(event)
        val previous = streamState
        val next = applyConversationEvent(previous, event, fullConversation)
        if (next === previous) return@handler
        streamState = next
        // 增量只更新界面上的流式气泡；其它事件（最终消息 / 用户消息 / 子任务）才写回 Store。
        if (event.type != "assistant_delta" && event.type != "assistant_start" &&
            event.type != "assistant_error"
        ) {
            syncStreamMessages(previous, next)
        }
    }

    fun handleStreamData(raw: String, fullConversation: Boolean) {
        parseTaskStreamEvent(raw)?.let { handleStreamEvent(it, fullConversation) }
    }

    /** 本机刚发起的回合再单独订阅一次：对话流暂不可用时仍能实时看到回复。 */
    watchTurnStream = { turnId ->
        turnStreamScope.launch {
            var handle: HttpStream? = null
            var turnSeq = 0L
            try {
                withContext(Dispatchers.IO) {
                    handle = store.api.turnStream(botId, turnId, turnSeq)
                        .also { turnStreamHandles.add(it) }
                    val decoder = SseDecoder()
                    val reader = handle!!.body.bufferedReader(Charsets.UTF_8)
                    val buffer = CharArray(4_096)
                    while (isActive) {
                        val read = reader.read(buffer)
                        if (read < 0) break
                        for (frame in decoder.push(String(buffer, 0, read))) {
                            if (frame.event.isNullOrEmpty() || frame.event == TURN_STREAM_EVENT) {
                                val event = parseTaskStreamEvent(frame.data) ?: continue
                                if (event.seq <= turnSeq) continue
                                turnSeq = event.seq
                                withContext(Dispatchers.Main.immediate) { handleStreamEvent(event, false) }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 对话流是主通道；单轮流连不上时保持安静。
            } finally {
                handle?.let {
                    turnStreamHandles.remove(it)
                    runCatching { it.close() }
                }
            }
        }
    }

    // 内容有变化（含子任务卡更新）就清未读；预览也要跟着最新一条走。
    LaunchedEffect(messages) { store.markRead(botId) }

    // 远端 Bot：可见期间持续轮询待批准决策；离开页面后自动取消。
    suspend fun pollPendingDecisions() {
        val b = store.bot(botId) ?: return
        if (!b.remote || b.group || b.id.isBlank()) return
        try {
            val list = store.api.listPendingDecisions(b.id, chatTaskId)
            pendingDecision = list.firstOrNull()
            if (list.isNotEmpty()) awaitingApproval = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 轮询失败保持安静，不打断正在进行的聊天。
        }
    }

    LaunchedEffect(botId, bot.remote) {
        if (!bot.remote || bot.group) return@LaunchedEffect
        while (true) {
            pollPendingDecisions()
            delay(2000)
        }
    }

    /**
     * 整段对话的实时流：只要聊天页可见就一直保持，回合结束后不关闭
     * （后台子任务与例程结果随后才回来）。发消息时通过 [streamKick] 立即重连。
     */
    LaunchedEffect(botId, remoteChat, conversationReady, streamKick) {
        if (!remoteChat || !conversationReady || !conversationEventsSupported) return@LaunchedEffect
        val open = AtomicReference<HttpStream?>(null)
        val worker = launch(Dispatchers.IO) {
            var backoff = 800L
            while (isActive) {
                var connectedAt = System.nanoTime()
                try {
                    if (!conversationEventsSupported) break
                    val handle = store.api.conversationStream(botId, seenSeq.get())
                    open.set(handle)
                    turnStreamHandles.add(handle)
                    connectedAt = System.nanoTime()
                    val decoder = SseDecoder()
                    val reader = handle.body.bufferedReader(Charsets.UTF_8)
                    val buffer = CharArray(4_096)
                    while (isActive) {
                        val read = reader.read(buffer)
                        if (read < 0) break
                        for (frame in decoder.push(String(buffer, 0, read))) {
                            if (frame.event.isNullOrEmpty() ||
                                frame.event == CONVERSATION_STREAM_EVENT
                            ) {
                                withContext(Dispatchers.Main.immediate) {
                                    handleStreamData(frame.data, true)
                                }
                            }
                        }
                    }
                    val tail = decoder.flush()
                    if (tail != null &&
                        (tail.event.isNullOrEmpty() || tail.event == CONVERSATION_STREAM_EVENT)
                    ) {
                        withContext(Dispatchers.Main.immediate) { handleStreamData(tail.data, true) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (!isActive) break
                    // 登录态已失效：交给全局过期回调，别在这里无限重试。
                    if (e is ApiException && e.status == 401) break
                    if (e is ApiException && e.status == 404) {
                        withContext(Dispatchers.Main.immediate) { conversationEventsSupported = false }
                        break
                    }
                } finally {
                    open.getAndSet(null)?.let {
                        turnStreamHandles.remove(it)
                        runCatching { it.close() }
                    }
                }
                if (!isActive) break
                runCatching { catchUpConversation() }
                if (!conversationEventsSupported) break
                withContext(Dispatchers.Main.immediate) { outboxRef.get()?.let { outbox -> ui.scope.launch { outbox.reconnect() } } }
                delay(backoff)
                backoff = nextReconnectDelay(backoff, (System.nanoTime() - connectedAt) / 1_000_000)
            }
        }
        try {
            worker.join()
        } finally {
            // 离开页面 / 切换 Bot：断开长连接，阻塞中的读会立即返回。
            open.getAndSet(null)?.let {
                turnStreamHandles.remove(it)
                runCatching { it.close() }
            }
            worker.cancel()
        }
    }

    fun pauseRoutine(routineId: String) {
        ui.scope.launch {
            try {
                store.api.updateRoutineDetail(botId, routineId, enabled = false)
                ui.showToast("例程已暂停")
                ui.refreshData()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.showToast(e.message ?: "暂停失败")
            }
        }
    }

    /**
     * 提交兜底回复：事件流没送到最终消息时，至少让用户看到这一轮的回复。
     *
     * 用 `reply-<turnId>` 作 id 并记进 [fallbackReplies]；如果流里的
     * assistant_message 稍后到达，会被就地替换掉而不是再追加一遍。
     */
    fun addFallbackReply(turnId: String, text: String) {
        val id = "reply-$turnId"
        if (store.bot(botId)?.messages?.any { it.id == id } == true) return
        fallbackReplies[turnId] = id
        val message = store.addMessage(botId, "bot", text, id = id)
        streamState = appendLocalMessage(streamState, message.toRemoteMessage())
    }

    // 等这一轮结束；若超时但服务端仍在等用户批准，保留卡片而不是报硬失败。
    waitTurn = waiter@{ turnId ->
        val b = store.bot(botId) ?: return@waiter
        turnInFlight = true
        store.setWorking(b.id, true)
        try {
            val turn = store.api.awaitTurn(b.id, turnId) { status ->
                if (status == "running") typing = true
                if (status == "waiting_for_user_decision" || status == "waiting_for_approval") {
                    typing = false
                    awaitingApproval = true
                    ui.scope.launch { pollPendingDecisions() }
                }
            }
            activeTurnId = ""
            awaitingApproval = false
            typing = false
            val reply = turn.replyText
            if (reply.isNotBlank()) {
                // 内容以事件流为准：先等它一拍，避免和流里的 assistant_message 重复。
                var rendered = streamState.messages.any {
                    it.role == "assistant" && it.content.trim() == reply.trim()
                }
                var waited = 0
                while (!rendered && waited < 2_000) {
                    delay(150)
                    waited += 150
                    rendered = streamState.messages.any {
                        it.role == "assistant" && it.content.trim() == reply.trim()
                    }
                }
                if (!rendered) addFallbackReply(turnId, reply)
            } else {
                // 空正文不伪装成 Bot 回答，让用户刷新权威状态。
                streamError = "这一轮没有可显示的回复，请刷新核对"
            }
            store.markRead(botId)
            pollPendingDecisions()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val stillPending = try {
                store.api.listPendingDecisions(b.id, store.bot(botId)?.chatTaskId.orEmpty())
            } catch (inner: CancellationException) {
                throw inner
            } catch (inner: Exception) {
                emptyList()
            }
            if (stillPending.isNotEmpty()) {
                pendingDecision = stillPending.first()
                awaitingApproval = true
                typing = false
                return@waiter
            }
            activeTurnId = ""
            awaitingApproval = false
            typing = false
            streamError = e.message ?: "回复暂未确认，请刷新重试"
        } finally {
            turnInFlight = false
            typing = false
            store.setWorking(b.id, false)
        }
    }

    fun respondDecision(option: String) {
        val pending = pendingDecision ?: return
        if (approving) return
        approving = true
        val turnId = activeTurnId
        ui.scope.launch {
            try {
                store.api.chooseDecision(pending.taskId, pending.decisionId, option)
                pendingDecision = null
                awaitingApproval = false
                ui.haptic(8)
                ui.showToast(if (option == "拒绝") "已拒绝" else "已允许")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.showToast(e.message ?: "操作失败")
                return@launch
            } finally {
                approving = false
            }
            pollPendingDecisions()
            if (turnId.isNotBlank() && activeTurnId == turnId && !turnInFlight) waitTurn(turnId)
        }
    }

    /** 组件按钮：客户端动作就地处理，服务端动作交给当前决策流程。 */
    fun handleComponentAction(action: ComponentAction) {
        when {
            action.type == "client" && action.name == "open_desktop" -> {
                ui.push(Route.BotDesktop(botId))
            }
            action.type == "client" && action.name == "open_url" && action.url.isNotBlank() -> {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(action.url)))
                }.onFailure { ui.showToast("无法打开链接") }
            }
            action.type == "server" && action.decisionId.isNotBlank() -> {
                val option = action.option.ifBlank { "允许" }
                respondDecision(option)
            }
            action.type == "server" -> {
                ui.showToast("暂不支持这个操作")
            }
        }
    }

    // 先固定旧节点的高水位，再读取历史并补拉，避免首屏历史覆盖到读期间的新事件。
    LaunchedEffect(botId, remoteChat) {
        val b = store.bot(botId) ?: return@LaunchedEffect
        if (!b.remote || b.group || b.id.isBlank()) return@LaunchedEffect
        try {
            val features = try {
                store.api.nodeFeatures()
            } catch (e: ApiException) {
                if (e.status == 404) null else throw e
            }
            val consistentSnapshot = features?.features?.get("conversation_events_v1") == true
            val highWater = if (consistentSnapshot) 0L else try {
                val page = store.api.conversationEvents(botId, 0, 1)
                maxOf(page.latestSeq, page.nextSeq)
            } catch (e: ApiException) {
                if (e.status == 404) {
                    conversationEventsSupported = false
                    0L
                } else throw e
            }
            val snapshot = store.api.conversationSnapshot(botId)
            installSnapshot(snapshot)
            val now = store.clock()
            val fresh = snapshot.messages.map { it.toAppMessage(now) }
            store.reconcileMessages(botId, fresh, streamState.messages.mapTo(HashSet()) { it.id })
            if (snapshot.snapshotSeq == null && highWater > 0) {
                seenSeq.set(maxOf(seenSeq.get(), highWater))
                streamState = advanceConversationCursor(streamState, highWater)
            }
            if (consistentSnapshot || highWater > 0) catchUpConversation()
            conversationReady = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            streamError = e.message ?: "对话暂未加载，请稍后重试"
        }
    }

    // 状态里保留每一轮的流式消息，不能因并发或快照更新丢掉尚未持久化的气泡。
    val displayMessages = streamState.messages.map { it.toAppMessage(store.clock()) }
    val itemCount = 1 + displayMessages.size + streamState.works.size
    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(itemCount, displayMessages.lastOrNull()?.text) {
        if (itemCount > 0 && (nearBottom || followNextSend)) {
            listState.scrollToItem(itemCount - 1)
        }
        followNextSend = false
    }

    fun submit(raw: String, attachmentIds: List<String> = emptyList()) {
        val text = raw.trim()
        if ((text.isEmpty() && attachmentIds.isEmpty()) || bot.group) return
        val submittedAttachments = attachments.filter { it.uploadId in attachmentIds }
        store.saveChatDraft(botId, raw)
        store.builtinSendBlock(bot)?.let { reason ->
            ui.showToast(reason)
            if (bot.modelSource == MODEL_SOURCE_BUILTIN && !store.cloud.isLoggedIn) {
                ui.reset(Route.Login)
            }
            return
        }
        // 用户在输入框直接发言：此前还没作答的选择卡视为跳过，之后不可再提交。
        store.skipPendingChoices(botId)
        input = ""
        store.clearChatDraft(botId)
        if (attachmentIds.isNotEmpty()) {
            attachments.forEach { uploadingAttachments.remove(it.key) }
            attachments = emptyList()
            attachmentError = ""
        }
        followNextSend = true
        // 乐观消息用 local- 前缀：服务端回显同内容时事件流会就地替换它。
        val clientTurnId = UUID.randomUUID().toString()
        val localMessage = Message(
            id = "local-$clientTurnId",
            role = "user",
            text = text,
            time = store.clock(),
            payload = mapOf("client_turn_id" to clientTurnId),
        )
        streamState = appendLocalMessage(streamState, localMessage.toRemoteMessage())

        // 所有远端请求先进入安全队列。离线、切页或进程终止都不能制造假成功。
        if (!bot.group && bot.remote && bot.id.isNotBlank()) {
            val outbox = outboxRef.get()
            if (outbox == null) {
                input = raw
                attachments = submittedAttachments
                streamState = removeMessage(streamState, localMessage.id)
                sendErrors = sendErrors + (clientTurnId to "对话还在连接，请稍后重试")
                return
            }
            ui.scope.launch {
                typing = true
                try {
                    outbox.enqueue(text, clientTurnId = clientTurnId, attachmentIds = attachmentIds)
                    sendErrors = sendErrors - clientTurnId
                } catch (e: CancellationException) {
                    input = raw
                    attachments = submittedAttachments
                    streamState = removeMessage(streamState, localMessage.id)
                    throw e
                } catch (e: Exception) {
                    input = raw
                    attachments = submittedAttachments
                    streamState = removeMessage(streamState, localMessage.id)
                    sendErrors = sendErrors + (clientTurnId to (e.message ?: "发送暂未确认"))
                }
            }
            return
        }

        // 本地 Bot 的单聊仍交给旧任务接口，用真实模型回复（不再本地模拟）。
        if (!bot.group) {
            store.setWorking(botId, true)
            ui.scope.launch {
                typing = true
                try {
                    var taskId = store.bot(botId)?.taskId?.takeUnless { it == "null" }.orEmpty()
                    if (taskId.isEmpty()) {
                        taskId = store.api.createTask(
                            text, bot.name, bot.shape, bot.palette, bot.model, bot.modelKeyId,
                        )
                        store.setTaskId(botId, taskId)
                    }
                    // 触发后端回答；回复从增量事件轮询取回（公网入口 20 秒就会断开空闲连接）
                    val seq = store.api.lastSeq(taskId)
                    val send = ui.scope.async<Throwable?> {
                        try {
                            store.api.sendMessage(taskId, text)
                            null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            e
                        }
                    }
                    val reply = store.api.waitForReply(taskId, seq, send = send)
                    typing = false
                    store.addMessage(botId, "bot", reply)
                    store.markRead(botId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    typing = false
                    streamError = e.message ?: "发送暂未确认，请重试"
                } finally {
                    store.setWorking(botId, false)
                }
            }
            return
        }

        // 旧本机群没有服务端轮次与权限边界，保留只读历史，不向成员私聊扇出。
    }

    /**
     * 选择卡提交：把选择结果作为一条普通用户消息发回对话（走与输入框相同的
     * addMessage + startTurn 路径）。本地先落「已答」状态，再处理卡上已有的
     * 服务端动作（决策卡仍走 respondDecision），最后发送回复。
     */
    fun handleChoiceSubmit(
        msg: Message,
        choice: ComponentNode.Choice,
        selectedIds: List<String>,
        custom: String,
    ) {
        val reply = choiceReplyText(choice, selectedIds, custom)
        if (reply.isBlank()) return
        store.setChoiceState(botId, msg.id, "answered", selectedIds, custom.trim())
        val action = choice.action
        if (action != null) {
            when {
                action.type == "client" -> handleComponentAction(action)
                action.type == "server" && action.decisionId.isNotBlank() ->
                    respondDecision(action.option.ifBlank { "允许" })
                // 通用 choice 没有服务端动作：不发明新动作名，只发用户回复。
            }
        }
        submit(reply)
    }

    Column(Modifier.fillMaxSize().background(Flux.bg).imePadding()) {
        ChatHead(
            bot = bot,
            onOpen = {
                if (bot.group) ui.sheet = Sheet.GroupMembers(botId) else ui.push(Route.BotDetail(botId))
            },
        )

        val groupMembers = if (bot.group) store.groupMembers(bot) else emptyList()

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "system") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Text(
                        if (bot.group) "今天 · ${groupMembers.joinToString("、") { it.name }} 的群聊"
                        else "今天 · 与 ${bot.name} 的对话",
                        fontSize = 11.sp,
                        color = Flux.text4,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF0C0F12))
                            .border(1.dp, Flux.lineSoft, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            val lastUserIndex = displayMessages.indexOfLast { it.role == "user" }
            itemsIndexed(displayMessages, key = { _, msg -> msg.id }) { index, msg ->
                MessageRow(
                    msg = msg,
                    senderBot = groupMembers.firstOrNull { it.name == msg.sender },
                    onLongPress = { ui.sheet = Sheet.MessageMenu(botId, msg.id, msg.displayText()) },
                    onComponentAction = ::handleComponentAction,
                    choiceState = choiceCardState(msg, hasLaterUserMessage = lastUserIndex > index),
                    onChoiceSubmit = ::handleChoiceSubmit,
                    onOpenSubtask = { ui.push(Route.BotDetail(botId, tab = 2)) },
                    onOpenRoutine = { routineId ->
                        ui.sheet = Sheet.RoutineDetail(botId, routineId)
                    },
                    onPauseRoutine = ::pauseRoutine,
                    deliveryState = when {
                        sendErrors.containsKey(msg.payload["client_turn_id"]) -> "发送未确认"
                        msg.id.startsWith("local-") && pendingEntries.any {
                            it.clientTurnId == msg.payload["client_turn_id"]
                        } -> "等待服务器确认"
                        else -> ""
                    },
                    deliveryError = sendErrors[msg.payload["client_turn_id"]].orEmpty(),
                    onRetrySend = {
                        val id = msg.payload["client_turn_id"].orEmpty()
                        sendErrors = sendErrors - id
                        ui.scope.launch {
                            try {
                                outboxRef.get()?.retry(id)
                            } catch (e: Exception) {
                                sendErrors = sendErrors + (id to (e.message ?: "重试失败"))
                            }
                        }
                    },
                    onDiscardSend = {
                        val id = msg.payload["client_turn_id"].orEmpty()
                        ui.scope.launch {
                            try {
                                outboxRef.get()?.discard(id)
                                streamState = removeMessage(streamState, msg.id)
                                store.removeMessage(botId, msg.id)
                                sendErrors = sendErrors - id
                            } catch (e: Exception) {
                                sendErrors = sendErrors + (id to (e.message ?: "撤回失败"))
                            }
                        }
                    },
                )
            }
            streamState.works.filter { it.fluxFollow?.sync != "revoked" }.forEach { work ->
                item(key = "work-${work.id}") {
                    RemoteWorkCard(
                        work = work,
                        busy = workBusy.isNotEmpty(),
                        onAction = { action, deliveryId -> performWorkAction(work, action, deliveryId) },
                        onChoose = { chooseWorkOption(work, it) },
                        onOpenFlux = { openFlux(work) },
                        onUnfollow = { unfollow(work) },
                    )
                }
            }
            if (followSupported) {
                item(key = "flux-claim-entry") {
                    Text(
                        "连接 Flux 任务",
                        color = Flux.accent,
                        fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { claimNonce += 1; claimOpen = true }.padding(12.dp),
                    )
                }
            }
        }

        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Flux.lineSoft))
            pendingDecision?.let { pending ->
                ApprovalCard(
                    decision = pending,
                    busy = approving,
                    waiting = awaitingApproval,
                    onChoose = { respondDecision(it) },
                )
            }
            if (!bot.group) ChatChips { submit(it) }
            if (workError.isNotBlank()) {
                Text(workError, color = Flux.danger, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            if (streamError.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        streamError,
                        color = Flux.danger,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (remoteChat) {
                        Text(
                            "刷新",
                            color = Flux.text,
                            fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !conversationRefreshing) {
                                streamError = ""
                                ui.scope.launch {
                                    try {
                                        refreshConversation()
                                        streamError = ""
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        streamError = e.message ?: "刷新失败，请重试"
                                    }
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            if (bot.group) {
                Text(
                    "这是旧版本机群聊，历史仅供查看。升级前不会向成员私聊发送消息。",
                    color = Flux.text3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            val stoppableWorks = streamState.works.filter { "cancel" in it.actions }
            ChatComposer(
                hint = if (bot.group) "旧群聊仅供查看" else "发消息给 ${bot.name}",
                input = input,
                onInputChange = { input = it },
                onSend = { submit(input, attachments.mapNotNull { it.uploadId }) },
                onAttach = {
                    if (remoteChat) {
                        attachmentPicker.launch(arrayOf("*/*"))
                    } else {
                        ui.showToast("这个 Bot 尚未连接远端，暂时不能发送附件")
                    }
                },
                enabled = !bot.group,
                hasAttachments = attachments.isNotEmpty(),
                attachmentsReady = attachments.all { it.uploadId != null && it.error.isEmpty() },
                canStop = !bot.group && input.isBlank() && attachments.isEmpty() && stoppableWorks.isNotEmpty(),
                onStop = {
                    if (stoppableWorks.size == 1) performWorkAction(stoppableWorks.first(), "cancel")
                    else stopPickerOpen = true
                },
            )
            if (attachments.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(attachments, key = { it.key }) { attachment ->
                        Column(
                            Modifier.widthIn(max = 240.dp).clip(RoundedCornerShape(12.dp))
                                .background(Flux.panel2).border(1.dp, Flux.line, RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    attachment.name,
                                    color = Flux.text,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (attachment.error.isNotBlank()) {
                                    Text("重试", color = Flux.accent, fontSize = 11.sp,
                                        modifier = Modifier.clickable { uploadAttachment(attachment.key) }.padding(4.dp))
                                }
                                Text("移除", color = Flux.text3, fontSize = 11.sp,
                                    modifier = Modifier.clickable {
                                        uploadingAttachments.remove(attachment.key)
                                        attachments = attachments.filterNot { it.key == attachment.key }
                                    }.padding(4.dp))
                            }
                            Text(
                                attachment.error.ifBlank {
                                    if (attachment.uploadId != null) "可以发送" else "正在上传"
                                },
                                color = if (attachment.error.isBlank()) Flux.text3 else Flux.danger,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
            }
            if (attachmentError.isNotBlank()) {
                Text(attachmentError, color = Flux.danger, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }
    }
    if (stopPickerOpen) {
        val stoppableWorks = streamState.works.filter { "cancel" in it.actions }
        AlertDialog(
            onDismissRequest = { stopPickerOpen = false },
            title = { Text("停止哪件工作？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    stoppableWorks.forEach { work ->
                        Text(
                            work.title.ifBlank { "未命名工作" },
                            color = Flux.text,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    stopPickerOpen = false
                                    performWorkAction(work, "cancel")
                                }
                                .padding(14.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Text("取消", color = Flux.text2, modifier = Modifier.clickable { stopPickerOpen = false }.padding(12.dp))
            },
        )
    }
    if (claimOpen) {
        AlertDialog(
            onDismissRequest = { claimOpen = false },
            title = { Text("连接 Flux 任务") },
            text = {
                Column {
                    Text("在 Flux 的任务分享界面获取一次性邀请。邀请不会发送到聊天中。", color = Flux.text3, fontSize = 12.sp)
                    key(claimNonce) { BasicTextField(
                        value = claimInput,
                        onValueChange = { claimInput = it },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).background(Flux.panel3).padding(12.dp),
                        textStyle = TextStyle(color = Flux.text, fontSize = 14.sp),
                    ) }
                }
            },
            confirmButton = {
                Text(if (claimBusy) "正在核对…" else "核对并连接", color = if (claimInput.isBlank() || claimBusy) Flux.text4 else Flux.accent, modifier = Modifier.clickable(enabled = claimInput.isNotBlank() && !claimBusy) { claimFluxLink() }.padding(12.dp))
            },
            dismissButton = { Text("取消", color = Flux.text3, modifier = Modifier.clickable { claimOpen = false }.padding(12.dp)) },
        )
    }
}

@Composable
internal fun ChatChips(onPick: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CHIPS.forEach { chip ->
            Text(
                chip,
                fontSize = 12.sp,
                color = Flux.text2,
                modifier = Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(Color(0xFF0C0F12))
                    .border(1.dp, Flux.line, RoundedCornerShape(15.dp))
                    .clickable { onPick(chip) }
                    .padding(horizontal = 13.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
internal fun ChatComposer(
    hint: String,
    input: String,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onAttach: () -> Unit,
    enabled: Boolean = true,
    hasAttachments: Boolean = false,
    attachmentsReady: Boolean = true,
    canStop: Boolean = false,
    onStop: () -> Unit = {},
) {
    val canSend = enabled && (input.trim().isNotEmpty() || hasAttachments) && attachmentsReady
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (enabled) RoundPlus(onAttach)
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 40.dp, max = 120.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(DockBg)
                .border(1.dp, Flux.line, RoundedCornerShape(20.dp))
                .alpha(if (enabled) 1f else 0.6f)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Box(Modifier.weight(1f)) {
                if (input.isEmpty()) {
                    Text(
                        hint,
                        fontSize = 14.sp,
                        color = Flux.text4,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = input,
                    onValueChange = onInputChange,
                    enabled = enabled,
                    textStyle = TextStyle(fontSize = 14.sp, color = Flux.text, lineHeight = 20.sp),
                    cursorBrush = SolidColor(Flux.accent),
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (input.isBlank() && !hasAttachments && canStop) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Flux.accent).clickable(onClick = onStop),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(2.dp)).background(Flux.ink))
            }
        } else {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Flux.accent)
                    .alpha(if (canSend) 1f else 0.35f)
                    .clickable(enabled = canSend) { onSend() },
                contentAlignment = Alignment.Center,
            ) {
                FIcon(FIcon.Send, size = 18.dp, color = Flux.ink)
            }
        }
    }
}

@Composable
private fun ChatHead(
    bot: Bot,
    onOpen: () -> Unit,
    /** 截图快照关闭交互与动画；生产路径保持默认值。 */
    interactive: Boolean = true,
    subtitleOverride: String? = null,
) {
    val ui = if (interactive) LocalUi.current else null
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconBtn(FIcon.Back, onClick = { ui?.back() })
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onOpen() },                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BotAvatar(bot, 34.dp, animated = interactive)
                Column {
                    Text(
                        bot.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight(560),
                        color = Flux.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        Modifier.padding(top = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (bot.group || subtitleOverride != null) {
                            Text(
                                subtitleOverride ?: "${LocalStore.current.groupMembers(bot).size} 个成员 · 旧群聊只读",
                                fontSize = 11.sp,
                                color = Flux.text3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            IconBtn(FIcon.More, onClick = { ui?.sheet = Sheet.BotMenu(bot.id) })
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Flux.lineSoft))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageRow(
    msg: Message,
    senderBot: Bot?,
    onLongPress: () -> Unit,
    /** 生产路径传入真实触感；截图脚手架保持空回调。 */
    onLikeHaptic: () -> Unit = {},
    onComponentAction: (ComponentAction) -> Unit = {},
    choiceState: ChoiceCardState = ChoiceCardState.Pending,
    choicePreview: ChoicePreview? = null,
    onChoiceSubmit: (Message, ComponentNode.Choice, List<String>, String) -> Unit = { _, _, _, _ -> },
    onOpenSubtask: (() -> Unit)? = null,
    onOpenRoutine: ((String) -> Unit)? = null,
    onPauseRoutine: ((String) -> Unit)? = null,
    deliveryState: String = "",
    deliveryError: String = "",
    onRetrySend: () -> Unit = {},
    onDiscardSend: () -> Unit = {},
) {
    if (msg.kind == "subtask" || msg.kind == "routine_created" || msg.kind == "decision_result") {
        InlineEventCard(msg, onOpenSubtask, onOpenRoutine, onPauseRoutine)
        return
    }
    val user = msg.role == "user"
    var liked by remember { mutableStateOf(false) }
    val likeScale = remember { Animatable(1f) }
    val likeScope = rememberCoroutineScope()
    val hasComponent = msg.component != null
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxW = maxWidth * 0.79f
        val sender = if (user) null else senderBot
        val withAvatar = sender != null
        // 组件卡片比普通气泡宽一些，否则表格 / 按钮会被挤成竖条。
        val rowMax = if (hasComponent) maxWidth * 0.93f else maxW
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (user) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Top,
        ) {
            if (sender != null) {
                BotAvatar(sender, 28.dp)
                Spacer(Modifier.width(8.dp))
            }
            Column(
                Modifier
                    .widthIn(max = if (withAvatar) rowMax - 36.dp else rowMax),
                horizontalAlignment = if (user) Alignment.End else Alignment.Start,
            ) {
                if (!user && msg.sender != null && !withAvatar) {
                    Text(
                        msg.sender,
                        fontSize = 11.5.sp,
                        color = Flux.text3,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 5.dp),
                    )
                }
                val shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 18.dp,
                    bottomStart = if (user) 18.dp else 7.dp,
                    bottomEnd = if (user) 7.dp else 18.dp,
                )
                Column(
                    Modifier
                        .clip(shape)
                        .background(if (user) Flux.accentSoft else Flux.panel2)
                        .border(1.dp, if (user) Flux.accentLine else Flux.line, shape)
                        .then(if (hasComponent) Modifier.combinedClickable(onClick = {}, onLongClick = onLongPress) else Modifier)
                        .padding(
                            horizontal = if (hasComponent) 9.dp else 14.dp,
                            vertical = if (hasComponent) 8.dp else 11.dp,
                        ),
                ) {
                    if (hasComponent) {
                        ComponentView(
                            msg.component,
                            onComponentAction,
                            choiceState = choiceState,
                            choicePreview = choicePreview,
                            onChoiceSubmit = { choice, ids, custom ->
                                onChoiceSubmit(msg, choice, ids, custom)
                            },
                        )
                    } else {
                        SelectionContainer {
                            Text(
                                msg.displayText(),
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                                color = if (user) Color(0xFFD9FFF1) else Color(0xFFDBE2DF),
                            )
                        }
                    }
                }
                Row(
                    Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(msg.time, fontSize = 10.sp, color = Flux.text4)
                    if (deliveryState.isNotBlank()) Text(deliveryState, fontSize = 10.sp, color = Flux.text3)
                    if (!user) {
                        // 高定规范：点赞 k=380 / c=18 微弹，一次回弹后归位。
                        FIcon(
                            FIcon.Heart,
                            size = 13.dp,
                            color = if (liked) Flux.accent else Flux.text4,
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = likeScale.value
                                    scaleY = likeScale.value
                                    transformOrigin = TransformOrigin(0.5f, 0.6f)
                                }
                                .clickable {
                                    liked = !liked
                                    onLikeHaptic()
                                    likeScope.launch {
                                        likeScale.snapTo(0.86f)
                                        likeScale.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(dampingRatio = 0.46f, stiffness = 380f),
                                        )
                                    }
                                },
                        )
                    }
                }
                if (deliveryError.isNotBlank()) {
                    Text(
                        deliveryError,
                        color = Flux.danger,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 3.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 5.dp)) {
                        Text("重试", color = Flux.accent, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onRetrySend))
                        Text("撤回", color = Flux.text3, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onDiscardSend))
                    }
                }
            }
        }
    }
}

/** 对话里的系统事件卡：后台子任务 / Bot 创建的例程 / 已处理审批。 */
@Composable
internal fun InlineEventCard(
    msg: Message,
    onOpenSubtask: (() -> Unit)?,
    onOpenRoutine: ((String) -> Unit)?,
    onPauseRoutine: ((String) -> Unit)?,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Flux.panel2)
            .border(1.dp, Flux.line, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        when (msg.kind) {
            "subtask" -> {
                val status = msg.payload["status"].orEmpty()
                val running = status in setOf(
                    "running", "executing", "queued", "pending", "waiting_for_user_decision",
                )
                val title = msg.payload["title"].orEmpty().ifBlank { msg.displayText() }
                // 事件里的 data.message 优先，其次历史字段 summary / result。
                val summary = msg.payload["message"].orEmpty()
                    .ifBlank { msg.payload["summary"].orEmpty() }
                    .ifBlank { msg.payload["result"].orEmpty() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(7.dp).clip(CircleShape)
                            .background(if (running) Flux.warn else Flux.text4),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        title.ifBlank { "后台子任务" },
                        fontSize = 13.sp,
                        fontWeight = FontWeight(560),
                        color = Flux.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Pill(
                        when {
                            running -> "运行中"
                            status == "completed" -> "已完成"
                            status == "cancelled" -> "已取消"
                            status == "failed" -> "失败"
                            else -> "已结束"
                        },
                        if (running) Flux.warn else if (status == "failed") Flux.danger else Flux.text3,
                        if (running) Color(0x1FE8B25E) else Flux.panel3,
                    )
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    if (running) "运行中 · 不占用对话" else summary.ifBlank { "结果已回到对话" },
                    fontSize = 11.5.sp,
                    color = Flux.text3,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onOpenSubtask != null) {
                    Text(
                        "查看子任务",
                        fontSize = 11.5.sp,
                        color = Flux.accent,
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .clickable { onOpenSubtask() },
                    )
                }
            }
            "routine_created" -> {
                val routineId = msg.payload["routine_id"].orEmpty()
                    .ifBlank { msg.payload["id"].orEmpty() }
                val name = msg.payload["name"].orEmpty().ifBlank { "新例程" }
                val schedule = msg.payload["schedule"].orEmpty()
                val next = msg.payload["next"].orEmpty()
                    .ifBlank { msg.payload["next_run_at"].orEmpty() }
                Text("Bot 已为你创建例程", fontSize = 11.sp, color = Flux.accent)
                Spacer(Modifier.height(5.dp))
                Text(
                    name,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight(560),
                    color = Flux.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    listOfNotNull(
                        schedule.takeIf { it.isNotBlank() },
                        next.takeIf { it.isNotBlank() }?.let { "下次 $it" },
                    ).joinToString(" · ").ifBlank { "已排期" },
                    fontSize = 11.5.sp,
                    color = Flux.text3,
                )
                Row(
                    Modifier.padding(top = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onOpenRoutine != null && routineId.isNotBlank()) {
                        InlineAction("查看") { onOpenRoutine(routineId) }
                    }
                    if (onPauseRoutine != null && routineId.isNotBlank()) {
                        InlineAction("暂停") { onPauseRoutine(routineId) }
                    }
                }
            }
            else -> {
                val decision = runCatching {
                    msg.payload["decision"]?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
                }.getOrNull()
                val kind = decision?.optString("kind").orEmpty()
                val meta = decision?.optJSONObject("meta")
                val channel = meta?.optString("channel").orEmpty()
                val tool = meta?.optString("tool_name").orEmpty()
                val label = when {
                    channel.isNotBlank() -> when (channel) {
                        "feishu" -> "飞书"
                        "wecom" -> "企业微信"
                        "dingtalk" -> "钉钉"
                        else -> channel
                    }
                    tool.isNotBlank() -> tool
                    kind == "approval_rule_change" -> "审批规则"
                    else -> "审批"
                }
                val question = decision?.optString("question").orEmpty().ifBlank { msg.displayText() }
                val chosen = decision?.optString("chosen").orEmpty()
                val expired = msg.payload["expired"] == "true"
                val status = when {
                    expired -> "已过期"
                    chosen.isNotBlank() -> "已$chosen"
                    else -> "已处理"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$label · $question",
                        fontSize = 12.5.sp,
                        color = Flux.text2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    Pill(
                        status,
                        if (expired) Flux.text3 else Flux.accent,
                        if (expired) Flux.panel3 else Flux.accentSoft,
                    )
                }
            }
        }
    }
}

@Composable
private fun InlineAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Flux.panel3)
            .border(1.dp, Flux.line, RoundedCornerShape(15.dp))
            .clickable { onClick() }
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.5.sp, color = Flux.text)
    }
}

/** 群聊工作中：头像堆叠 + 正在完成 / 多个 bot 正在工作。 */
@Composable
private fun GroupWorkingRow(bots: List<Bot>) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        AvatarStack(bots)
        Text(
            if (bots.size <= 1) "正在完成..." else "「${bots.first().name}」等 ${bots.size} 个 bot 正在工作",
            fontSize = 12.5.sp,
            color = Flux.text3,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AvatarStack(bots: List<Bot>) {
    val shown = bots.take(4)
    val size = 24.dp
    val step = 16.dp
    Box(
        Modifier
            .height(size)
            .width(size + step * (shown.size - 1).coerceAtLeast(0)),
    ) {
        shown.forEachIndexed { i, b ->
            Box(Modifier.offset(x = step * i)) { BotAvatar(b, size) }
        }
    }
}

@Composable
private fun TypingRow(animated: Boolean = true) {
    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = 7.dp,
        bottomEnd = 18.dp,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Row(
            Modifier
                .clip(shape)
                .background(Flux.panel2)
                .border(1.dp, Flux.line, shape)
                .padding(horizontal = 14.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            repeat(3) { i ->
                val a = if (!animated) {
                    // 截图固定帧：三点同时可见，避免无限动画被拍到空白。
                    listOf(1f, 0.68f, 0.42f)[i]
                } else {
                    val t = rememberInfiniteTransition(label = "typing$i")
                    val animatedAlpha by t.animateFloat(
                        initialValue = 0.35f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            tween(600, delayMillis = i * 150, easing = LinearEasing),
                            RepeatMode.Reverse,
                        ),
                        label = "typingA$i",
                    )
                    animatedAlpha
                }
                Box(Modifier.size(6.dp).clip(CircleShape).background(Flux.text3.copy(alpha = a)))
            }
        }
    }
}

/** 审批卡：工具 / 出站草稿 / 通用决策，只存在于界面上，不写入消息列表。 */
@Composable
internal fun ApprovalCard(
    decision: PendingDecision,
    busy: Boolean,
    waiting: Boolean,
    onChoose: (String) -> Unit,
) {
    val channel = decision.meta["channel"].orEmpty()
    val tool = decision.meta["tool_name"].orEmpty()
    when {
        channel.isNotBlank() || decision.kind.endsWith("_outbound") ->
            OutboundApprovalCard(decision, busy, waiting, onChoose)
        tool.isNotBlank() || decision.kind in setOf(
            "high_risk_command", "protected_access", "rule_match", "tool_permission_prompt",
        ) -> ToolApprovalCard(decision, busy, waiting, onChoose)
        else -> GenericApprovalCard(decision, busy, waiting, onChoose)
    }
}

@Composable
private fun ApprovalShell(
    title: String,
    badgeColor: Color,
    note: String,
    busy: Boolean,
    waiting: Boolean,
    options: List<String>,
    onChoose: (String) -> Unit,
    body: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 10.dp)
            .clip(shape)
            .background(Flux.panel2)
            .border(1.dp, Flux.line, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(badgeColor))
            Text(
                title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight(560),
                color = Flux.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        body()
        Text(
            if (waiting) "等待你的批准 · $note" else note,
            fontSize = 10.5.sp,
            color = Flux.text4,
            modifier = Modifier.padding(top = 8.dp),
        )
        val labels = options.ifEmpty { listOf("允许", "拒绝") }
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            labels.forEach { label ->
                val primary = label != "拒绝" && (label == "允许" || labels.size == 1)
                ApprovalButton(
                    label = label,
                    primary = primary,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = { onChoose(label) },
                )
            }
        }
    }
}

@Composable
private fun ToolApprovalCard(
    decision: PendingDecision,
    busy: Boolean,
    waiting: Boolean,
    onChoose: (String) -> Unit,
) {
    val tool = decision.meta["tool_name"].orEmpty()
    val command = decision.detail.lineSequence()
        .firstOrNull { it.startsWith("命令：") }
        ?.removePrefix("命令：")
        ?.trim()
        .orEmpty()
    val risk = decision.detail.lineSequence()
        .firstOrNull { it.startsWith("风险：") }
        ?.removePrefix("风险：")
        ?.trim()
        .orEmpty()
    val dir = decision.meta["working_dir"].orEmpty()
    ApprovalShell(
        title = decision.question.ifBlank {
            if (tool.isBlank()) "需要你批准" else "Claude 请求使用 $tool"
        },
        badgeColor = Flux.warn,
        note = "仅本次有效 · 10 分钟无响应自动拒绝",
        busy = busy,
        waiting = waiting,
        options = decision.options,
        onChoose = onChoose,
    ) {
        if (command.isNotBlank()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 9.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF090B0D))
                    .border(1.dp, Flux.lineSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Text(
                    command,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFFCFE9DE),
                    lineHeight = 17.sp,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
                if (dir.isNotBlank()) {
                    Text(
                        dir,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Flux.text4,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }
        } else if (decision.detail.isNotBlank()) {
            Text(
                decision.detail,
                fontSize = 12.sp,
                color = Flux.text3,
                lineHeight = 18.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (risk.isNotBlank()) {
            Text(
                "风险：$risk",
                fontSize = 10.5.sp,
                color = Flux.warn,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun OutboundApprovalCard(
    decision: PendingDecision,
    busy: Boolean,
    waiting: Boolean,
    onChoose: (String) -> Unit,
) {
    val channel = decision.meta["channel"].orEmpty()
    val channelText = when (channel) {
        "feishu" -> "飞书"
        "wecom" -> "企业微信"
        "dingtalk" -> "钉钉"
        "email" -> "邮箱"
        else -> channel.ifBlank { "频道" }
    }
    val chat = decision.meta["chat_id"].orEmpty()
    val preview = decision.detail.lineSequence()
        .filterNot { it.startsWith("准备发送到") || it.startsWith("触发规则：") }
        .joinToString("\n")
        .trim()
    ApprovalShell(
        title = listOfNotNull(
            "发送到$channelText",
            chat.takeIf { it.isNotBlank() },
        ).joinToString(" · "),
        badgeColor = Flux.accent,
        note = "出站草稿 · 允许后只发送一次",
        busy = busy,
        waiting = waiting,
        options = decision.options,
        onChoose = onChoose,
    ) {
        if (preview.isNotBlank()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 9.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Flux.panel3)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
            ) {
                Text(
                    preview,
                    fontSize = 12.sp,
                    color = Flux.text2,
                    lineHeight = 18.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun GenericApprovalCard(
    decision: PendingDecision,
    busy: Boolean,
    waiting: Boolean,
    onChoose: (String) -> Unit,
) {
    ApprovalShell(
        title = decision.question.ifBlank { "需要你批准" },
        badgeColor = Flux.warn,
        note = "仅本次有效",
        busy = busy,
        waiting = waiting,
        options = decision.options,
        onChoose = onChoose,
    ) {
        if (decision.detail.isNotBlank()) {
            Text(
                decision.detail,
                fontSize = 12.sp,
                color = Flux.text3,
                lineHeight = 18.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun ApprovalButton(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .height(38.dp)
            .clip(shape)
            .background(if (primary) Flux.accent else Flux.panel3)
            .border(1.dp, if (primary) Flux.accent else Flux.line, shape)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight(560),
            color = if (primary) Flux.ink else Flux.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 仅用于 JVM 截图（Paparazzi）的聊天页快照。
 *
 * 复用真实 ChatHead / MessageRow / TypingRow / GroupWorkingRow / ApprovalCard /
 * 快捷 chips / 输入栏，但不读取 LocalStore、不轮询远端决策、不发网络请求。
 */
@Composable
internal fun ChatSnapshot(
    bot: Bot,
    messages: List<Message>,
    pending: PendingDecision? = null,
    approving: Boolean = false,
    waiting: Boolean = false,
    typing: Boolean = false,
    workingBots: List<Bot> = emptyList(),
    groupMembers: List<Bot> = emptyList(),
    input: String = "",
    fontFamily: FontFamily? = null,
    onAction: (String) -> Unit = {},
    onComponentAction: (ComponentAction) -> Unit = {},
    /** 截图脚手架：显式指定选择卡状态 / 初始展开与勾选。 */
    choiceState: ChoiceCardState? = null,
    choicePreview: ChoicePreview? = null,
) {
    FluxTheme {
        val inheritedStyle = LocalTextStyle.current
        CompositionLocalProvider(
            LocalTextStyle provides if (fontFamily != null) {
                inheritedStyle.copy(fontFamily = fontFamily)
            } else {
                inheritedStyle
            },
        ) {
            Column(Modifier.fillMaxSize().background(Flux.bg)) {
                ChatHead(
                    bot = bot,
                    onOpen = {},
                    interactive = false,
                    subtitleOverride = if (bot.group) {
                        "${groupMembers.size} 个成员 · 群聊"
                    } else {
                        if (bot.remote) "远端 Bot" else "仅本机"
                    },
                )

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "system") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            Text(
                                if (bot.group) {
                                    "今天 · ${groupMembers.joinToString("、") { it.name }} 的群聊"
                                } else {
                                    "今天 · 与 ${bot.name} 的对话"
                                },
                                fontSize = 11.sp,
                                color = Flux.text4,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF0C0F12))
                                    .border(1.dp, Flux.lineSoft, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    val lastUserIndex = messages.indexOfLast { it.role == "user" }
                    itemsIndexed(messages, key = { _, msg -> msg.id }) { index, msg ->
                        MessageRow(
                            msg = msg,
                            senderBot = groupMembers.firstOrNull { it.name == msg.sender },
                            onLongPress = {},
                            onComponentAction = onComponentAction,
                            choiceState = choiceState
                                ?: choiceCardState(msg, hasLaterUserMessage = lastUserIndex > index),
                            choicePreview = choicePreview,
                        )
                    }
                    if (typing) {
                        item(key = "typing") { TypingRow(animated = false) }
                    }
                    if (workingBots.isNotEmpty()) {
                        item(key = "working") { GroupWorkingRow(workingBots) }
                    }
                }

                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Flux.lineSoft))
                    pending?.let {
                        ApprovalCard(
                            decision = it,
                            busy = approving,
                            waiting = waiting,
                            onChoose = onAction,
                        )
                    }
                    ChatChips(onPick = onAction)
                    ChatComposer(
                        hint = if (bot.group) "在群里发消息" else "发消息给 ${bot.name}",
                        input = input,
                        onInputChange = {},
                        onSend = {},
                        onAttach = {},
                    )
                }
            }
        }
    }
}

@Composable
private fun RoundPlus(onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(DockBg)
            .border(1.dp, Flux.line, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        FIcon(FIcon.Plus, size = 18.dp, color = Flux.text2)
    }
}
