package top.qiuli55.fluxbot.data

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

const val MODEL_SOURCE_DEFAULT = ""
const val MODEL_SOURCE_KEY = "key"
const val MODEL_SOURCE_BUILTIN = "builtin"

enum class BuiltinProvisionState(val wireValue: String) {
    PENDING("pending"),
    RETRYING("retrying"),
    READY("ready"),
    ZERO_BALANCE("zero_balance"),
    RATE_LIMITED("rate_limited"),
    UNAVAILABLE("unavailable"),
    FAILED("failed"),
    BLOCKED("blocked"),
    DISABLED("disabled"),
}

data class BuiltinModel(val id: String, val displayName: String)

/** The proposed account-cloud contract never includes a New API key. */
data class BuiltinModelStatus(
    val state: BuiltinProvisionState,
    val reason: String,
    val balanceMinor: Long?,
    val currency: String,
    val observedAt: String?,
    val models: List<BuiltinModel>,
    val availableActions: List<String>,
    val actionLinks: Map<String, String>,
)

data class BuiltinStatusView(
    val ownerId: String = "",
    val loading: Boolean = false,
    val status: BuiltinModelStatus? = null,
    val error: String = "",
)

private data class CachedBuiltinStatus(val generation: Long, val view: BuiltinStatusView)

/** Memory only. Balances and capabilities are never restored as stale business data. */
class BuiltinStatusCache {
    private val lock = Any()
    private val values = mutableMapOf<String, CachedBuiltinStatus>()
    private var nextGeneration = 0L

    fun begin(ownerId: String): Long = synchronized(lock) {
        require(ownerId.isNotBlank()) { "Flux account is required" }
        val generation = ++nextGeneration
        val previous = values[ownerId]?.view
        values[ownerId] = CachedBuiltinStatus(
            generation,
            BuiltinStatusView(ownerId, loading = true, status = previous?.status),
        )
        generation
    }

    fun succeed(ownerId: String, generation: Long, status: BuiltinModelStatus) {
        update(ownerId, generation, BuiltinStatusView(ownerId, status = status))
    }

    fun fail(ownerId: String, generation: Long, message: String) {
        update(
            ownerId,
            generation,
            BuiltinStatusView(ownerId, error = message.ifBlank { "内置模型状态查询失败" }),
        )
    }

    fun cancel(ownerId: String, generation: Long) {
        val previous = view(ownerId).status
        update(ownerId, generation, BuiltinStatusView(ownerId, status = previous))
    }

    fun view(ownerId: String): BuiltinStatusView = synchronized(lock) {
        values[ownerId]?.view ?: BuiltinStatusView(ownerId = ownerId)
    }

    fun clear() = synchronized(lock) {
        values.clear()
        nextGeneration++
    }

    private fun update(ownerId: String, generation: Long, view: BuiltinStatusView) = synchronized(lock) {
        val current = values[ownerId] ?: return@synchronized
        if (current.generation == generation) {
            values[ownerId] = CachedBuiltinStatus(generation, view)
        }
    }
}

class BuiltinModelRepository(
    private val auth: CloudAuthManager,
    private val client: CloudClient,
    private val cache: BuiltinStatusCache = BuiltinStatusCache(),
) {
    fun view(ownerId: String): BuiltinStatusView = cache.view(ownerId)

    fun clear() = cache.clear()

    suspend fun refresh(ownerId: String): BuiltinStatusView {
        if (ownerId.isBlank() || fluxOwnerId(auth) != ownerId) {
            cache.clear()
            return BuiltinStatusView()
        }
        val generation = cache.begin(ownerId)
        return try {
            val status = auth.withAuthorizedToken(client::builtinModelsStatus)
            if (fluxOwnerId(auth) != ownerId) {
                cache.clear()
                BuiltinStatusView()
            } else {
                cache.succeed(ownerId, generation, status)
                cache.view(ownerId)
            }
        } catch (e: CancellationException) {
            cache.cancel(ownerId, generation)
            throw e
        } catch (e: Exception) {
            cache.fail(ownerId, generation, e.message ?: "内置模型状态查询失败")
            cache.view(ownerId)
        }
    }
}

fun fluxOwnerId(auth: CloudAuthManager): String =
    auth.cachedUser()?.id?.trim()?.takeIf { it.isNotEmpty() }?.let { "cloud-$it" }.orEmpty()

private fun builtinAction(name: String): String? = when (name) {
    "recharge", "top_up" -> "top_up"
    "refresh" -> "refresh"
    "usage_records" -> "usage_records"
    else -> null
}

