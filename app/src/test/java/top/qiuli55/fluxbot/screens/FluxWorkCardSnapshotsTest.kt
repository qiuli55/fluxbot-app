package top.qiuli55.fluxbot.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import org.junit.Rule
import org.junit.Test
import top.qiuli55.fluxbot.data.FluxFollow
import top.qiuli55.fluxbot.data.RemoteWork
import top.qiuli55.fluxbot.data.WorkProgress
import top.qiuli55.fluxbot.ui.Flux
import top.qiuli55.fluxbot.ui.FluxTheme

/** Test-only rendering of the frozen flux_follow_v1 fixture, never app state. */
class FluxWorkCardSnapshotsTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig(
            screenWidth = 824, screenHeight = 1830, xdpi = 320, ydpi = 320,
            orientation = ScreenOrientation.PORTRAIT, density = Density.XHIGH,
            nightMode = NightMode.NIGHT, softButtons = false, locale = "zh-rCN",
        ),
        theme = "android:Theme.Material.NoActionBar.Fullscreen",
        useDeviceResolution = true,
    )

    private fun card(state: String, sync: String, delivery: String) = RemoteWork(
        id = "e9f33260-4805-43fa-8719-c4011193203a",
        botId = "bot-private",
        revision = if (state == "completed") 11 else 8,
        state = state,
        title = "登录过期后的草稿丢失",
        progress = WorkProgress(done = if (state == "completed") 3 else 2, total = 3),
        actions = listOf("open_flux", "remind_later", "unfollow"),
        updatedAt = "2026-12-21T09:05:00Z",
        fluxFollow = FluxFollow(
            linkRef = "link_demo_41",
            bindingGeneration = 3,
            alias = "个人工作区",
            openRef = if (sync == "fresh") "open_demo_03" else "",
            sourceRevision = if (state == "completed") 15 else 12,
            sync = sync,
            lastConfirmedAt = "2026-12-21T09:02:00Z",
            delivery = delivery,
        ),
    )

    @Test
    fun followStates() {
        paparazzi.snapshot(name = "flux-follow-card-states") {
            FluxTheme {
                Column(Modifier.fillMaxSize().background(Flux.bg).padding(16.dp)) {
                    RemoteWorkCard(card("waiting_user", "stale", "delivered"), false, { _, _ -> }, {}, {}, {})
                    RemoteWorkCard(card("completed", "fresh", "failed"), false, { _, _ -> }, {}, {}, {})
                }
            }
        }
    }
}
