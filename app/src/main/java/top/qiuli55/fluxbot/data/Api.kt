package top.qiuli55.fluxbot.data

import android.net.Uri

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.UUID
import javax.net.ssl.SSLException

/** 后端返回的一条 Bot（已换算成 App 的形体 / 配色 key）。 */
data class RemoteBot(
    val id: String,
    val name: String,
    val shape: String,
    val palette: String,
    val description: String,
    val taskId: String,
    val chatTaskId: String = "",
    val computer: String = "",
)

/** 后端异步会话里的一轮对话。 */
data class RemoteTurn(
    val id: String,
    val status: String = "",
    val error: String = "",
    val errorCode: String = "",
    val replyText: String = "",
    val userText: String = "",
    val clientTurnId: String = "",
    val userMessage: RemoteMessage? = null,
    val replyMessage: RemoteMessage? = null,
)

data class ConversationSnapshot(
    val messages: List<RemoteMessage>,
    val chatTaskId: String = "",
    val snapshotSeq: Long? = null,
    val activeTurns: List<RemoteTurn> = emptyList(),
    val works: List<RemoteWork> = emptyList(),
)

data class ConversationEventPage(
    val events: List<TaskStreamEvent>,
    val nextSeq: Long,
    val hasMore: Boolean,
    val latestSeq: Long,
    val minAvailableSeq: Long? = null,
    val resetRequired: Boolean = false,
)

/**
 * 会话历史里的一条消息。
 *
 * 服务端对任何 kind 都返回 `role` / `kind` / `content` / `payload`；
 * 组件消息（kind=component 或既有类型附带 payload.component）解析出 [component]，
 * 解析失败时保留 [content] / [fallbackText] 走纯文本。
 */
data class RemoteMessage(
    val role: String,
    val content: String,
    val kind: String = "text",
    val component: ComponentNode? = null,
    val fallbackText: String = "",
    val createdAt: String = "",
    /** 服务端 payload 的扁平化副本（子任务状态 / 决策结果等内联卡片用）。 */
    val payload: Map<String, String> = emptyMap(),
    /** 服务端消息 id；历史与事件流共用，用它去重 / 续传。 */
    val id: String = "",
    val clientTurnId: String = "",
) {
    fun displayText(): String = content.ifBlank { fallbackText }
}

/**
 * 解析会话接口返回的一条消息。
 *
 * 不按 kind 过滤：文本、component 以及附带 payload.component 的既有类型
 * （file_card / plan_card / handoff / subtask / run_finished / secure_input /
 * decision …）都会变成 [RemoteMessage]。组件无法解析时保留 content / fallback。
 */
internal fun parseRemoteMessage(o: JSONObject): RemoteMessage? {
    val role = o.optStringOrEmpty("role").ifEmpty { "assistant" }
    val kind = o.optStringOrEmpty("kind").ifEmpty { "text" }
    val content = o.optStringOrEmpty("content")
    // payload 可能是对象，也可能是历史数据里的 JSON 字符串。
    val payload = when (val raw = o.opt("payload")) {
        is JSONObject -> raw
        is String -> runCatching { JSONObject(raw) }.getOrNull()
        else -> null
    }
    val envelope = parseComponentEnvelope(payload)
    return RemoteMessage(
        role = role,
        content = content,
        kind = kind,
        component = envelope?.root,
        fallbackText = envelope?.fallbackText.orEmpty(),
        createdAt = o.optStringOrEmpty("created_at"),
        payload = flattenPayload(payload),
        id = o.optStringOrEmpty("id"),
        clientTurnId = o.optStringOrEmpty("client_turn_id"),
    )
}

/** payload 里的嵌套对象（如 decision）序列化成字符串，卡片只做展示。 */
internal fun flattenPayload(payload: JSONObject?): Map<String, String> {
    if (payload == null) return emptyMap()
    val result = LinkedHashMap<String, String>()
    payload.keys().forEach { key ->
        when (val value = payload.opt(key)) {
            null, JSONObject.NULL -> Unit
            is String -> if (value.isNotBlank()) result[key] = value
            is JSONObject -> result[key] = value.toString()
            is JSONArray -> result[key] = value.toString()
            else -> result[key] = value.toString()
        }
    }
    return result
}

/** 云端密钥库提供的一个可选模型；keyId 空表示运行时原生模型。 */
data class RemoteModel(
    val model: String,
    val keyName: String,
    val keyId: String,
)

/** 云端模型目录：默认模型 + 可选路由模型（与 Web 端同一个筛选源）。 */
data class ModelCatalog(
    val defaultModel: String,
    val options: List<RemoteModel>,
)

/** 一条等待用户批准的任务决策（高风险工具会使用「允许 / 拒绝」）。 */
data class PendingDecision(
    val taskId: String,
    val decisionId: String,
    val question: String,
    val detail: String,
    val options: List<String>,
    val kind: String,
    /** 决策 meta：command / channel / draft_id / chat_id 等展示字段。 */
    val meta: Map<String, String> = emptyMap(),
)

/** 远端 Bot 的一条长期记忆。 */
data class RemoteMemory(
    val id: String,
    val text: String,
    val source: String,
    val ts: String,
)

/** 远端 Bot 的一条定时任务。 */
data class RemoteRoutine(
    val id: String,
    val title: String,
    val time: String,
    val freq: String,
    val enabled: Boolean,
    /** 结果通知策略：origin = 发回原处（默认），none = 不发。 */
    val notify: String = "origin",
)

/** 一次任务的运行记录（用于 Bot 页的运行历史）。 */
data class RemoteTask(
    val id: String,
    val status: String,
    val title: String,
    val createdAt: String,
    val finishedAt: String,
    val error: String,
)

/**
 * 后端签发的一次云桌面会话；profile 由服务端计算，客户端直接使用。
 * ticket 模式下 token（gateway_token）与 bridgeKey 可能为空，连接时优先用 ticket。
 */
data class DesktopSession(
    val host: String,
    val token: String,
    val bridge: String,
    val bridgeKey: String,
    val profile: String,
    val ticket: String,
    val expiresAt: String,
)

/** 一个外部连接器（当前只有 GitHub）。 */
data class RemoteConnector(
    val id: String,
    val name: String,
    val description: String,
    val connected: Boolean,
    val account: String,
    val displayName: String,
    val avatarUrl: String,
    val scopes: List<String>,
    val connectedAt: String,
    /** calendar 专有：ics / caldav，未连接时为空。 */
    val mode: String = "",
    /** calendar 专有：脱敏后的主机名（不含完整 URL）。 */
    val host: String = "",
    val status: String = "",
    val lastVerifiedAt: String = "",
)

data class ConnectorCatalogEntry(
    val id: String,
    val name: String,
    val description: String = "",
    val available: Boolean = true,
)