/** Refresh always re-queries the signed-in account. Only declared links may open a browser. */
fun parseBuiltinModelStatus(root: JSONObject): BuiltinModelStatus {
    root.requireOnly(
        "state", "reason", "balance_minor", "currency", "observed_at",
        "models", "available_actions", "action_links",
    )
    val stateValue = root.requiredString("state")
    val state = BuiltinProvisionState.entries.firstOrNull { it.wireValue == stateValue }
        ?: throw ApiException("账号服务器返回了未知的内置模型状态")
    val reason = root.optionalString("reason")
    val observedAt = root.optionalString("observed_at").ifBlank { null }
    if (observedAt != null && runCatching { java.time.OffsetDateTime.parse(observedAt) }.isFailure) {
        throw ApiException("账号服务器返回了无效的状态时间")
    }
    val balanceMinor = if (root.has("balance_minor") && !root.isNull("balance_minor")) {
        val value = when (val raw = root.opt("balance_minor")) {
            is Int -> raw.toLong()
            is Long -> raw
            else -> null
        }
        value?.takeIf { it in 0L..9007199254740991L } ?: throw ApiException("账号服务器返回了无效的内置模型余额")
    } else {
        null
    }
    val currency = root.optionalString("currency").uppercase()
    if (balanceMinor != null && !currency.matches(Regex("[A-Z]{3}"))) {
        throw ApiException("账号服务器返回的内置模型余额不完整")
    }

    val modelArray = root.optJSONArray("models")
        ?: throw ApiException("账号服务器未返回内置模型目录")
    val models = modelArray.mapObjects { item ->
        item.requireOnly("id", "display_name")
        BuiltinModel(item.requiredString("id"), item.requiredString("display_name"))
    }
    if (models.map { it.id }.distinct().size != models.size) {
        throw ApiException("账号服务器返回了重复的内置模型")
    }

    val actionArray = root.optJSONArray("available_actions")
        ?: throw ApiException("账号服务器未返回内置模型操作")
    val actions = (0 until actionArray.length()).mapNotNull { index ->
        val value = actionArray.opt(index) as? String
            ?: throw ApiException("账号服务器返回了无效的内置模型操作")
        builtinAction(value.trim())
    }.distinct()
    val rawLinks = if (root.has("action_links")) {
        root.optJSONObject("action_links") ?: throw ApiException("操作链接格式错误")
    } else JSONObject()
    val links = mutableMapOf<String, String>()
    val rawKeys = rawLinks.keys().asSequence().toList().sortedByDescending { it == "top_up" || it == "refresh" }
    for (key in rawKeys) {
        val action = builtinAction(key) ?: continue
        if (action !in actions || links.containsKey(action)) continue
        val rawUrl = rawLinks.opt(key)
        if (rawUrl !is String) throw ApiException("账号服务器返回了无效的内置模型操作链接")
        val url = rawUrl.trim()
        if (!isSafeBuiltinActionUrl(url)) throw ApiException("账号服务器返回了无效的内置模型操作链接")
        links[action] = url
    }
    if ("usage_records" !in actions && "refresh" in actions) {
        links["usage_records"]?.let { links["refresh"] = it }
    }
    return BuiltinModelStatus(
        state = state,
        reason = reason,
        balanceMinor = balanceMinor,
        currency = currency,
        observedAt = observedAt,
        models = models,
        availableActions = actions,
        actionLinks = links,
    )
}

fun isSafeBuiltinActionUrl(raw: String): Boolean = runCatching {
    val uri = URI(raw.trim())
    val local = uri.host?.lowercase() in setOf("localhost", "127.0.0.1", "[::1]")
    val scheme = uri.scheme?.lowercase()
    (scheme == "https" || (local && scheme == "http")) &&
        !uri.host.isNullOrBlank() && uri.userInfo == null && (uri.port == -1 || uri.port in 1..65535)
}.getOrDefault(false)

fun formatBuiltinBalance(status: BuiltinModelStatus): String {
    val minor = status.balanceMinor ?: return "余额未提供"
    if (status.currency.isBlank()) return "$minor 最小货币单位"
    val whole = minor / 100
    val fraction = (minor % 100).toString().padStart(2, '0')
    return "$whole.$fraction ${status.currency}"
}

