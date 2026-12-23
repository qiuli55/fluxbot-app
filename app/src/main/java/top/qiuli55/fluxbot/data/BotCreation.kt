package top.qiuli55.fluxbot.data

import org.json.JSONObject
import java.util.UUID

data class BotCreateDraft(
    val name: String,
    val shape: String,
    val palette: String,
    val clientRequestId: String = UUID.randomUUID().toString(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name)
        .put("shape", shape)
        .put("palette", palette)
        .put("client_request_id", clientRequestId)

    companion object {
        fun from(value: JSONObject): BotCreateDraft? {
            val name = value.optString("name")
            val requestId = value.optString("client_request_id")
            if (name.isBlank() || requestId.isBlank()) return null
            return BotCreateDraft(name, value.optString("shape"), value.optString("palette"), requestId)
        }
    }
}

data class NodeFeatures(val features: Map<String, Boolean> = emptyMap())

interface BotCreationRemote {
    suspend fun features(): NodeFeatures
    suspend fun create(draft: BotCreateDraft): RemoteBot
    suspend fun list(): List<RemoteBot>
}

class ApiBotCreationRemote(private val api: Api) : BotCreationRemote {
    override suspend fun features(): NodeFeatures = api.nodeFeatures()

    override suspend fun create(draft: BotCreateDraft): RemoteBot =
        api.createBot(draft.name, draft.shape, draft.palette, draft.clientRequestId)

    override suspend fun list(): List<RemoteBot> = api.listBots()
}

class BotCreationCoordinator(
    private val secure: SecretStore,
    private val accountId: () -> String,
    private val remote: BotCreationRemote,
) {
    private fun key(): String = "acc.${accountId()}.bot-create.v1"

    fun draft(): BotCreateDraft? = secure.getJson(key())?.let(BotCreateDraft::from)

    fun save(draft: BotCreateDraft) {
        // 未拿到真实远端 ID 前保留原请求键；存储失败不能触发一次无保护的重复创建。
        check(secure.putJson(key(), draft.toJson())) { "无法安全保存创建草稿，请检查设备存储" }
    }

    fun clear() = secure.remove(key())

    fun isUncertain(error: Throwable): Boolean = when (error) {
        is ApiException -> error.status == 0 || error.status == 408 ||
            error.status == 429 || error.status >= 500
        else -> true
    }

    /** 旧节点只核对列表，不按名称猜测归属，也不盲目再次创建。 */
    suspend fun reconcile(): RemoteBot? {
        val pending = draft() ?: return null
        val supportsIdempotency = try {
            remote.features().features["bot_create_idempotency"] == true
        } catch (error: ApiException) {
            if (error.status !in listOf(404, 405, 501)) throw error
            false
        }
        if (supportsIdempotency) {
            val created = remote.create(pending)
            require(created.id.isNotBlank()) { "服务器未返回有效的 Bot" }
            clear()
            return created
        }
        remote.list()
        return null
    }
}