data class ConnectorDirectory(
    val catalog: List<ConnectorCatalogEntry>,
    val connectors: List<RemoteConnector>,
)

/** 设备码登录的起始信息：用户在浏览器里输入 userCode 并授权。 */
data class DeviceLogin(
    val flowId: String,
    val userCode: String,
    val verificationUri: String,
    val verificationUriComplete: String,
    val expiresIn: Int,
    val interval: Int,
)

/** 一次轮询结果：pending / success / expired / failed。 */
data class ConnectorPoll(
    val status: String,
    val connector: RemoteConnector?,
    val message: String,
)

class ApiException(
    message: String,
    val status: Int = 0,
    val code: String = "",
) : Exception(message)

/** 与 optString 不同：JSONObject.NULL / 缺失字段都返回空串，而不是字面量 "null"。 */
internal fun JSONObject.optStringOrEmpty(key: String): String =
    if (isNull(key)) "" else optString(key)

/**
 * flux-bot 后端的最小客户端：只依赖 HttpURLConnection + org.json，不引入新依赖。
 *
 * 服务器地址存在普通 SharedPreferences；访问令牌属于登录态，按账号用 Keystore 加密保存。
 */
class Api internal constructor(
    private val prefs: KeyValueStore,
    private val secure: SecretStore,
    private val cloud: CloudAuthManager? = null,
    private val logger: (String) -> Unit = {},
    /** 长连接（SSE）用的流式传输；普通请求仍走 [HttpTransport]。 */
    private val streamTransport: StreamingHttpTransport = UrlConnectionStreamingHttpTransport(),
    private val requestTransport: HttpTransport = UrlConnectionHttpTransport(),
) {

    /** 生产入口：普通设置走 SharedPreferences，令牌走 Keystore 加密的 SecureStore。 */
    constructor(
        context: Context,
        cloud: CloudAuthManager? = null,
        logger: (String) -> Unit = {},
    ) : this(
        SharedPrefsKeyValueStore(context.getSharedPreferences("fluxbot.api", Context.MODE_PRIVATE)),
        SecureStore(context),
        cloud,
        logger,
    )

    /** 默认请求栈：系统 HttpURLConnection（Android 上支持 PATCH）。 */
    private val systemTransport: HttpTransport = requestTransport

    /** PATCH 专用：系统实现拒绝时（桌面 JVM）才回退到原始 socket。 */
    private val patchTransport: HttpTransport = PatchFallbackHttpTransport(
        primary = systemTransport,
        fallback = RawHttpTransport(),
        logger = logger,
    )

    /** 当前账号；令牌按账号隔离，切账号时由 Store 更新。 */
    var accountId: String? = null

    /**
     * 云账号登录时 true：请求优先带 Flux 账号 access token；
     * 未登录云账号 / 使用设备配对时 false，继续沿用设备令牌。
     */
    var useCloudAuth: Boolean = false

    /**
     * 当前请求应使用的 Bearer：云账号令牌优先，没有则退回设备令牌。
     * 媒体下载等同步路径只看已缓存的 access token，不会在这里触发网络刷新。
     */
    val authToken: String
        get() {
            if (useCloudAuth) {
                cloud?.cachedAccessToken()?.takeIf { it.isNotBlank() }?.let { return it }
            }
            return token
        }

    private val tokenKey: String
        get() = accountId?.let { "acc.$it.api_token" } ?: SYS_TOKEN_KEY

    var baseUrl: String
        get() {
            val saved = prefs.getString("base_url")?.trim()?.trimEnd('/')
            // 旧的 InstaBox 裸域名在国内被 DNS 污染，自动迁移到 flux.qiuli55.top 反代
            if (saved.isNullOrEmpty() || saved.contains("instabox.tech")) return DEFAULT_BASE_URL
            return saved
        }
        set(value) {
            prefs.putString("base_url", value.trim().trimEnd('/'))
        }

    var token: String
        get() = secure.get(tokenKey) ?: secure.get(SYS_TOKEN_KEY) ?: migrateLegacyToken() ?: ""
        set(value) {
            secure.put(tokenKey, value.trim())
            prefs.remove("token")
        }

    /** 旧版本把令牌明文放在 SharedPreferences 里，读到后立刻迁进 Keystore 并清掉明文。 */
    private fun migrateLegacyToken(): String? {
        val old = prefs.getString("token")?.trim().orEmpty()
        if (old.isEmpty()) return null
        secure.put(SYS_TOKEN_KEY, old)
        prefs.remove("token")
        return old
    }

    suspend fun health(): Boolean = withContext(Dispatchers.IO) {
        request("GET", "/api/v1/health", null).optBoolean("success", true)
    }

    suspend fun listBots(): List<RemoteBot> = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/bots", null).optJSONArray("data") ?: JSONArray()
        (0 until data.length()).map { parseBot(data.getJSONObject(it)) }
    }

    // ---------- 设备配对 ----------

    /** 用 8 位配对码换取本机设备令牌；返回 fbd_ 开头的新令牌。 */
    suspend fun pairDevice(code: String, deviceName: String): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("code", code.trim().uppercase())
                .put("device_name", deviceName)
            val data = request("POST", "/api/v1/devices/pair", body).getJSONObject("data")
            data.optStringOrEmpty("token").ifBlank {
                throw ApiException("配对失败：服务器未返回令牌")
            }
        }

    /** 撤销本机令牌；令牌已失效（401）也视为退出成功。 */
    suspend fun revokeThisDevice(): Unit = withContext(Dispatchers.IO) {
        try {
            request("POST", "/api/v1/devices/me/revoke", JSONObject())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status != 401) throw e
        }
    }

    // ---------- Bot 桌面 ----------

    /**
     * 桌面全局配置：configured 由服务端判定，ticket 模式下凭据可能为 JSON null。
     * 缺少 data 时按未配置处理，让界面停在提示页而不是抛异常。
     */
    suspend fun desktopConfig(): DesktopConfig = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/desktop", null).optJSONObject("data") ?: JSONObject()
        parseDesktopConfig(data)
    }

    /** 换取这个 Bot 的桌面会话；gateway_token 可能为空，此时页面改用 ticket。 */
    suspend fun desktopSession(botId: String): DesktopSession = withContext(Dispatchers.IO) {
        val data = request("POST", "/api/v1/bots/$botId/desktop/session", JSONObject())
            .optJSONObject("data")
            ?: throw ApiException("服务器未返回桌面会话")
        parseDesktopSession(data)
    }

    suspend fun createBot(name: String, shape: String, palette: String): RemoteBot =
        createBot(name, shape, palette, UUID.randomUUID().toString())

    suspend fun createBot(
        name: String,
        shape: String,
        palette: String,
        clientRequestId: String,
    ): RemoteBot =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("name", name)
                .put("description", "由 Flux Bot App 创建")
                .put("avatar_shape", AvatarMap.toServerShape(shape))
                .put("avatar_color", AvatarMap.toServerPalette(palette))
                .put("client_request_id", clientRequestId)
            parseBot(request("POST", "/api/v1/bots", body).getJSONObject("data"))
        }

    suspend fun nodeFeatures(): NodeFeatures = withContext(Dispatchers.IO) {
        val features = request("GET", "/api/v1/bot-node/features", null)
            .optJSONObject("data")?.optJSONObject("features") ?: JSONObject()
        NodeFeatures(features.keys().asSequence().associateWith { features.optBoolean(it) })
    }

    suspend fun connectorDirectory(): ConnectorDirectory = withContext(Dispatchers.IO) {
        val catalog = try {
            request("GET", "/api/v1/connectors/catalog", null).dataArray().let { data ->
                (0 until data.length()).mapNotNull { index ->
                    val item = data.optJSONObject(index) ?: return@mapNotNull null
                    val id = item.optStringOrEmpty("id")
                    if (id.isBlank()) null else ConnectorCatalogEntry(
                        id = id,
                        name = item.optStringOrEmpty("name").ifBlank { id },
                        description = item.optStringOrEmpty("description"),
                        available = item.optBoolean("available", true),
                    )
                }
            }
        } catch (e: ApiException) {
            if (e.status !in listOf(404, 405, 501)) throw e
            emptyList()
        }
        val connectors = listConnectors()
        ConnectorDirectory(
            catalog = catalog.ifEmpty {
                connectors.map { ConnectorCatalogEntry(it.id, it.name, it.description) }
            },
            connectors = connectors,
        )
    }

    suspend fun deleteBot(id: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/bots/$id", null)
    }

    /** 建一个不自动执行的任务，作为这个 Bot 的对话容器；返回 taskId。 */
    suspend fun createTask(
        description: String,
        botName: String,
        shape: String,
        palette: String,
        model: String = "",
        keyId: String = "",
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("description", description)
            .put("start", false)
            .put("bot_name", botName)
            .put("avatar_shape", AvatarMap.toServerShape(shape))
            .put("avatar_color", AvatarMap.toServerPalette(palette))
        if (model.isNotBlank()) body.put("model", model)
        if (keyId.isNotBlank()) body.put("key_id", keyId)
        request("POST", "/api/v1/tasks", body).getJSONObject("data").getString("id")
    }

    /** 云端模型目录：与 Web 端同一个筛选源（原生模型 + 密钥库模型）。 */
    suspend fun listModels(): ModelCatalog = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/dsh/models", null).getJSONObject("data")
        val items = data.optJSONArray("key_models") ?: JSONArray()
        val options = (0 until items.length()).mapNotNull {
            val o = items.getJSONObject(it)
            val model = o.optStringOrEmpty("model").trim()
            val keyId = o.optStringOrEmpty("key_id").trim()
            if (model.isEmpty() || keyId.isEmpty()) null
            else RemoteModel(model, o.optStringOrEmpty("key_name"), keyId)
        }
        ModelCatalog(data.optStringOrEmpty("model"), options)
    }

    /** 切换已有对话（任务）的模型；model 留空 = 回到平台默认。 */
    suspend fun setTaskModel(taskId: String, model: String, keyId: String?) =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("model", model)
            if (!keyId.isNullOrBlank() && model.isNotBlank()) body.put("key_id", keyId)
            request("POST", "/api/v1/tasks/$taskId/model", body)
        }

    // ---------- 外部连接器 ----------

    /** 当前本地账号的连接器清单（服务端按 X-Flux-Account 隔离）。 */
    suspend fun listConnectors(): List<RemoteConnector> = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/connectors", null).optJSONArray("data") ?: JSONArray()
        (0 until data.length()).map { parseConnector(data.getJSONObject(it)) }
    }

    /** 发起 GitHub 设备码登录。 */
    suspend fun startGithubLogin(): DeviceLogin = withContext(Dispatchers.IO) {
        val data = request("POST", "/api/v1/connectors/github/login/start", JSONObject())
            .getJSONObject("data")
        DeviceLogin(
            flowId = data.getString("flow_id"),
            userCode = data.optString("user_code"),
            verificationUri = data.optString("verification_uri", "https://github.com/login/device"),
            verificationUriComplete = data.optString("verification_uri_complete"),
            expiresIn = data.optInt("expires_in", 900),
            interval = data.optInt("interval", 5),
        )
    }

    /** 轮询设备码授权结果；服务端会按 GitHub 返回的 interval 限流。 */
    suspend fun pollGithubLogin(flowId: String): ConnectorPoll = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/connectors/github/login/$flowId", null)
            .getJSONObject("data")
        ConnectorPoll(
            status = data.optString("status"),
            connector = data.optJSONObject("connector")?.let(::parseConnector),
            message = data.optString("message"),
        )
    }

    /** 断开当前账号的 GitHub 连接（只删服务端记录，不影响 GitHub 上的授权本身）。 */
    suspend fun disconnectGithub(): RemoteConnector = withContext(Dispatchers.IO) {
        parseConnector(request("DELETE", "/api/v1/connectors/github", null).getJSONObject("data"))
    }

    /** 远端 Bot 的默认模型（定时开工也用它）；model 留空 = 清掉覆盖。 */
    suspend fun updateBotModel(botId: String, model: String, keyId: String?) =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("model", model)
            if (!keyId.isNullOrBlank() && model.isNotBlank()) body.put("key_id", keyId)
            request("POST", "/api/v1/bots/$botId/model", body)
        }

    /** 发一条聊天消息，返回模型的回复文本。 */
    suspend fun sendMessage(taskId: String, content: String): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("content", content)
            val data = request("POST", "/api/v1/tasks/$taskId/messages", body, timeoutMs = 120_000)
                .getJSONObject("data")
            val messages = data.optJSONArray("messages") ?: JSONArray()
            (0 until messages.length())
                .map { messages.getJSONObject(it) }
                .lastOrNull { it.optString("role") == "assistant" }
                ?.optString("content")
                ?.takeIf { it.isNotBlank() }
                ?: throw ApiException("模型没有返回内容")
        }

    /**
     * 等这一轮助手回复。
     *
     * 公网入口对空闲连接约 20 秒就会断开（返回 502），而模型出完整回复要 30 秒以上，
     * 所以不能干等 POST：POST 只负责触发，回复改从这里轮询增量事件取回。
     */
    suspend fun waitForReply(
        taskId: String,
        afterSeq: Int,
        timeoutMs: Long = 180_000,
        send: Deferred<Throwable?>? = null,
    ): String {
        var seq = afterSeq
        var failures = 0
        var emptyPolls = 0
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            delay(700)
            if (send != null && send.isCompleted) {
                val error = send.await()
                if (error != null && isDefiniteSendFailure(error)) {
                    throw ApiException(
                        "发送失败：${error.message ?: "未知错误"}",
                        (error as? ApiException)?.status ?: 0,
                    )
                }
            }
            val events = try {
                pollEvents(taskId, seq)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += 1
                if (failures >= 3) throw e
                continue
            }
            failures = 0
            if (events.isEmpty()) {
                emptyPolls += 1
                // 服务端重启后 seq 会从 0 重新开始；此时 after_seq 太大永远取不到事件。
                if (emptyPolls >= 10) {
                    emptyPolls = 0
                    val maxSeq = try {
                        pollEvents(taskId, 0).maxOfOrNull { it.seq } ?: 0
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        seq
                    }
                    if (maxSeq < seq) {
                        seq = 0
                        continue
                    }
                }
                continue
            }
            emptyPolls = 0
            for (event in events) {
                seq = maxOf(seq, event.seq)
                when (event.type) {
                    "assistant_message" -> {
                        val text = event.data.optJSONObject("message")
                            ?.optStringOrEmpty("content").orEmpty()
                        if (text.isNotBlank()) return text
                    }
                    "assistant_error" -> {
                        val reason = event.data.optStringOrEmpty("error").ifBlank { "模型返回异常" }
                        throw ApiException(reason)
                    }
                }
            }
        }
        throw ApiException("等模型回复超时")
    }

    /** 请求确定没有到达服务端 / 被明确拒绝时立即失败；其余（超时、5xx）继续等回复。 */
    private fun isDefiniteSendFailure(error: Throwable): Boolean = when (error) {
        is ApiException -> error.status in 400..499
        is UnknownHostException, is ConnectException, is SSLException -> true
        else -> false
    }

    /** 发消息之前记下当前事件序号，之后只看比它新的回复事件。 */
    suspend fun lastSeq(taskId: String): Int =
        runCatching { pollEvents(taskId, 0).maxOfOrNull { it.seq } ?: 0 }.getOrDefault(0)

    /** 拉取任务的历史消息，返回 (role, content) 列表。 */
    suspend fun listMessages(taskId: String): List<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            val data = request("GET", "/api/v1/tasks/$taskId/messages?limit=100", null)
                .optJSONArray("data") ?: JSONArray()
            (0 until data.length()).map {
                val o = data.getJSONObject(it)
                o.optString("role") to o.optString("content")
            }
        }

    // ---------- Bot 异步会话 ----------

    /** 发起一轮对话；client_turn_id 重复时后端直接返回同一轮（幂等）。 */
    suspend fun startTurn(
        botId: String,
        content: String,
        clientTurnId: String,
        attachmentIds: List<String> = emptyList(),
    ): RemoteTurn =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("content", content)
                .put("client_turn_id", clientTurnId)
                .put("attachment_ids", JSONArray(attachmentIds))
            val data = request("POST", "/api/v1/bots/$botId/turns", body).getJSONObject("data")
            parseTurn(data.getJSONObject("turn"))
        }

    /**
     * 长轮询一轮对话的当前状态。
     *
     * 公网入口约 20 秒断开空闲连接，所以 wait 最多 15 秒，读超时留到 25 秒。
     */
    suspend fun pollTurn(botId: String, turnId: String, waitSeconds: Int = 15): RemoteTurn =
        withContext(Dispatchers.IO) {
            val data = request(
                "GET",
                "/api/v1/bots/$botId/turns/$turnId?wait=$waitSeconds",
                null,
                timeoutMs = 25_000,
            ).getJSONObject("data")
            parseTurn(data.getJSONObject("turn"))
        }

    /** 一直轮询到这一轮结束；容忍少量瞬时网络 / 网关错误。 */
    suspend fun awaitTurn(
        botId: String,
        turnId: String,
        overallTimeoutMs: Long = 15 * 60_000L,
        onStatus: (String) -> Unit = {},
    ): RemoteTurn {
        val deadline = System.currentTimeMillis() + overallTimeoutMs
        var lastStatus = ""
        var failures = 0
        while (System.currentTimeMillis() < deadline) {
            val turn = try {
                pollTurn(botId, turnId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketTimeoutException) {
                failures += 1
                if (failures > 3) throw e
                delay(backoffMillis(failures))
                continue
            } catch (e: ApiException) {
                if (e.status != 502 && e.status != 503 && e.status != 504) throw e
                failures += 1
                if (failures > 3) throw e
                delay(backoffMillis(failures))
                continue
            } catch (e: IOException) {
                failures += 1
                if (failures > 3) throw e
                delay(backoffMillis(failures))
                continue
            }
            failures = 0
            if (turn.status != lastStatus) {
                lastStatus = turn.status
                onStatus(turn.status)
            }
            when (turn.status) {
                "completed" -> return turn
                "failed" -> throw ApiException(
                    turnFailureMessage(turn),
                    0,
                    turn.errorCode,
                )
                "cancelled" -> throw ApiException(
                    "这一轮已被取消",
                    0,
                    turn.errorCode,
                )
                // queued / running 以及未知状态都继续等
            }
        }
        throw ApiException("等待回复超时")
    }

    /** 附件先上传，发送轮次时只提交返回的不透明 upload_id。 */
    suspend fun upload(name: String, mime: String, bytes: ByteArray): String =
        withContext(Dispatchers.IO) {
            fun encode(value: String): String =
                URLEncoder.encode(value, "UTF-8").replace("+", "%20")
            val data = request(
                method = "POST",
                path = "/api/v1/uploads?name=${encode(name)}&mime=${encode(mime)}",
                body = null,
                rawBody = bytes,
                contentType = "application/octet-stream",
            ).optJSONObject("data") ?: throw ApiException("附件上传响应缺少 upload_id")
            data.optStringOrEmpty("upload_id").ifBlank {
                throw ApiException("附件上传响应缺少 upload_id")
            }
        }

    /**
     * 拉取 Bot 会话历史。
     *
     * 不再丢弃非文本 kind：服务端会为 file_card / plan_card / handoff / subtask /
     * run_finished / secure_input / decision 等既有类型附带 payload.component，
     * 这里统一解析成组件树交给渲染器；没有组件树的消息退回 content。
     */
    suspend fun conversation(botId: String, limit: Int = 50): List<RemoteMessage> =
        conversationSnapshot(botId, limit).messages

    suspend fun conversationSnapshot(botId: String, limit: Int = 50): ConversationSnapshot =
        withContext(Dispatchers.IO) {
            val data = request("GET", "/api/v1/bots/$botId/conversation?limit=$limit", null)
                .optJSONObject("data") ?: JSONObject()
            val messages = data.optJSONArray("messages") ?: JSONArray()
            val parsed = (0 until messages.length()).mapNotNull { index ->
                val o = messages.optJSONObject(index) ?: return@mapNotNull null
                parseRemoteMessage(o)
            }
            // 历史里同一子任务会有开始 / 完成等多条状态消息：进入会话时先归并成一张卡。
            val works = data.optJSONArray("works")?.let { array ->
                (0 until array.length()).mapNotNull { parseRemoteWork(array.optJSONObject(it)) }
            }.orEmpty()
            val turns = data.optJSONArray("active_turns")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    array.optJSONObject(index)?.let(::parseTurn)
                }
            }.orEmpty()
            ConversationSnapshot(
                messages = mergeSubtaskMessages(parsed),
                chatTaskId = data.optStringOrEmpty("chat_task_id"),
                snapshotSeq = if (data.has("snapshot_seq")) data.optLong("snapshot_seq") else null,
                activeTurns = turns,
                works = works,
            )
        }

    suspend fun conversationEvents(botId: String, afterSeq: Long, limit: Int = 100): ConversationEventPage =
        withContext(Dispatchers.IO) {
            val data = request(
                "GET",
                "/api/v1/bots/$botId/conversation/events?after_seq=$afterSeq&limit=$limit",
                null,
            ).optJSONObject("data") ?: JSONObject()
            val rawEvents = data.optJSONArray("events") ?: JSONArray()
            val events = (0 until rawEvents.length()).mapNotNull { index ->
                rawEvents.optJSONObject(index)?.let { parseTaskStreamEvent(it.toString()) }
            }
            ConversationEventPage(
                events = events,
                nextSeq = data.optLong("next_seq", afterSeq),
                hasMore = data.optBoolean("has_more"),
                latestSeq = data.optLong("latest_seq", data.optLong("next_seq", afterSeq)),
                minAvailableSeq = if (data.has("min_available_seq")) data.optLong("min_available_seq") else null,
                resetRequired = data.optBoolean("reset_required"),
            )
        }

    suspend fun work(workId: String): RemoteWork? = withContext(Dispatchers.IO) {
        parseRemoteWork(
            request("GET", "/api/v1/works/$workId", null)
                .optJSONObject("data")?.optJSONObject("work"),
        )
    }

    suspend fun claimFluxLink(invite: String, clientRequestId: String): RemoteWork? =
        withContext(Dispatchers.IO) {
            parseRemoteWork(
                request("POST", "/api/v1/flux-links/claim", JSONObject()
                    .put("invite", invite)
                    .put("client_request_id", clientRequestId))
                    .optJSONObject("data")?.optJSONObject("work"),
            )
        }

    suspend fun unfollowFluxLink(linkRef: String): Unit = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/flux-links/${Uri.encode(linkRef)}", null)
        Unit
    }

    suspend fun workAction(
        workId: String,
        action: String,
        clientActionId: String,
        expectedRevision: Long,
        deliveryId: String = "",
    ): RemoteWork? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("client_action_id", clientActionId)
            .put("expected_revision", expectedRevision)
            .put("action", action)
        if (deliveryId.isNotBlank()) body.put("delivery_id", deliveryId)
        parseRemoteWork(
            request("POST", "/api/v1/works/$workId/actions", body)
                .optJSONObject("data")?.optJSONObject("work"),
        )
    }

    // ---------- 对话事件流（SSE） ----------

    /**
     * 整段对话的实时事件流，回合结束后仍保持连接（后台子任务、例程结果随后才回来）。
     *
     * 用 Bearer 鉴权（云账号令牌优先，否则设备令牌），与普通请求共用
     * `X-Flux-Account` 和 401 刷新重试一次的逻辑；不使用网页端的 Cookie / EventSource。
     */
    suspend fun conversationStream(botId: String, afterSeq: Long): HttpStream =
        withContext(Dispatchers.IO) {
            openEventStream(
                "/api/v1/bots/$botId/conversation/stream?after_seq=${afterSeq.coerceAtLeast(0)}",
            )
        }

    /** 单轮对话的实时事件流；对话流暂时不可用时作为兜底。 */
    suspend fun turnStream(botId: String, turnId: String, afterSeq: Long): HttpStream =
        withContext(Dispatchers.IO) {
            openEventStream(
                "/api/v1/bots/$botId/turns/$turnId/stream?after_seq=${afterSeq.coerceAtLeast(0)}",
            )
        }

    private suspend fun openEventStream(path: String): HttpStream {
        val cloudToken = if (useCloudAuth) cloud?.accessTokenForRequest() else null
        if (useCloudAuth && cloudToken == null) {
            throw ApiException("登录已过期，请重新登录", 401, "cloud_expired")
        }
        return try {
            openEventStreamOnce(path, cloudToken ?: token)
        } catch (e: ApiException) {
            if (e.status == 401 && cloudToken != null && cloud != null) {
                val refreshed = cloud.refreshAfterUnauthorized(cloudToken) ?: throw e
                openEventStreamOnce(path, refreshed)
            } else {
                throw e
            }
        }
    }

    private fun openEventStreamOnce(path: String, bearer: String): HttpStream {
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "text/event-stream"
        headers["Cache-Control"] = "no-cache"
        if (bearer.isNotBlank()) headers["Authorization"] = "Bearer $bearer"
        accountId?.takeIf { it.isNotBlank() }?.let { headers["X-Flux-Account"] = it }
        val stream = streamTransport.open(
            HttpRequest(
                method = "GET",
                url = baseUrl + path,
                headers = headers,
                timeoutMs = STREAM_READ_TIMEOUT_MS,
                connectTimeoutMs = 15_000,
            ),
        )
        if (stream.code !in 200..299) {
            val text = runCatching {
                stream.body.bufferedReader().use { it.readText().take(4_096) }
            }.getOrDefault("")
            stream.close()
            val root = runCatching { JSONObject(text) }.getOrNull()
            val message = root?.optStringOrEmpty("message").orEmpty()
                .ifBlank { "连接对话流失败（HTTP ${stream.code}）" }
            throw ApiException(message, stream.code, root?.optStringOrEmpty("code").orEmpty())
        }
        return stream
    }

    // ---------- 审批（任务决策） ----------

    /**
     * 列出这个 Bot 正在等待用户批准的决策。
     *
     * 先查所有 waiting_for_user_decision 的任务；如果已知 chatTaskId 且它不在列表里，
     * 再单独取一次 /tasks/{chatTaskId}，避免聊天任务因分页 / 过滤条件被漏掉。
     */
    suspend fun listPendingDecisions(
        botId: String,
        chatTaskId: String = "",
    ): List<PendingDecision> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, PendingDecision>()
        val tasks = request(
            "GET",
            "/api/v1/bots/$botId/tasks?status=waiting_for_user_decision",
            null,
        ).dataArray()
        for (i in 0 until tasks.length()) {
            val task = tasks.optJSONObject(i) ?: continue
            val taskId = task.optStringOrEmpty("id")
            if (taskId.isEmpty()) continue
            val pending = task.optJSONObject("pending_decision") ?: continue
            parsePendingDecision(taskId, pending)?.let { found[it.decisionId] = it }
        }
        val chatId = chatTaskId.trim().takeUnless { it == "null" }.orEmpty()
        if (chatId.isNotEmpty() && found.values.none { it.taskId == chatId }) {
            getTaskPending(chatId)?.let { found[it.decisionId] = it }
        }
        found.values.toList()
    }

    /** 单独读取一个任务的待批准决策；没有则返回 null。 */
    suspend fun getTaskPending(taskId: String): PendingDecision? = withContext(Dispatchers.IO) {
        val root = request("GET", "/api/v1/tasks/$taskId", null)
        val data = root.optJSONObject("data") ?: root
        val pending = data.optJSONObject("pending_decision") ?: return@withContext null
        parsePendingDecision(taskId, pending)
    }

    /**
     * 选择某个决策选项。
     *
     * 允许：action=choose, option="允许"；拒绝：action=choose, option="拒绝"。
     * 不使用 action=reject（它表示拒绝全部选项，语义不同）。
     */
    suspend fun chooseDecision(
        taskId: String,
        decisionId: String,
        option: String,
        expectedRevision: Long? = null,
        clientActionId: String = "",
    ): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("decision_id", decisionId)
            .put("action", "choose")
            .put("option", option)
        expectedRevision?.let { body.put("expected_revision", it) }
        if (clientActionId.isNotBlank()) body.put("client_action_id", clientActionId)
        request("POST", "/api/v1/tasks/$taskId/decisions/choose", body)
        Unit
    }

    // ---------- 全局审批规则 ----------

    /**
     * 列出当前用户的全部审批规则（含已停用项）。
     *
     * 规则按云用户隔离，对名下所有 Bot 生效；空列表 = 默认零审批。
     */
    suspend fun listApprovalRules(): List<ApprovalRule> = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/approval-rules", null).dataArray()
        (0 until data.length()).mapNotNull { i ->
            data.optJSONObject(i)?.let(::approvalRuleFromJson)
        }
    }

    /** 新增一条用户规则；created_by_kind 由服务端固定为 user。 */
    suspend fun createApprovalRule(draft: ApprovalRuleDraft): ApprovalRule? =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("type", draft.type)
                .put("params", JSONObject().apply {
                    draft.params.forEach { (key, value) -> put(key, value) }
                })
                .put("enabled", true)
            if (draft.description.isNotBlank()) body.put("description", draft.description)
            parseRuleResponse(request("POST", "/api/v1/approval-rules", body))
        }

    /** 启停 / 修改一条规则（只提交传入的字段）。 */
    suspend fun updateApprovalRule(
        ruleId: String,
        enabled: Boolean? = null,
        type: String? = null,
        params: Map<String, Any>? = null,
        description: String? = null,
    ): ApprovalRule? = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (enabled != null) body.put("enabled", enabled)
        if (type != null) body.put("type", type)
        if (params != null) body.put("params", JSONObject().apply {
            params.forEach { (key, value) -> put(key, value) }
        })
        if (description != null) body.put("description", description)
        parseRuleResponse(request("PATCH", "/api/v1/approval-rules/$ruleId", body))
    }

    suspend fun deleteApprovalRule(ruleId: String): Unit = withContext(Dispatchers.IO) {
        request("DELETE", "/api/v1/approval-rules/$ruleId", null)
        Unit
    }

    private fun parseRuleResponse(root: JSONObject): ApprovalRule? =
        root.optJSONObject("data")?.let(::approvalRuleFromJson)

    // ---------- 记忆 / 定时任务 / 运行记录 ----------

    suspend fun listMemories(botId: String): List<RemoteMemory> = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/bots/$botId/memories", null).dataArray()
        (0 until data.length()).mapNotNull { i ->
            data.optJSONObject(i)?.let(::parseMemory)
        }
    }

    suspend fun addMemory(
        botId: String,
        content: String,
        kind: String = "fact",
        relevance: String = "direct",
    ): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("content", content)
            .put("kind", kind)
            .put("relevance", relevance)
        request("POST", "/api/v1/bots/$botId/memories", body)
        Unit
    }

    suspend fun deleteMemory(botId: String, memoryId: String): Unit =
        withContext(Dispatchers.IO) {
            request("DELETE", "/api/v1/bots/$botId/memories/$memoryId", null)
            Unit
        }

    suspend fun listRoutines(botId: String): List<RemoteRoutine> = withContext(Dispatchers.IO) {
        val data = request("GET", "/api/v1/bots/$botId/routines", null).dataArray()
        (0 until data.length()).mapNotNull { i ->
            data.optJSONObject(i)?.let(::parseRoutine)
        }
    }

    suspend fun addRoutine(
        botId: String,
        name: String,
        instruction: String? = null,
        schedule: String? = null,
        enabled: Boolean = true,
        notify: String = "origin",
    ): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("name", name)
            .put("enabled", enabled)
            // 与网页一致：总把结果通知策略发上去，缺省是发回原处。
            .put("notify", normalizeRoutineNotify(notify))
        if (!instruction.isNullOrBlank()) body.put("instruction", instruction)
        if (!schedule.isNullOrBlank()) body.put("schedule", schedule)
        request("POST", "/api/v1/bots/$botId/routines", body)
        Unit
    }

    /**
     * 更新定时任务，用 PATCH（后端目前没有等价的 POST 更新入口）。
     *
     * PATCH 默认走系统 HttpURLConnection（Android 接受 PATCH）；只有桌面 JVM
     * 的 setRequestMethod 抛出 ProtocolException 时才回退到 [RawHttpTransport]。
     */
    suspend fun updateRoutine(
        botId: String,
        routineId: String,
        enabled: Boolean? = null,
        schedule: String? = null,
        name: String? = null,
    ): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (enabled != null) body.put("enabled", enabled)
        if (!schedule.isNullOrBlank()) body.put("schedule", schedule)
        if (!name.isNullOrBlank()) body.put("name", name)
        request("PATCH", "/api/v1/bots/$botId/routines/$routineId", body)
        Unit
    }

    suspend fun deleteRoutine(botId: String, routineId: String): Unit =
        withContext(Dispatchers.IO) {
            request("DELETE", "/api/v1/bots/$botId/routines/$routineId", null)
            Unit
        }

    suspend fun listTasks(botId: String, limit: Int = 50): List<RemoteTask> =
        withContext(Dispatchers.IO) {
            val data = request("GET", "/api/v1/bots/$botId/tasks?limit=$limit", null).dataArray()
            (0 until data.length()).mapNotNull { i ->
                data.optJSONObject(i)?.let(::parseTask)
            }
        }

    private fun parseTurn(o: JSONObject) = RemoteTurn(
        id = o.optStringOrEmpty("id"),
        status = o.optStringOrEmpty("status"),
        error = o.optStringOrEmpty("error"),
        errorCode = o.optStringOrEmpty("error_code"),
        replyText = o.optJSONObject("reply_message")
            ?.optStringOrEmpty("content").orEmpty(),
        userText = o.optJSONObject("user_message")
            ?.optStringOrEmpty("content").orEmpty(),
        clientTurnId = o.optStringOrEmpty("client_turn_id"),
        userMessage = o.optJSONObject("user_message")?.let(::parseRemoteMessage),
        replyMessage = o.optJSONObject("reply_message")?.let(::parseRemoteMessage),
    )

    private fun turnFailureMessage(turn: RemoteTurn): String = when (turn.errorCode) {
        "budget_exhausted" -> "今日 token 预算已用完"
        "interrupted" -> "服务器重启，这一轮被中断，请重发"
        else -> turn.error.ifBlank { "模型返回异常" }
    }

    private fun backoffMillis(failures: Int): Long = minOf(1_000L * failures, 3_000L)

    /** 一条任务增量事件；seq 在同一任务内单调递增。 */
    data class TaskEvent(val seq: Int, val type: String, val data: JSONObject)

    /** 取回 afterSeq 之后的增量事件（对话回复的轮询源）。 */
    suspend fun pollEvents(taskId: String, afterSeq: Int): List<TaskEvent> =
        withContext(Dispatchers.IO) {
            val array = request("GET", "/api/v1/tasks/$taskId/events?after_seq=$afterSeq", null)
                .optJSONArray("data") ?: JSONArray()
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                TaskEvent(
                    seq = item.optInt("seq"),
                    type = item.optString("type"),
                    data = item.optJSONObject("data") ?: JSONObject(),
                )
            }
        }

    // ---------- 底层请求 ----------

    /**
     * 统一请求入口：云账号登录时使用账号 access token，并在收到 401 时
     * 单飞刷新、原样重试一次；仍失败则把原始 401 抛给调用方（同时登录态
     * 已由管理器的过期回调切回登录页）。设备令牌流程保持原样。
     */
    internal suspend fun request(
        method: String,
        path: String,
        body: JSONObject?,
        timeoutMs: Int = 60_000,
        rawBody: ByteArray? = null,
        contentType: String = "application/json; charset=utf-8",
    ): JSONObject {
        val cloudToken = if (useCloudAuth) cloud?.accessTokenForRequest() else null
        // 云账号登录态已经失效时不要把设备令牌发出去，直接让界面回登录页。
        if (useCloudAuth && cloudToken == null) {
            throw ApiException("登录已过期，请重新登录", 401, "cloud_expired")
        }
        return try {
            requestOnce(method, path, body, timeoutMs, cloudToken ?: token, rawBody, contentType)
        } catch (e: ApiException) {
            if (e.status == 401 && cloudToken != null && cloud != null) {
                val refreshed = cloud.refreshAfterUnauthorized(cloudToken)
                if (refreshed != null) {
                    requestOnce(method, path, body, timeoutMs, refreshed, rawBody, contentType)
                } else {
                    throw e
                }
            } else {
                throw e
            }
        }
    }

    private fun requestOnce(
        method: String,
        path: String,
        body: JSONObject?,
        timeoutMs: Int,
        bearer: String,
        rawBody: ByteArray? = null,
        contentType: String = "application/json; charset=utf-8",
    ): JSONObject {
        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        if (bearer.isNotBlank()) headers["Authorization"] = "Bearer $bearer"
        // 本地账号隔离：服务端用它区分连接器记录（将来接真实登录后改为令牌 subject）
        accountId?.takeIf { it.isNotBlank() }?.let { headers["X-Flux-Account"] = it }
        val payload = body?.toString()
        if (payload != null || rawBody != null) headers["Content-Type"] = contentType
        val request = HttpRequest(
            method = method,
            url = baseUrl + path,
            body = payload,
            bodyBytes = rawBody,
            headers = headers,
            timeoutMs = timeoutMs,
            connectTimeoutMs = 15_000,
        )
        // PATCH 优先走系统 HttpURLConnection；仅当 JVM 的 setRequestMethod 抛出
        // ProtocolException 时才回退到最小 socket 实现（Android 不会触发回退）。
        val transport: HttpTransport =
            if (method.equals("PATCH", ignoreCase = true)) patchTransport else systemTransport
        val response = transport.execute(request)
        val code = response.code
        val text = response.body
        if (text.isBlank() && code in 200..299) {
            return JSONObject().put("success", true)
        }
        val root = runCatching { JSONObject(text) }.getOrElse {
            throw ApiException("服务器返回异常（HTTP $code）", code)
        }
        val success = root.optBoolean("success", code in 200..299)
        if (code !in 200..299 || !success) {
            val msg = root.optStringOrEmpty("message").ifEmpty { "请求失败（HTTP $code）" }
            throw ApiException(msg, code, root.optStringOrEmpty("code"))
        }
        return root
    }

    internal fun parseConnector(o: JSONObject): RemoteConnector {
        val scopes = o.optJSONArray("scopes") ?: JSONArray()
        return RemoteConnector(
            id = o.optStringOrEmpty("id"),
            name = o.optStringOrEmpty("name"),
            description = o.optStringOrEmpty("description"),
            connected = o.optBoolean("connected"),
            account = o.optStringOrEmpty("account"),
            displayName = o.optStringOrEmpty("display_name"),
            avatarUrl = o.optStringOrEmpty("avatar_url"),
            scopes = (0 until scopes.length()).map { scopes.optString(it) },
            connectedAt = o.optStringOrEmpty("connected_at"),
            mode = o.optStringOrEmpty("mode"),
            host = o.optStringOrEmpty("host"),
        )
    }

    private fun parseBot(o: JSONObject) = RemoteBot(
        id = o.getString("id"),
        name = o.optStringOrEmpty("name"),
        shape = AvatarMap.toAppShape(o.optStringOrEmpty("avatar_shape")),
        palette = AvatarMap.toAppPalette(o.optStringOrEmpty("avatar_color")),
        description = o.optStringOrEmpty("description"),
        taskId = o.optStringOrEmpty("last_task_id").takeUnless { it == "null" }.orEmpty(),
        chatTaskId = o.optStringOrEmpty("chat_task_id").takeUnless { it == "null" }.orEmpty(),
        computer = o.optStringOrEmpty("computer"),
    )

    /** 后端列表接口通常把数组放在 data 里；也兼容 data 对象内再包一层。 */
    internal fun JSONObject.dataArray(): JSONArray {
        optJSONArray("data")?.let { return it }
        val obj = optJSONObject("data") ?: return JSONArray()
        return obj.optJSONArray("tasks")
            ?: obj.optJSONArray("items")
            ?: obj.optJSONArray("memories")
            ?: obj.optJSONArray("routines")
            ?: JSONArray()
    }

    private fun parsePendingDecision(taskId: String, o: JSONObject): PendingDecision? {
        val id = o.optStringOrEmpty("id")
        if (id.isEmpty()) return null
        val options = o.optJSONArray("options")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                when (val item = array.opt(index)) {
                    is JSONObject -> item.optStringOrEmpty("label")
                        .ifBlank { item.optStringOrEmpty("option") }
                        .takeIf { it.isNotBlank() }
                    is String -> item.takeIf { it.isNotBlank() }
                    else -> null
                }
            }
        }.orEmpty()
        return PendingDecision(
            taskId = taskId,
            decisionId = id,
            question = o.optStringOrEmpty("question").ifBlank { "需要你批准" },
            detail = o.optStringOrEmpty("context"),
            options = options,
            kind = o.optStringOrEmpty("kind"),
            meta = flattenPayload(o.optJSONObject("meta")),
        )
    }

    private fun parseMemory(o: JSONObject): RemoteMemory? {
        val id = o.optStringOrEmpty("id")
        val text = o.optStringOrEmpty("content").ifBlank { o.optStringOrEmpty("text") }
        if (id.isEmpty() || text.isEmpty()) return null
        return RemoteMemory(
            id = id,
            text = text,
            source = o.optStringOrEmpty("source").ifBlank { o.optStringOrEmpty("kind") },
            ts = displayTime(
                o.optStringOrEmpty("created_at").ifBlank { o.optStringOrEmpty("createdAt") },
            ),
        )
    }

    private fun parseRoutine(o: JSONObject): RemoteRoutine? {
        val id = o.optStringOrEmpty("id")
        if (id.isEmpty()) return null
        val schedule = o.optStringOrEmpty("schedule")
        return RemoteRoutine(
            id = id,
            title = o.optStringOrEmpty("name")
                .ifBlank { o.optStringOrEmpty("title") }
                .ifBlank { "定时任务" },
            time = schedule.ifBlank { o.optStringOrEmpty("next_run_at") },
            freq = schedule.ifBlank { "定时" },
            enabled = o.optBoolean("enabled", true),
            notify = normalizeRoutineNotify(o.optStringOrEmpty("notify")),
        )
    }

    private fun parseTask(o: JSONObject): RemoteTask? {
        val id = o.optStringOrEmpty("id")
        if (id.isEmpty()) return null
        val title = o.optStringOrEmpty("title")
            .ifBlank { o.optStringOrEmpty("instruction") }
            .ifBlank { o.optStringOrEmpty("prompt") }
            .ifBlank { o.optStringOrEmpty("description") }
        return RemoteTask(
            id = id,
            status = o.optStringOrEmpty("status"),
            title = title.ifBlank { "任务" },
            createdAt = displayTime(
                o.optStringOrEmpty("created_at").ifBlank { o.optStringOrEmpty("createdAt") },
            ),
            finishedAt = displayTime(
                o.optStringOrEmpty("finished_at").ifBlank {
                    o.optStringOrEmpty("ended_at").ifBlank {
                        o.optStringOrEmpty("finishedAt")
                    }
                },
            ),
            error = o.optStringOrEmpty("error"),
        )
    }

    internal fun displayTime(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.replace('T', ' ').removeSuffix("Z").take(16)
    }

    companion object {
        /** 未登录 / 未绑定账号时使用的全局令牌。 */
        private const val SYS_TOKEN_KEY = "sys.api_token"

        /**
         * 事件流的读超时：服务端会持续发 `: keep-alive`，正常不会触发。
         * 不设成无限是为了让彻底死掉的连接在退避重连前能自己醒过来。
         */
        private const val STREAM_READ_TIMEOUT_MS = 120_000

        const val DEFAULT_BASE_URL = "https://flux.qiuli55.top/bot"
    }
}

