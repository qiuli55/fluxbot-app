package top.qiuli55.fluxbot.data

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Store(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("fluxbot.v1", Context.MODE_PRIVATE)
    private val secure = SecureStore(appContext)
    private val cloudScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 账号服务器地址（默认 flux.qiuli55.top），与 Bot 后端地址互相独立。 */
    val cloudSettings = CloudSettings(appContext)

    /** Flux 账号云登录态：加密持久化、提前续期、401 单飞刷新。 */
    private val cloudClient = CloudClient(UrlConnectionHttpTransport()) { cloudSettings.baseUrl }

    val cloud = CloudAuthManager(
        client = cloudClient,
        tokenStore = SecureCloudTokenStore(secure),
        scope = cloudScope,
        logger = { message -> Log.d("FluxBot/Cloud", message) },
        onSessionExpired = { onCloudSessionExpired() },
    )

    val builtinModels = BuiltinModelRepository(cloud, cloudClient)
    private val chatDrafts = ChatDraftStore(secure)
    var builtinStatus by mutableStateOf(BuiltinStatusView())
        private set

    val api = Api(
        appContext,
        cloud,
        logger = { message -> Log.d("FluxBot/Api", message) },
    )

    /** GitHub / Google 登录：PKCE、pending verifier 加密落盘、回跳兑换。 */
    val oauth = CloudOAuthManager(
        auth = cloud,
        secure = secure,
        logger = { message -> Log.d("FluxBot/Cloud", message) },
    )

    var state by mutableStateOf(load() ?: emptyAppState())
        private set

    val botCreation = BotCreationCoordinator(
        secure = secure,
        accountId = { state.currentId },
        remote = ApiBotCreationRemote(api),
    )

    /** 登录页的 OAuth 进度；AuthScreen 观察它并展示中文提示。 */
    var oauthState by mutableStateOf<OAuthState>(OAuthState.Idle)
        private set

    /** 一次性提示（成功登录后的 toast）；由 FluxApp 消费。 */
    var oauthNotice by mutableStateOf<String?>(null)
        private set

    private var oauthTimeoutJob: Job? = null
    private var oauthGeneration = 0

    @Volatile
    private var oauthRedirectInFlight = false
    private var oauthLastHandledUri: String? = null

    init {
        api.accountId = state.currentId
        if (cloud.isLoggedIn) restoreCloudAccount()
    }

    private fun load(): AppState? = prefs.getString("data", null)?.let {
        runCatching { appStateFromJson(JSONObject(it)) }.getOrNull()
    }

    fun save() {
        prefs.edit().putString("data", state.toJson().toString()).apply()
    }

    private fun update(transform: (AppState) -> AppState) {
        state = transform(state)
        save()
    }

    fun reset() {
        state = emptyAppState()
        save()
    }

    // ---------- 账户 ----------

    /** Restore a previously authenticated local session without inventing business data. */
    fun login(accountId: String? = null) {
        update { it.copy(currentId = accountId ?: it.currentId, loggedIn = true) }
        api.accountId = state.currentId
        api.useCloudAuth = false
    }

    fun switchAccount(id: String) {
        builtinModels.clear()
        builtinStatus = BuiltinStatusView()
        update { it.copy(currentId = id, loggedIn = true) }
        api.accountId = id
        api.useCloudAuth = cloud.isLoggedIn && id == cloudAccountId()
    }

    fun addAccount(email: String, name: String): String {
        val acc = newLocalAccountState(email, name)
        update { it.copy(accounts = it.accounts + acc, currentId = acc.account.id, loggedIn = true) }
        api.accountId = state.currentId
        api.useCloudAuth = false
        return acc.account.id
    }

    fun deleteAccount(id: String) {
        builtinModels.clear()
        builtinStatus = BuiltinStatusView()
        // 该账号名下的访问令牌与全部保管库密文一并销毁
        secure.removePrefix("acc.$id.")
        if (id == cloudAccountId()) {
            cloud.clearLocalSession()
            api.useCloudAuth = false
        }
        update { s ->
            val left = s.accounts.filterNot { it.account.id == id }
            val accounts = if (left.isEmpty()) listOf(emptyLocalAccountState()) else left
            AppState(accounts, accounts.first().account.id, s.loggedIn)
        }
        api.accountId = state.currentId
    }

    // ---------- Flux 账号云 ----------

    /** 用 Flux 账号登录；成功后把本机账户切到该云用户。 */
    suspend fun loginCloud(identifier: String, password: String) {
        builtinModels.clear()
        builtinStatus = BuiltinStatusView()
        adoptCloudSession(cloud.login(identifier, password))
    }

    /** 注册后立即登录（服务端注册接口只发 Cookie，不返回令牌）。 */
    suspend fun registerCloud(
        email: String,
        password: String,
        username: String? = null,
        displayName: String? = null,
    ) {
        builtinModels.clear()
        builtinStatus = BuiltinStatusView()
        adoptCloudSession(cloud.register(email, password, username, displayName))
    }

    /**
     * 退出登录：先同步清掉本机加密令牌，再让管理器尽力通知服务端。
     * 服务端当前只支持 Cookie 退出，refresh token 会保留到自然过期。
     */
    fun logout() {
        val hadCloud = cloud.isLoggedIn
        botCreation.clear()
        builtinModels.clear()
        builtinStatus = BuiltinStatusView()
        cloud.clearLocalSession()
        api.useCloudAuth = false
        update { it.copy(loggedIn = false) }
        if (hadCloud) cloudScope.launch { cloud.logoutRemote() }
    }

    /** 应用启动后按需续期一次；失败由管理器的过期回调切回登录页。 */
    fun ensureCloudSession() {
        if (cloud.isLoggedIn) cloudScope.launch { cloud.ensureFresh() }
    }

    // ---------- GitHub / Google 登录 ----------

    /**
     * 登录页点第三方登录：生成 PKCE、把 verifier 写入加密存储，返回浏览器要打开的地址。
     * 返回 null 表示本地已经失败，错误已写进 [oauthState]。
     */
    fun startOAuth(provider: OAuthProvider): String? {
        oauthTimeoutJob?.cancel()
        val generation = ++oauthGeneration
        val url = try {
            oauth.start(provider, cloudSettings.baseUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("FluxBot/Cloud", "cloud oauth start failed provider=${provider.id}")
            oauthState = OAuthState.Failed(provider, OAuthMessages.INCOMPLETE)
            return null
        }
        oauthState = OAuthState.Starting(provider)
        oauthTimeoutJob = cloudScope.launch {
            delay(CloudOAuthManager.DEFAULT_PENDING_TTL_MS)
            withContext(Dispatchers.Main.immediate) {
                if (oauthGeneration == generation && oauthState is OAuthState.Starting) {
                    oauth.timeout()
                    oauthState = OAuthState.Failed(provider, OAuthMessages.INCOMPLETE)
                }
            }
        }
        return url
    }

    /** Custom Tabs 没能打开（没有浏览器提供者）；按登录未完成处理。 */
    fun onOAuthLaunchFailed(provider: OAuthProvider) {
        oauthTimeoutJob?.cancel()
        oauth.cancel()
        oauthState = OAuthState.Failed(provider, OAuthMessages.INCOMPLETE)
    }

    /**
     * 从浏览器返回页面时调用。如果还停在 Starting，说明用户没有走完回跳（多半点了返回），
     * 稍等一个回跳窗口后按「已取消登录」处理。成功回跳会先进入 Completing，不受影响。
     */
    fun onHostResumed() {
        refreshBuiltinStatus()
        val starting = oauthState as? OAuthState.Starting ?: return
        val generation = oauthGeneration
        cloudScope.launch {
            delay(OAUTH_RETURN_GRACE_MS)
            withContext(Dispatchers.Main.immediate) {
                if (oauthGeneration == generation && oauthState is OAuthState.Starting) {
                    oauthTimeoutJob?.cancel()
                    oauth.cancel()
                    oauthState = OAuthState.Failed(starting.provider, OAuthMessages.CANCELLED)
                }
            }
        }
    }

    /**
     * 处理 flux://auth?code=... 回跳：解析、兑换、写入既有会话存储，然后切到云账户。
     * 同一个 URI 只处理一次；失败时把中文原因写进 [oauthState]。
     */
    fun handleOAuthRedirect(rawUri: String?) {
        val uri = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return
        // 没有 pending 流程时只认 flux://auth；有 pending 时把非法回跳也交给
        // complete 处理，让用户看到明确的中文失败原因而不是静默无响应。
        if (!isOAuthCallbackUri(uri) && !oauth.hasPending()) return
        if (oauthRedirectInFlight || uri == oauthLastHandledUri) return
        oauthLastHandledUri = uri
        oauthRedirectInFlight = true
        oauthTimeoutJob?.cancel()
        val provider = oauth.pendingProvider()
        oauthState = OAuthState.Completing(provider)
        cloudScope.launch {
            try {
                val session = oauth.complete(uri)
                withContext(Dispatchers.Main.immediate) {
                    adoptCloudSession(session)
                    oauthState = OAuthState.Idle
                    oauthNotice = "已登录 · ${session.user.email.ifBlank { session.user.username }}"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main.immediate) {
                    oauthState = OAuthState.Failed(
                        provider,
                        e.message ?: OAuthMessages.INCOMPLETE,
                    )
                }
            } finally {
                oauthRedirectInFlight = false
            }
        }
    }

    /** AuthScreen 读过失败原因后清掉，避免每次重组都重复提示。 */
    fun consumeOAuthState() {
        if (oauthState is OAuthState.Failed) oauthState = OAuthState.Idle
    }

    /** 成功提示只展示一次。 */
    fun consumeOAuthNotice(): String? {
        val notice = oauthNotice
        if (notice != null) oauthNotice = null
        return notice
    }

    private fun adoptCloudSession(session: CloudSession) {
        val user = session.user
        val id = "cloud-${user.id}"
        val email = user.email.ifBlank { user.username }
        val name = user.name
        update { s ->
            val existing = s.accounts.any { it.account.id == id }
            val accounts = if (existing) {
                s.accounts.map { st ->
                    if (st.account.id != id) {
                        st
                    } else {
                        st.copy(
                            account = st.account.copy(
                                name = name,
                                email = email,
                                initials = user.initials,
                                plan = "Flux Cloud",
                            ),
                        )
                    }
                }
            } else {
                s.accounts + cloudAccountState(id, email, name, user.initials)
            }
            s.copy(accounts = accounts, currentId = id, loggedIn = true)
        }
        api.accountId = id
        api.useCloudAuth = true
        refreshBuiltinStatus()
    }

    /** 冷启动时恢复上次的云账号；本机账户数据沿用，身份字段以云端返回为准。 */
    private fun restoreCloudAccount() {
        val session = cloud.currentSession ?: return
        adoptCloudSession(session)
    }

    private fun cloudAccountId(): String =
        cloud.cachedUser()?.let { "cloud-${it.id}" }.orEmpty()

    private fun onCloudSessionExpired() {
        builtinModels.clear()
        builtinStatus = BuiltinStatusView()
        cloudScope.launch(Dispatchers.Main.immediate) {
            api.useCloudAuth = false
            if (state.loggedIn) update { it.copy(loggedIn = false) }
        }
    }

    private fun updateCur(transform: (AccountState) -> AccountState) {
        val id = state.currentId
        update { s -> s.copy(accounts = s.accounts.map { if (it.account.id == id) transform(it) else it }) }
    }

    fun current(): AccountState = state.current()
    val accountId: String get() = state.currentId

    fun refreshBuiltinStatus() {
        val ownerId = cloudAccountId()
        if (ownerId.isBlank() || state.currentId != ownerId) {
            builtinModels.clear()
            builtinStatus = BuiltinStatusView()
            return
        }
        builtinStatus = builtinModels.view(ownerId).copy(loading = true)
        cloudScope.launch {
            val view = builtinModels.refresh(ownerId)
            withContext(Dispatchers.Main.immediate) {
                if (cloudAccountId() == ownerId && state.currentId == ownerId) builtinStatus = view
            }
        }
    }

    fun loadChatDraft(botId: String): String = chatDrafts.load(state.currentId, botId)

    fun saveChatDraft(botId: String, text: String) {
        chatDrafts.save(state.currentId, botId, text)
    }

    fun clearChatDraft(botId: String) = chatDrafts.clear(state.currentId, botId)

    fun builtinSendBlock(bot: Bot): String? =
        builtinSendBlock(bot, cloudAccountId().takeIf { state.currentId == it }.orEmpty(), builtinStatus)

    fun createSendOutbox(
        botId: String,
        listener: SendOutboxListener,
    ): SendOutbox = SendOutbox(
        secure = secure,
        accountId = state.currentId,
        botId = botId,
        sender = TurnSender { entry ->
            api.startTurn(botId, entry.content, entry.clientTurnId, entry.attachmentIds)
        },
        listener = listener,
    )

    fun bot(id: String?): Bot? = current().bots.firstOrNull { it.id == id }

    private fun updateBot(botId: String, transform: (Bot) -> Bot) {
        updateCur { acc -> acc.copy(bots = acc.bots.map { if (it.id == botId) transform(it) else it }) }
    }

    // ---------- Bot ----------

    fun addMessage(
        botId: String,
        role: String,
        text: String,
        card: TaskCard? = null,
        sender: String? = null,
        kind: String = "",
        payload: Map<String, String> = emptyMap(),
        /** 指定 id 用于乐观消息 / 兜底回复，便于事件流到达时就地替换。 */
        id: String = "",
    ): Message {
        val m = Message(
            id.ifBlank { "m-${System.nanoTime()}" }, role, text, clock(), card, sender,
            kind = kind, payload = payload,
        )
        updateBot(botId) {
            val prefix = if (role == "bot" && sender != null) "$sender：" else ""
            it.copy(
                messages = it.messages + m,
                preview = prefix + text.replace("\n", " ").take(maxOf(8, 46 - prefix.length)),
                time = m.time,
                unread = if (role == "bot") "accent" else it.unread,
            )
        }
        return m
    }

    /**
     * 把事件流里的一条消息写进会话：同 id 就地更新。
     *
     * - 子任务卡按 subtask_id 归并（开始 / 运行 / 完成覆盖同一张卡）；
     * - 服务端回显的用户消息替换本机乐观插入的那条（同内容、id 以 local- 开头）；
     * - 保留本机写入的 `choice_*` 作答状态，事件里的 payload 不带这些字段。
     */
    fun upsertStreamMessage(botId: String, remote: RemoteMessage) {
        if (remote.id.isBlank()) return
        val incoming = remote.toAppMessage(clock())
        updateBot(botId) { bot ->
            val subtaskId = incoming.payload["subtask_id"].orEmpty()
            val isSubtask = incoming.kind == "subtask" && subtaskId.isNotEmpty()
            val messages = bot.messages.toMutableList()
            var index = messages.indexOfFirst { existing ->
                when {
                    isSubtask -> existing.kind == "subtask" &&
                        existing.payload["subtask_id"].orEmpty() == subtaskId
                    remote.role == "user" -> existing.id == incoming.id ||
                        (
                            existing.id.startsWith("local-") &&
                                existing.role == "user" &&
                                existing.displayText().trim() == incoming.displayText().trim()
                            )
                    else -> existing.id == incoming.id
                }
            }
            if (index >= 0) {
                val kept = messages[index].payload.filterKeys { it.startsWith("choice_") }
                messages[index] = incoming.copy(payload = kept + incoming.payload)
            } else {
                index = messages.size
                messages.add(incoming)
            }
            if (isSubtask) {
                // 同一子任务只保留一张卡：删掉除当前位置外的旧状态消息。
                val duplicates = messages.indices.filter { i ->
                    i != index && messages[i].kind == "subtask" &&
                        messages[i].payload["subtask_id"].orEmpty() == subtaskId
                }
                if (duplicates.isNotEmpty()) {
                    val removedBefore = duplicates.count { it < index }
                    duplicates.sortedDescending().forEach { messages.removeAt(it) }
                    index -= removedBefore
                }
            }
            val last = messages.lastOrNull()
            val isLast = last?.id == incoming.id
            bot.copy(
                messages = messages,
                preview = if (isLast) {
                    incoming.displayText().replace("\n", " ").take(46)
                } else {
                    bot.preview
                },
                time = if (isLast) incoming.time else bot.time,
                unread = if (incoming.role != "user") "accent" else bot.unread,
            )
        }
    }

    /**
     * 记录选择卡片的作答结果。状态写进消息 payload，随会话一起持久化，
     * 重新进入会话后仍能渲染成「已选 / 已跳过」，不会又变成可提交。
     */
    fun setChoiceState(
        botId: String,
        messageId: String,
        state: String,
        selection: List<String> = emptyList(),
        custom: String = "",
    ) = updateBot(botId) { bot ->
        bot.copy(
            messages = bot.messages.map { msg ->
                if (msg.id != messageId) {
                    msg
                } else {
                    msg.copy(
                        payload = msg.payload + mapOf(
                            "choice_state" to state,
                            "choice_selection" to selection.joinToString(","),
                            "choice_custom" to custom,
                        ),
                    )
                }
            },
        )
    }

    /**
     * 用户直接在输入框发消息时，把当前尚未作答的选择卡片标为跳过。
     * 只处理最后一条用户消息之后、尚未记录状态的 choice 消息。
     */
    fun skipPendingChoices(botId: String, exceptId: String = "") = updateBot(botId) { bot ->
        val lastUser = bot.messages.indexOfLast { it.role == "user" }
        var changed = false
        val messages = bot.messages.mapIndexed { index, msg ->
            val pending = index > lastUser &&
                msg.id != exceptId &&
                msg.component?.containsChoice() == true &&
                msg.payload["choice_state"].isNullOrEmpty()
            if (pending) {
                changed = true
                msg.copy(payload = msg.payload + ("choice_state" to "skipped"))
            } else {
                msg
            }
        }
        if (changed) bot.copy(messages = messages) else bot
    }

    // ---------- 远端 Bot ----------

    fun mergeRemoteBots(remote: List<RemoteBot>) {
        if (remote.isEmpty()) return
        updateCur { acc ->
            var bots = acc.bots
            remote.forEach { r ->
                val existing = bots.firstOrNull { it.id == r.id }
                bots = if (existing == null) {
                    bots + Bot(
                        id = r.id, name = r.name, seed = r.id,
                        shape = AvatarMap.toAppShape(r.shape),
                        palette = AvatarMap.toAppPalette(r.palette),
                        preview = r.description.ifEmpty { "远端 Bot 已就绪。" },
                        time = clock(), unread = null, working = false, hero = false,
                        computer = r.computer,
                        messages = emptyList(), memories = emptyList(), routines = emptyList(),
                        permissions = emptyMap(), autoMemory = true,
                        taskId = r.taskId.takeUnless { it == "null" }.orEmpty(),
                        chatTaskId = r.chatTaskId.takeUnless { it == "null" }.orEmpty(),
                        remote = true,
                    )
                } else {
                    bots.map {
                        if (it.id == r.id) it.copy(
                            name = r.name,
                            shape = AvatarMap.toAppShape(r.shape),
                            palette = AvatarMap.toAppPalette(r.palette),
                            preview = r.description.ifEmpty { it.preview },
                            taskId = listOf(it.taskId, r.taskId)
                                .firstOrNull { id -> id.isNotEmpty() && id != "null" }
                                .orEmpty(),
                            chatTaskId = r.chatTaskId.takeIf { id -> id.isNotEmpty() && id != "null" }
                                ?: it.chatTaskId,
                            remote = true,
                        ) else it
                    }
                }
            }
            acc.copy(bots = bots)
        }
    }

    fun setTaskId(botId: String, taskId: String) = updateBot(botId) { it.copy(taskId = taskId) }

    /** 远端 Bot：用后端列表替换本地记忆缓存；取消异常继续向上抛。 */
    suspend fun refreshBotMemories(botId: String) {
        val b = bot(botId) ?: return
        if (!b.remote) return
        val memories = api.listMemories(botId).map {
            Memory(it.id, it.text, it.source, it.ts)
        }
        updateBot(botId) { it.copy(memories = memories) }
    }

    /** 远端 Bot：用后端列表替换本地定时任务缓存；本地 Bot 不动。 */
    suspend fun refreshBotRoutines(botId: String) {
        val b = bot(botId) ?: return
        if (!b.remote) return
        val routines = api.listRoutines(botId).map {
            Routine(it.id, it.title, it.time, it.freq, it.enabled)
        }
        updateBot(botId) { it.copy(routines = routines) }
    }

    fun replaceMessages(botId: String, messages: List<Message>) = updateBot(botId) {
        val last = messages.lastOrNull()
        it.copy(
            messages = messages,
            preview = last?.text?.replace("\n", " ")?.take(46) ?: it.preview,
            time = last?.time ?: it.time,
        )
    }

    /** 历史请求返回时与当前状态原子归并，避免覆盖请求期间到达的实时消息。 */
    fun reconcileMessages(botId: String, fresh: List<Message>, currentIds: Set<String>? = null) = updateBot(botId) { bot ->
        val messages = reconcileHistory(fresh, bot.messages, currentIds)
        val last = messages.lastOrNull()
        bot.copy(
            messages = messages,
            preview = last?.text?.replace("\n", " ")?.take(46) ?: bot.preview,
        )
    }

    /** 群聊成员（保持建群时的顺序，忽略已删除或群聊 Bot）。 */
    fun groupMembers(bot: Bot): List<Bot> =
        bot.members.mapNotNull { id -> current().bots.firstOrNull { it.id == id && !it.group } }

    fun replaceMessage(botId: String, messageId: String, transform: (Message) -> Message) {
        updateBot(botId) { bot ->
            bot.copy(messages = bot.messages.map { if (it.id == messageId) transform(it) else it })
        }
    }

    fun markRead(botId: String) = updateBot(botId) { it.copy(unread = null) }

    fun deleteBot(botId: String) = updateCur { acc -> acc.copy(bots = acc.bots.filterNot { it.id == botId }) }

    fun renameBot(botId: String, name: String) = updateBot(botId) { it.copy(name = name) }

    fun setWorking(botId: String, working: Boolean) = updateBot(botId) { it.copy(working = working) }

    fun togglePermission(botId: String, key: String) = updateBot(botId) {
        it.copy(permissions = it.permissions + (key to !(it.permissions[key] ?: false)))
    }

    fun setAutoMemory(botId: String, on: Boolean) = updateBot(botId) { it.copy(autoMemory = on) }

    fun setComputer(botId: String, name: String) = updateBot(botId) { it.copy(computer = name) }

    /** 记住这个 Bot 的路由模型（空 model = 跟随平台默认）。 */
    fun setModel(
        botId: String,
        model: String,
        keyId: String = "",
        source: String = if (keyId.isBlank()) MODEL_SOURCE_DEFAULT else MODEL_SOURCE_KEY,
    ) = updateBot(botId) {
        it.copy(model = model, modelKeyId = keyId, modelSource = source)
    }

    fun removeMessage(botId: String, msgId: String) = updateBot(botId) {
        it.copy(messages = it.messages.filterNot { m -> m.id == msgId })
    }

    // ---------- 记忆 / 定时任务 ----------

    fun addMemory(botId: String, text: String, source: String = "manual") = updateBot(botId) {
        it.copy(memories = listOf(Memory("mem-${System.nanoTime()}", text, source, "刚刚")) + it.memories)
    }

    fun deleteMemory(botId: String, memId: String) = updateBot(botId) {
        it.copy(memories = it.memories.filterNot { m -> m.id == memId })
    }

    fun addRoutine(botId: String, title: String, time: String, freq: String) = updateBot(botId) {
        it.copy(routines = it.routines + Routine("rt-${System.nanoTime()}", title, time, freq, true))
    }

    fun toggleRoutine(botId: String, rtId: String) = updateBot(botId) {
        it.copy(routines = it.routines.map { r -> if (r.id == rtId) r.copy(enabled = !r.enabled) else r })
    }

    fun deleteRoutine(botId: String, rtId: String) = updateBot(botId) {
        it.copy(routines = it.routines.filterNot { r -> r.id == rtId })
    }

    // ---------- 保管库 / 应用 ----------

    /** 读取某条保管库记录的密文（密码 / 卡后四位等），只在需要时按需解密。 */
    fun vaultSecret(id: String): VaultSecrets? =
        secure.getJson("acc.${state.currentId}.vault.$id")?.let(VaultSecrets::from)

    /** 新增一条保管库记录；秘密字段加密落盘，明文不进 fluxbot.v1。 */
    fun addVault(cat: String, title: String, sub: String, secret: VaultSecrets? = null): String {
        val id = "v-${System.nanoTime()}"
        if (secret != null) secure.putJson("acc.${state.currentId}.vault.$id", secret.toJson())
        updateCur { it.copy(vault = listOf(VaultItem(id, cat, title, sub)) + it.vault) }
        return id
    }

    fun deleteVault(id: String) {
        secure.remove("acc.${state.currentId}.vault.$id")
        updateCur { acc -> acc.copy(vault = acc.vault.filterNot { it.id == id }) }
    }

    fun toggleApp(appId: String) = updateCur {
        val on = it.connected.contains(appId)
        it.copy(connected = if (on) it.connected - appId else it.connected + appId)
    }

    // ---------- 设置 ----------

    fun updateSettings(transform: (Settings) -> Settings) = updateCur { it.copy(settings = transform(it.settings)) }

    // ---------- 工具 ----------

    fun clock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    private companion object {
        /** 从浏览器回到 App 后，给 onNewIntent 留出的回跳窗口。 */
        const val OAUTH_RETURN_GRACE_MS = 500L
    }
}
