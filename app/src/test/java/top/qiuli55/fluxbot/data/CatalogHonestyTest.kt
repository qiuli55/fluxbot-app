package top.qiuli55.fluxbot.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「连接应用」目录只展示真实可用的连接器，以及演示数据里的产品名统一为 FluxBot。
 *
 * 目录的静态来源是 [DemoData.apps]；邮箱与日历是自建服务，在 AppsScreen 顶部单独
 * 展示，不属于这份第三方应用目录。没有接通后端的占位应用（Gmail / Drive / Notion /
 * Slack / 1Password 等）不能出现在这里，否则用户会看到一个无法授权的入口。
 */
class CatalogHonestyTest {

    private val placeholderIds = setOf(
        "gmail", "google-drive", "drive", "notion", "slack", "1password", "feishu",
    )
    private val placeholderNames = setOf(
        "Gmail", "Google Drive", "Notion", "Slack", "1Password", "飞书",
    )
    private val legacyProductName = Regex("Flux(?!Bot)")

    @Test
    fun catalogContainsOnlyShippedConnectors() {
        assertEquals(setOf("github"), DemoData.apps.map { it.id }.toSet())
        assertTrue(DemoData.apps.none { it.id in placeholderIds })
        assertTrue(DemoData.apps.none { it.name in placeholderNames })
    }

    @Test
    fun catalogHasNoComingSoonCopy() {
        val misleading = listOf("即将推出", "敬请期待", "Coming soon", "coming soon")
        DemoData.apps.forEach { app ->
            assertFalse(
                "${app.name} 含有误导性占位文案",
                misleading.any { app.desc.contains(it) },
            )
        }
    }

    @Test
    fun categoryChipsOnlyCoverListedApplications() {
        val expected = setOf("全部") + DemoData.apps.map { it.cat }.toSet()
        assertEquals(expected, DemoData.appCategories.toSet())
    }

    @Test
    fun demoConnectedIdsOnlyReferenceListedApplications() {
        val listed = DemoData.apps.map { it.id }.toSet()
        listOf(DemoData.mainAccount(), DemoData.altAccount()).forEach { state ->
            assertTrue(state.connected.all { it in listed })
        }
    }

    @Test
    fun launcherNameUsesFluxBot() {
        val strings = sourceFile("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("<string name=\"app_name\">FluxBot</string>"))
        assertFalse(strings.contains(">Flux<"))
    }

    @Test
    fun demoCopyUsesFluxBotInsteadOfLegacyFlux() {
        val states = listOf(
            DemoData.mainAccount(),
            DemoData.altAccount(),
            DemoData.newAccount("demo@example.com", "演示账户"),
        )
        states.forEach { state ->
            assertFalse(state.account.plan, legacyProductName.containsMatchIn(state.account.plan))
            state.bots.forEach { bot ->
                assertFalse(bot.name, legacyProductName.containsMatchIn(bot.name))
                assertFalse(bot.preview, legacyProductName.containsMatchIn(bot.preview))
                bot.messages.forEach { message ->
                    assertFalse(message.text, legacyProductName.containsMatchIn(message.text))
                }
            }
        }
    }

    /** Gradle 单测的工作目录可能是 app/ 或仓库根；两种布局都兼容。 */
    private fun sourceFile(relative: String): File {
        val roots = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }.toList()
        roots.forEach { root ->
            listOf(File(root, relative), File(root, "app/$relative")).forEach { candidate ->
                if (candidate.isFile) return candidate
            }
        }
        error("找不到测试所需的源文件：$relative")
    }
}
