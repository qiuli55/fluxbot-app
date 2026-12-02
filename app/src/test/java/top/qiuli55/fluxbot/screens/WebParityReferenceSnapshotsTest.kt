package top.qiuli55.fluxbot.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test
import top.qiuli55.fluxbot.R
import top.qiuli55.fluxbot.data.Api
import top.qiuli55.fluxbot.data.AppState
import top.qiuli55.fluxbot.data.ApprovalRule
import top.qiuli55.fluxbot.data.ApprovalRuleType
import top.qiuli55.fluxbot.data.Bot
import top.qiuli55.fluxbot.data.ChoiceOption
import top.qiuli55.fluxbot.data.ComponentNode
import top.qiuli55.fluxbot.data.DemoData
import top.qiuli55.fluxbot.data.KeyValueStore
import top.qiuli55.fluxbot.data.Message
import top.qiuli55.fluxbot.data.PendingDecision
import top.qiuli55.fluxbot.data.RemoteRoutineDetail
import top.qiuli55.fluxbot.data.RemoteSubtask
import top.qiuli55.fluxbot.data.Store
import top.qiuli55.fluxbot.nav.AppUi
import top.qiuli55.fluxbot.nav.LocalStore
import top.qiuli55.fluxbot.nav.LocalUi
import top.qiuli55.fluxbot.nav.Route
import top.qiuli55.fluxbot.nav.Sheet
import top.qiuli55.fluxbot.nav.SheetHost
import top.qiuli55.fluxbot.ui.FIcon
import top.qiuli55.fluxbot.ui.Flux
import top.qiuli55.fluxbot.ui.FluxTheme
import top.qiuli55.fluxbot.ui.IconBtn
import top.qiuli55.fluxbot.ui.SegTabs

/**
 * Web 端复刻用的整页参考截图。
 *
 * 画布固定为 390 × 844 dp（1170 × 2532 px @ 480 dpi），与 iPhone 13/14 的
 * 视觉尺寸一致；全部使用本地演示数据，不访问网络（API 地址指向本机
 * 127.0.0.1:1，请求会立刻失败，页面保留空/加载状态）。
 *
 * 真机默认主题只有深色一套（FluxTheme 没有 light color scheme），
 * 因此没有 light 变体截图。
 */
class WebParityReferenceSnapshotsTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = 1170,
            screenHeight = 2532,
            xdpi = 480,
            ydpi = 480,
            orientation = ScreenOrientation.PORTRAIT,
            density = Density.XXHIGH,
            nightMode = NightMode.NIGHT,
            softButtons = false,
            locale = "zh-rCN",
        ),
        theme = "android:Theme.Material.NoActionBar.Fullscreen",
        useDeviceResolution = true,
    )

    private val chinese = FontFamily(Font(R.font.noto_sans_sc))

    private val demoBot: Bot = DemoData.mainAccount().bots.first { it.hero }

    private fun shot(name: String, content: @Composable () -> Unit) {
        paparazzi.snapshot(name = name) {
            FluxTheme {
                val base = LocalTextStyle.current
                CompositionLocalProvider(LocalTextStyle provides base.copy(fontFamily = chinese)) {
                    Box(Modifier.fillMaxSize().background(Flux.bg)) { content() }
                }
            }
        }
    }

    /* ------------------------------------------------------------ 脚手架 */

    /**
     * 真实 App 的 Store 依赖 SharedPreferences；Paparazzi 的 layoutlib 里
     * SharedPreferences.Editor 是空实现（clear() 直接返回 null），因此把
     * [Api] 内部的 KeyValueStore 换成内存实现，并把后端地址指向关闭的
     * 本机端口：页面渲染照常，后台请求只会立刻失败，不会访问公网。
     */
    @Composable
    private fun demoStore(): Store {
        val context = LocalContext.current
        return remember {
            Store(context).apply {
                makeOffline()
                // Store.save() 会写 SharedPreferences，而 layoutlib 的 Editor
                // 是空实现；这里直接替换 Compose state，跳过落盘。
                val delegate = Store::class.java
                    .getDeclaredField("state\$delegate")
                    .apply { isAccessible = true }
                    .get(this) as MutableState<AppState>
                delegate.value = DemoData.seed().copy(loggedIn = true)
            }
        }
    }

    private class MemoryKeyValueStore : KeyValueStore {
        private val values = LinkedHashMap<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
        override fun remove(key: String) {
            values.remove(key)
        }
    }

    private fun Store.makeOffline() {
        val field = Api::class.java.getDeclaredField("prefs")
        field.isAccessible = true
        field.set(api, MemoryKeyValueStore())
        api.baseUrl = "http://127.0.0.1:1"
    }

    @Composable
    private fun screen(
        route: Route,
        sheet: Sheet? = null,
        content: @Composable () -> Unit,
    ) {
        val store = demoStore()
        val ui = remember(store) {
            AppUi(store).apply {
                reset(route)
                this.sheet = sheet
            }
        }
        CompositionLocalProvider(LocalStore provides store, LocalUi provides ui) {
            content()
        }
    }

    /* ------------------------------------------------------------ p01 登录 */

    @Test
    fun p01Login() = shot("p01-login") {
        AuthContent(
            state = AuthFormState(),
            oauth = AuthOAuthView(),
            serverLabel = "flux.qiuli55.top",
            onModeChange = {},
            onIdentifierChange = {},
            onEmailChange = {},
            onUsernameChange = {},
            onDisplayNameChange = {},
            onPasswordChange = {},
            onTogglePassword = {},
            onSubmit = {},
            onOAuth = {},
            onServer = {},
        )
    }

    /* ------------------------------------------------------------ p02 首页 */

    @Test
    fun p02Home() = shot("p02-home") {
        screen(Route.Home) { HomeScreen() }
    }

    /* ------------------------------------------------------------ p04 对话 */

    private fun demoBotMessages(): List<Message> = listOf(
        Message(
            id = "p4-1",
            role = "bot",
            text = "早上好。昨晚的构建全部通过，3 个失败用例重跑后也绿了。今天先做哪一件？",
            time = "09:12",
        ),
        Message(
            id = "p4-2",
            role = "user",
            text = "先把未读消息汇总一下，20:00 提醒我复盘。",
            time = "09:14",
        ),
        Message(
            id = "p4-3",
            role = "bot",
            text = "",
            time = "09:14",
            component = ComponentNode.Text(
                text = "收到。**汇总已经开始**，完成后直接发你；复盘我会提前 10 分钟提醒。\n\n" +
                    "另外我注意到 `build.log` 里还有一条 warning，*不影响今天上线*，需要我一并处理吗？",
                markdown = true,
            ),
            kind = "component",
            fallbackText = "收到。汇总已经开始，完成后直接发你。",
        ),
        Message(
            id = "p4-4",
            role = "user",
            text = "先别管 warning，把汇总发我就行。",
            time = "09:16",
        ),
    )

    @Test
    fun p04Chat() = shot("p04-chat") {
        ChatSnapshot(
            bot = demoBot,
            messages = demoBotMessages(),
            input = "",
            fontFamily = chinese,
        )
    }

    /* ------------------------------------------- p05 对话 · 组件 / 审批 */

    private fun stackImage(alt: String, index: Int) = ComponentNode.Image(
        deliveryId = "p5-delivery-$index",
        alt = alt,
        mime = "image/png",
        width = 1200,
        height = 1500,
        index = index,
    )

    @Test
    fun p05ChatComponents() = shot("p05-chat-components") {
        ChatSnapshot(
            bot = demoBot,
            messages = listOf(
                Message(
                    id = "p5-2",
                    role = "bot",
                    text = "",
                    time = "10:03",
                    component = ComponentNode.Card(
                        title = "需要你决定",
                        children = listOf(
                            ComponentNode.Text(
                                text = "你更倾向哪一版？第三版最稳，第五版信息密度最低。",
                                markdown = false,
                            ),
                            ComponentNode.Choice(
                                name = "design",
                                options = listOf(
                                    ChoiceOption("v3", "第三版 · 深色首页"),
                                    ChoiceOption("v5", "第五版 · 大图聚焦"),
                                ),
                            ),
                        ),
                    ),
                    kind = "decision",
                    fallbackText = "你更倾向哪一版？",
                ),
                Message(
                    id = "p5-3",
                    role = "bot",
                    text = "",
                    time = "10:04",
                    component = ComponentNode.Card(
                        children = listOf(
                            stackImage("第三版 · 深色首页", 0),
                            stackImage("第四版 · 浅色卡片", 1),
                            stackImage("第五版 · 大图聚焦", 2),
                        ),
                    ),
                    kind = "component",
                    fallbackText = "首页改版的三版设计稿。",
                ),
            ),
            pending = PendingDecision(
                taskId = "t-1",
                decisionId = "dec-1",
                question = "发送到飞书",
                detail = "准备发送到 产品评审群\n首页改版第三版已经定稿，明天 10:00 评审。",
                options = listOf("允许", "拒绝"),
                kind = "outbound_approval",
                meta = mapOf("channel" to "feishu", "chat_id" to "产品评审群"),
            ),
            fontFamily = chinese,
        )
    }

    /* ------------------------------------------------------------ p06 设置 */

    @Test
    fun p06Settings() = shot("p06-settings") {
        screen(Route.Settings) { SettingsScreen() }
    }

    /* -------------------------------------------------------- p07 权限审批 */

    private val sampleRules = listOf(
        ApprovalRule(
            id = "r-payment",
            type = ApprovalRuleType.PAYMENT,
            params = mapOf("amount" to "500", "currency" to "CNY"),
            description = "支付超过 500 元需要审批",
            enabled = true,
            createdByKind = "user",
        ),
        ApprovalRule(
            id = "r-command",
            type = ApprovalRuleType.COMMAND,
            params = mapOf("pattern" to "rm", "style" to "glob"),
            description = "执行 rm 开头的命令需要审批",
            enabled = true,
            createdByKind = "user",
        ),
        ApprovalRule(
            id = "r-task",
            type = ApprovalRuleType.TASK,
            params = mapOf("task_kind" to "行程规划"),
            description = "「行程规划」任务需要审批",
            enabled = true,
            createdByKind = "bot",
            createdByBotId = "bot-trip",
            createdByBotName = "行程助手",
        ),
        ApprovalRule(
            id = "r-outbound",
            type = ApprovalRuleType.OUTBOUND,
            params = mapOf("channel" to "feishu"),
            description = "通过飞书发送消息需要审批",
            enabled = false,
            createdByKind = "user",
        ),
    )

    @Test
    fun p07ApprovalRules() = shot("p07-approval-rules") {
        ApprovalRulesPage(
            rules = sampleRules,
            botNameFor = { id -> if (id == "bot-trip") "行程助手" else null },
            onBack = {},
        )
    }

    /* ------------------------------------------------------ p08 Bot 记忆页 */

    @Test
    fun p08Memory() = shot("p08-memory") {
        screen(Route.BotDetail("b-main", tab = 0)) {
            BotScreen("b-main", initialTab = 0)
        }
    }

    /* ------------------------------------------------- p09 例程 / p10 子任务 */

    private val tabs = listOf("记忆", "例程", "子任务", "设置")

    /**
     * BotScreen 的页头在 App 里是私有实现；快照脚手架直接复用同样的
     * 组件（IconBtn / BotAvatar / SegTabs）拼出完全一致的顶部，再放入
     * 真实的内容 composable。
     */
    @Composable
    private fun botTabScaffold(
        bot: Bot,
        tab: Int,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Column(Modifier.fillMaxSize().background(Flux.bg)) {
            Row(
                Modifier.fillMaxWidth().height(58.dp).padding(start = 6.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBtn(FIcon.Back) {}
                Spacer(Modifier.width(2.dp))
                BotAvatar(bot, 34.dp, animated = true)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        bot.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight(560),
                        color = Flux.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        bot.computer.ifBlank { "A 机" },
                        fontSize = 11.sp,
                        color = Flux.text3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconBtn(FIcon.Monitor) {}
                IconBtn(FIcon.More) {}
            }
            SegTabs(
                tabs, tab, {},
                Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
            )
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                content = content,
            )
        }
    }

    private val sampleRoutines = listOf(
        RemoteRoutineDetail(
            id = "rt-1",
            botId = "b-main",
            name = "每天晨报",
            instruction = "汇总昨天的重要消息",
            schedule = "0 8 * * *",
            enabled = true,
            eventTriggers = listOf("email.received"),
            nextRunAt = "2026-11-17 08:00",
            lastRunAt = "2026-11-16 08:00",
            createdAt = "2026-11-10 08:00",
        ),
        RemoteRoutineDetail(
            id = "rt-2",
            botId = "b-main",
            name = "GitHub 发布提醒",
            instruction = "有新 release 时通知我",
            schedule = "",
            enabled = false,
            eventTriggers = listOf("github.release"),
            nextRunAt = "",
            lastRunAt = "",
            createdAt = "2026-11-12 12:00",
        ),
        RemoteRoutineDetail(
            id = "rt-3",
            botId = "b-main",
            name = "周五复盘",
            instruction = "整理本周完成与风险",
            schedule = "0 18 * * 5",
            enabled = true,
            eventTriggers = emptyList(),
            nextRunAt = "2026-11-20 18:00",
            lastRunAt = "2026-11-13 18:00",
            createdAt = "2026-10-30 18:00",
        ),
    )

    @Test
    fun p09Routines() = shot("p09-routines") {
        botTabScaffold(demoBot, tab = 1) {
            RoutinePaneContent(
                routines = sampleRoutines,
                loading = false,
                error = "",
                remote = true,
                onRetry = {},
                onToggle = {},
                onOpen = {},
                onAdd = {},
            )
        }
    }

    private val sampleSubtasks = listOf(
        RemoteSubtask(
            id = "st-1",
            title = "整理 30 份访谈记录",
            instruction = "按主题聚类并输出摘要",
            status = "running",
            createdAt = "2026-11-16 09:00",
            finishedAt = "",
            error = "",
            result = "",
        ),
        RemoteSubtask(
            id = "st-2",
            title = "导出上月账单",
            instruction = "导出 CSV",
            status = "completed",
            createdAt = "2026-11-15 10:00",
            finishedAt = "2026-11-15 10:04",
            error = "",
            result = "已生成 1 个文件",
        ),
        RemoteSubtask(
            id = "st-3",
            title = "抓取竞品价格",
            instruction = "每天 09:00 抓一次",
            status = "failed",
            createdAt = "2026-11-14 09:00",
            finishedAt = "2026-11-14 09:02",
            error = "目标站点返回 403",
            result = "",
        ),
    )

    @Test
    fun p10Runs() = shot("p10-runs") {
        botTabScaffold(demoBot, tab = 2) {
            SubtaskPaneContent(
                subtasks = sampleSubtasks,
                loading = false,
                error = "",
                remote = true,
                onRetry = {},
                onStop = {},
                onOpenChat = {},
                onAdd = {},
            )
        }
    }

    /* ------------------------------------------------------------ p11 资料库 */

    @Test
    fun p11Library() = shot("p11-library") {
        screen(Route.Library("b-main")) { LibraryScreen("b-main") }
    }

    /* ------------------------------------------------------------ p12 账户 */

    @Test
    fun p12Account() = shot("p12-account") {
        screen(Route.Account) { AccountScreen() }
    }

    /* ------------------------------------------------- p13 Bot 切换底部面板 */

    @Test
    fun p13BotSheet() = shot("p13-bot-sheet") {
        screen(Route.Home, sheet = Sheet.Grid) {
            Box(Modifier.fillMaxSize()) {
                HomeScreen()
                SheetHost()
            }
        }
    }
}
