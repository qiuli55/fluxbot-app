package top.qiuli55.fluxbot.screens

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test
import top.qiuli55.fluxbot.R
import top.qiuli55.fluxbot.data.Bot
import top.qiuli55.fluxbot.data.DemoData
import top.qiuli55.fluxbot.data.Message
import top.qiuli55.fluxbot.data.PendingDecision

/**
 * 用 Paparazzi 在 JVM 上把聊天页现有组件逐个拍成完整手机页面。
 *
 * 只调用 ChatSnapshot（内部复用真实 ChatHead / MessageRow / TypingRow /
 * GroupWorkingRow / ApprovalCard / chips / 输入栏），不启动 Store、不轮询网络。
 */
class ChatComponentSnapshotsTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = 824,
            screenHeight = 1830,
            xdpi = 320,
            ydpi = 320,
            orientation = ScreenOrientation.PORTRAIT,
            density = Density.XHIGH,
            nightMode = NightMode.NIGHT,
            softButtons = false,
            locale = "zh-rCN",
        ),
        theme = "android:Theme.Material.NoActionBar.Fullscreen",
        useDeviceResolution = true,
    )

    private val chinese = FontFamily(Font(R.font.noto_sans_sc))

    private fun bot(
        id: String,
        name: String,
        shape: String = "cloud",
        palette: String = "mint",
        computer: String = "A 机 · Linux 服务器",
        group: Boolean = false,
        members: List<String> = emptyList(),
    ) = Bot(
        id = id,
        name = name,
        seed = id,
        shape = shape,
        palette = palette,
        preview = "",
        time = "在线",
        unread = null,
        working = false,
        hero = false,
        computer = computer,
        messages = emptyList(),
        memories = emptyList(),
        routines = emptyList(),
        permissions = emptyMap(),
        autoMemory = true,
        group = group,
        members = members,
    )

    private fun msg(
        id: String,
        role: String,
        time: String,
        text: String,
        sender: String? = null,
    ) = Message(id = id, role = role, text = text, time = time, sender = sender)

    private val flux = bot("b-main", "Flux Bot")
    private val xhs = bot("b-xhs", "小红书", shape = "heart", palette = "rose", computer = "这台手机")

    private val manman = bot("m-man", "小满", shape = "flower", palette = "tangerine")
    private val azhe = bot("m-zhe", "阿哲", shape = "triangle", palette = "butter")
    private val linzhi = bot("m-lin", "林知", shape = "drop", palette = "sky")
    private val members = listOf(manman, azhe, linzhi)
    private val group = bot(
        id = "g-content",
        name = "内容小组",
        palette = "sage",
        group = true,
        members = members.map { it.id },
    )

    private fun snapshot(
        name: String,
        bot: Bot,
        messages: List<Message>,
        pending: PendingDecision? = null,
        waiting: Boolean = false,
        typing: Boolean = false,
        workingBots: List<Bot> = emptyList(),
        groupMembers: List<Bot> = emptyList(),
    ) {
        paparazzi.snapshot(name = name) {
            ChatSnapshot(
                bot = bot,
                messages = messages,
                pending = pending,
                waiting = waiting,
                typing = typing,
                workingBots = workingBots,
                groupMembers = groupMembers,
                fontFamily = chinese,
            )
        }
    }

    @Test
    fun userText() = snapshot(
        name = "01-user-text",
        bot = flux,
        messages = listOf(
            msg("u1-a", "bot", "09:08", "早，今天的未读消息我都过了一遍。"),
            msg("u1-b", "user", "09:10", "先说说最急的那条。"),
        ),
    )

    @Test
    fun botText() = snapshot(
        name = "02-bot-text",
        bot = flux,
        messages = listOf(
            msg("u2-a", "user", "09:11", "今天的构建怎么样？"),
            msg("u2-b", "bot", "09:12", "全部通过。三个失败用例重跑后也绿了，总耗时比昨天少了 40 秒。"),
        ),
    )

    @Test
    fun conversation() {
        val demo = DemoData.mainAccount().bots.first { it.id == "b-main" }
        snapshot(
            name = "03-conversation",
            bot = demo,
            messages = demo.messages,
        )
    }

    @Test
    fun approvalHighRisk() = snapshot(
        name = "04-approval-high-risk",
        bot = flux,
        messages = listOf(
            msg("u4-a", "user", "10:02", "改完配置了，把线上服务重启一下。"),
            msg("u4-b", "bot", "10:03", "这个命令风险较高，我先把要执行的内容列出来，等你确认。"),
        ),
        pending = PendingDecision(
            taskId = "t-401",
            decisionId = "d-401",
            question = "高风险命令 · 需要你确认",
            detail = "准备执行 sudo systemctl restart nginx，会短暂中断所有连接。",
            options = listOf("允许", "拒绝"),
            kind = "APPROVAL_KIND_HIGH_RISK",
        ),
    )

    @Test
    fun approvalProtected() = snapshot(
        name = "05-approval-protected",
        bot = flux,
        messages = listOf(
            msg("u5-a", "user", "10:20", "帮我把生产环境的日志拉下来看看。"),
            msg("u5-b", "bot", "10:21", "这一步需要读取受保护的凭据，请先确认。"),
        ),
        pending = PendingDecision(
            taskId = "t-501",
            decisionId = "d-501",
            question = "受保护操作 · 需要你确认",
            detail = "准备读取 ~/.ssh/id_ed25519 并连接生产服务器，授权仅本次任务有效。",
            options = listOf("允许", "拒绝"),
            kind = "APPROVAL_KIND_PROTECTED",
        ),
    )

    @Test
    fun approvalTool() = snapshot(
        name = "06-approval-tool",
        bot = flux,
        messages = listOf(
            msg("u6-a", "user", "10:34", "清理一下下载目录里的临时文件。"),
            msg("u6-b", "bot", "10:35", "我准备调用 Bash 列出并删除临时文件，先向你申请权限。"),
        ),
        pending = PendingDecision(
            taskId = "t-601",
            decisionId = "d-601",
            question = "Claude 请求使用 Bash · 需要你确认",
            detail = "准备执行 ls -lh ~/Downloads/tmp，确认后再删除其中的临时文件。",
            options = listOf("允许", "拒绝"),
            kind = "permission_tools",
        ),
    )

    @Test
    fun approvalOutboundText() = snapshot(
        name = "07-approval-outbound-text",
        bot = flux,
        messages = listOf(
            msg("u7-a", "user", "11:02", "把那条回复发到飞书的产品日报群。"),
            msg("u7-b", "bot", "11:03", "回复草稿写好了，发送前需要你确认。"),
        ),
        pending = PendingDecision(
            taskId = "t-701",
            decisionId = "d-701",
            question = "飞书回复等待你确认",
            detail = "准备发送到飞书会话「产品日报群」：\n好的，价格区间 3200–3600 元，快门数 1.2 万，成色 95 新，支持当面验机。",
            options = listOf("允许", "拒绝"),
            kind = "feishu_outbound",
        ),
    )

    @Test
    fun approvalOutboundMedia() = snapshot(
        name = "08-approval-outbound-media",
        bot = flux,
        messages = listOf(
            msg("u8-a", "user", "11:20", "把笔记配图和报价单一起发到飞书群。"),
            msg("u8-b", "bot", "11:21", "附件已经整理好，确认后我就发出去。"),
        ),
        pending = PendingDecision(
            taskId = "t-801",
            decisionId = "d-801",
            question = "飞书消息等待你确认",
            detail = "准备发送到飞书会话「产品日报群」，附件：\n" +
                "- 笔记配图.jpg · 图片 · 1.2 MB\n" +
                "- 报价单.pdf · 文件 · 240 KB",
            options = listOf("允许", "拒绝"),
            kind = "feishu_outbound",
        ),
    )

    @Test
    fun approvalWaiting() = snapshot(
        name = "09-approval-waiting",
        bot = flux,
        messages = listOf(
            msg("u9-a", "user", "11:40", "重启一下 nginx，刚才改了配置。"),
            msg("u9-b", "bot", "11:41", "命令已经准备好，正在等你批准。"),
        ),
        pending = PendingDecision(
            taskId = "t-901",
            decisionId = "d-901",
            question = "高风险命令 · 需要你确认",
            detail = "准备执行 sudo systemctl restart nginx，会短暂中断所有连接。",
            options = listOf("允许", "拒绝"),
            kind = "APPROVAL_KIND_HIGH_RISK",
        ),
        waiting = true,
    )

    @Test
    fun typing() = snapshot(
        name = "10-typing",
        bot = flux,
        messages = listOf(
            msg("u10-a", "user", "14:02", "帮我把这周的会议纪要整理成三条。"),
            msg("u10-b", "bot", "14:03", "收到，我先过一遍录音和聊天记录。"),
        ),
        typing = true,
    )

    @Test
    fun groupChat() = snapshot(
        name = "11-group-chat",
        bot = group,
        groupMembers = members,
        messages = listOf(
            msg("u11-a", "bot", "20:31", "小红书那篇笔记的数据我拉好了：曝光 4.2 万，收藏 862。", sender = "小满"),
            msg("u11-b", "user", "20:33", "评论里问链接的人多吗？"),
            msg("u11-c", "bot", "20:34", "有 6 个人在问。我按老规矩引导私信，没有公开报价。", sender = "阿哲"),
            msg("u11-d", "bot", "20:35", "配图也重新裁了一版，晚点发群里。", sender = "林知"),
        ),
    )

    @Test
    fun groupWorking() = snapshot(
        name = "12-group-working",
        bot = group,
        groupMembers = members,
        messages = listOf(
            msg("u12-a", "user", "20:40", "那就按这个方向，把回复和配图都准备好。"),
            msg("u12-b", "bot", "20:41", "收到，我先统一回复口径。", sender = "小满"),
        ),
        workingBots = members,
    )

    @Test
    fun error() = snapshot(
        name = "13-error",
        bot = flux,
        messages = listOf(
            msg("u13-a", "user", "21:05", "查一下昨天的部署记录。"),
            msg("u13-b", "bot", "21:06", "等模型回复超时，稍后再试一次。"),
        ),
    )

    @Test
    fun loginWaitText() {
        val demo = DemoData.mainAccount().bots.first { it.id == "b-xhs" }
        snapshot(
            name = "14-login-wait-text",
            bot = demo,
            messages = demo.messages,
        )
    }
}
