package top.qiuli55.fluxbot.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import top.qiuli55.fluxbot.data.ApiException
import top.qiuli55.fluxbot.data.ConnectorCatalogEntry
import top.qiuli55.fluxbot.data.RemoteConnector
import top.qiuli55.fluxbot.nav.LocalStore
import top.qiuli55.fluxbot.nav.LocalUi
import top.qiuli55.fluxbot.nav.Route
import top.qiuli55.fluxbot.nav.Sheet
import top.qiuli55.fluxbot.ui.FIcon
import top.qiuli55.fluxbot.ui.Flux
import top.qiuli55.fluxbot.ui.PageHead

/** 可配置目录与已授权状态分别读取，读取失败绝不沿用本机 connected 标志。 */
@Composable
fun AppsScreen() {
    val store = LocalStore.current
    val ui = LocalUi.current
    val signedIn = store.api.authToken.isNotBlank() || store.api.useCloudAuth
    var catalog by remember { mutableStateOf<List<ConnectorCatalogEntry>>(emptyList()) }
    var connectors by remember { mutableStateOf<List<RemoteConnector>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableStateOf(0) }

    LaunchedEffect(signedIn, ui.sheet, retry) {
        if (!signedIn) {
            loaded = false
            error = "请先登录 Flux 账号，再管理真实应用连接。"
            return@LaunchedEffect
        }
        error = ""
        try {
            val directory = store.api.connectorDirectory()
            catalog = directory.catalog
            connectors = directory.connectors
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loaded = false
            error = if (e is ApiException && e.status == 401) {
                "登录已过期，请重新登录后再核对连接状态。"
            } else {
                "暂时无法核实连接状态。已有连接不会在本地伪造为可用。"
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Flux.bg)) {
        Column(Modifier.fillMaxSize()) {
            PageHead("连接应用", onBack = { ui.back() }) {
                if (loaded) {
                    Text("已连接 ${connectors.count { it.connected }}", color = Flux.text2, fontSize = 12.sp)
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    "这里显示服务端支持的应用，以及当前账号实际授权的状态。",
                    color = Flux.text3, fontSize = 13.sp, lineHeight = 20.sp,
                )
                if (error.isNotEmpty()) {
                    Text(error, color = Flux.danger, fontSize = 13.sp, lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 24.dp))
                    if (signedIn) {
                        Text("重新核实", color = Flux.accent, fontSize = 14.sp,
                            modifier = Modifier.clickable { retry += 1 }.padding(vertical = 14.dp))
                    }
                }
                if (loaded && catalog.isEmpty()) {
                    Text("当前节点还没有可配置的应用连接。", color = Flux.text2,
                        fontSize = 14.sp, modifier = Modifier.padding(vertical = 32.dp))
                }
                if (loaded) {
                    catalog.forEach { entry ->
                        ConnectorRow(
                            entry = entry,
                            connector = connectors.firstOrNull { it.id == entry.id },
                            onClick = {
                                when (entry.id) {
                                    "github" -> ui.sheet = Sheet.Connector("github")
                                    "email" -> ui.push(Route.EmailConnector)
                                    "calendar" -> ui.push(Route.CalendarConnector)
                                    else -> ui.showToast("请在服务端完成该应用的配置")
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectorRow(
    entry: ConnectorCatalogEntry,
    connector: RemoteConnector?,
    onClick: () -> Unit,
) {
    val status = when {
        connector?.status == "expired" -> "授权已过期"
        connector?.connected == true -> "已连接"
        connector?.status == "validating" -> "验证中"
        else -> "未连接"
    }
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Flux.panel3),
            contentAlignment = Alignment.Center,
        ) {
            Text(entry.name.take(1), color = Flux.accent, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, color = Flux.text, fontSize = 15.sp)
            Text(entry.description.ifBlank { "由服务端管理授权与权限" },
                color = Flux.text3, fontSize = 12.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp))
            if (connector?.connected == true && connector.account.isNotBlank()) {
                Text("@${connector.account}", color = Flux.text2, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 3.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(status, color = Flux.text2, fontSize = 12.sp)
        Spacer(Modifier.width(6.dp))
        FIcon(FIcon.ChevronRight, size = 16.dp, color = Flux.text3)
    }
}