/**
 * App 的 10 形体 / 12 配色与后端的 14 形体 / 13 配色之间的双向换算。
 * 名字对不上的就近映射，保证后端校验通过且界面颜色接近。
 */
object AvatarMap {

    private val shapeToServer = mapOf(
        "circle" to "circle",
        "squircle" to "squircle",
        "triangle" to "triangle",
        "star" to "star",
        "cloud" to "cloud",
        "heart" to "blob",
        "flower" to "flower",
        "drop" to "drop",
        "hex" to "hexagon",
        "diamond" to "diamond",
    )

    private val shapeToApp = mapOf(
        "circle" to "circle",
        "squircle" to "squircle",
        "triangle" to "triangle",
        "diamond" to "diamond",
        "star" to "star",
        "flower" to "flower",
        "drop" to "drop",
        "cloud" to "cloud",
        "hexagon" to "hex",
        "blob" to "heart",
        "burst" to "star",
        "shield" to "squircle",
        "gear" to "hex",
        "egg" to "circle",
    )

    private val paletteToServer = mapOf(
        "mint" to "emerald",
        "teal" to "teal",
        "sky" to "sky",
        "lavender" to "violet",
        "plum" to "fuchsia",
        "rose" to "rose",
        "tangerine" to "orange",
        "butter" to "amber",
        "moss" to "lime",
        "sage" to "emerald",
        "clay" to "indigo",
        "slate" to "slate",
    )

    private val paletteToApp = mapOf(
        "emerald" to "mint",
        "teal" to "teal",
        "sky" to "sky",
        "cyan" to "sky",
        "violet" to "lavender",
        "fuchsia" to "plum",
        "rose" to "rose",
        "orange" to "tangerine",
        "amber" to "butter",
        "lime" to "moss",
        "indigo" to "clay",
        "slate" to "slate",
    )

    fun toServerShape(appKey: String): String = shapeToServer[appKey] ?: "circle"

    fun toAppShape(serverKey: String): String = shapeToApp[serverKey] ?: "circle"

    fun toServerPalette(appKey: String): String = paletteToServer[appKey] ?: "emerald"

    fun toAppPalette(serverKey: String): String = paletteToApp[serverKey] ?: "sage"
}