fun builtinStatusSummary(view: BuiltinStatusView): String = when {
    view.ownerId.isBlank() -> "登录 Flux 账号后使用"
    view.loading && view.status == null -> "正在查询开通状态与余额"
    view.error.isNotBlank() && view.status == null -> "状态查询失败，点进去重试"
    view.status == null -> "点进去查询开通状态"
    else -> when (view.status.state) {
        BuiltinProvisionState.PENDING -> "正在开通内置模型"
        BuiltinProvisionState.RETRYING -> "开通暂时失败，服务端将重试"
        BuiltinProvisionState.ZERO_BALANCE -> "当前账号额度不足"
        BuiltinProvisionState.RATE_LIMITED -> "当前账号请求受限"
        BuiltinProvisionState.UNAVAILABLE -> "内置模型暂时不可用"
        BuiltinProvisionState.FAILED -> "个人模型服务开通失败"
        BuiltinProvisionState.READY -> {
            if (view.status.balanceMinor == 0L) "额度不足 · ${formatBuiltinBalance(view.status)}"
            else "${formatBuiltinBalance(view.status)} · ${view.status.models.size} 个模型"
        }
        BuiltinProvisionState.BLOCKED -> "开通被阻塞，请查看原因"
        BuiltinProvisionState.DISABLED -> "内置模型已停用"
    }
}

/** A null result permits sending. Every unverified builtin path fails closed. */
fun builtinSendBlock(bot: Bot, ownerId: String, view: BuiltinStatusView): String? {
    if (bot.modelSource != MODEL_SOURCE_BUILTIN) return null
    if (ownerId.isBlank()) return "请先登录 Flux 账号，再发送这条消息"
    if (view.ownerId != ownerId || (view.status == null && !view.loading && view.error.isBlank())) {
        return "正在确认内置模型状态，请稍后重试"
    }
    if (view.loading && view.status == null) return "正在确认内置模型状态，请稍后重试"
    if (view.error.isNotBlank() && view.status == null) return "内置模型状态不可用：${view.error}"
    val status = view.status ?: return "内置模型状态不可用，请刷新后重试"
    if (status.state != BuiltinProvisionState.READY) {
        return when (status.state) {
            BuiltinProvisionState.PENDING -> "内置模型正在开通，请稍后再试"
            BuiltinProvisionState.RETRYING -> "内置模型开通正在重试，请稍后再试"
            BuiltinProvisionState.ZERO_BALANCE -> "内置模型额度不足，请先充值"
            BuiltinProvisionState.RATE_LIMITED -> "内置模型请求受限，请稍后再试"
            BuiltinProvisionState.UNAVAILABLE -> "内置模型暂时不可用，请稍后再试"
            BuiltinProvisionState.FAILED -> "内置模型开通失败，请稍后重试"
            BuiltinProvisionState.BLOCKED -> status.reason.ifBlank { "内置模型开通被阻塞，请在账户页查看" }
            BuiltinProvisionState.DISABLED -> "内置模型已停用，请重新选择模型"
            BuiltinProvisionState.READY -> null
        }
    }
    if (view.error.isNotBlank()) return "内置模型状态需要刷新：${view.error}"
    if (status.balanceMinor == null) return "内置模型余额暂不可用，请重新查询"
    if (status.balanceMinor <= 0L) return "内置模型额度不足，请先在账户页充值"
    if (status.models.isEmpty()) return "当前账号暂无可用内置模型"
    if (status.models.none { it.id == bot.model }) return "所选内置模型当前不可用，请重新选择"
    return "Flux Bot 的内置模型授权服务尚未完成联调，请暂时使用个人密钥库或默认模型"
}

class ChatDraftStore(private val secure: SecretStore) {
    fun load(accountId: String, botId: String): String {
        val key = key(accountId, botId)
        val value = secure.getJson(key) ?: return ""
        return runCatching { value.getString("text") }.getOrElse {
            secure.remove(key)
            ""
        }
    }

    fun save(accountId: String, botId: String, text: String): Boolean {
        val key = key(accountId, botId)
        if (text.isEmpty()) {
            secure.remove(key)
            return true
        }
        return secure.putJson(key, JSONObject().put("text", text))
    }

    fun clear(accountId: String, botId: String) = secure.remove(key(accountId, botId))

    private fun key(accountId: String, botId: String): String {
        require(accountId.isNotBlank() && botId.isNotBlank()) { "Draft owner is required" }
        return "acc.${accountId}.chat-draft.v1.${botId}"
    }
}

private fun JSONObject.requireOnly(vararg allowed: String) {
    val unknown = keys().asSequence().filterNot { it in allowed }.toList()
    if (unknown.isNotEmpty()) throw ApiException("账号服务器返回了未识别的内置模型字段")
}

private fun JSONObject.requiredString(name: String): String =
    optString(name).trim().takeIf { it.isNotEmpty() }
        ?: throw ApiException("账号服务器返回的内置模型信息不完整")

private fun JSONObject.optionalString(name: String): String =
    if (isNull(name)) "" else optString(name).trim()

private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
    (0 until length()).map { index ->
        val item = optJSONObject(index) ?: throw ApiException("账号服务器返回了无效的内置模型目录")
        transform(item)
    }
