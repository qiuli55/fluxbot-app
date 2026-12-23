package top.qiuli55.fluxbot.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.qiuli55.fluxbot.data.RemoteWork
import top.qiuli55.fluxbot.data.WorkDelivery
import top.qiuli55.fluxbot.data.canOpenFlux
import top.qiuli55.fluxbot.ui.FIcon
import top.qiuli55.fluxbot.ui.Flux
import top.qiuli55.fluxbot.ui.Pill

internal fun workStateLabel(state: String): String = when (state) {
    "queued" -> "已排队"
    "running" -> "正在处理"
    "waiting_user" -> "等你确认"
    "cancelling" -> "正在停止"
    "verifying" -> "正在核对结果"
    "completed" -> "已完成"
    "partial" -> "部分完成"
    "failed" -> "未完成"
    "interrupted" -> "已中断"
    "cancelled" -> "已停止"
    else -> "状态待更新"
}

internal fun deliveryStateLabel(state: String): String = when (state) {
    "pending" -> "等待回执"
    "delivered" -> "已送达"
    "failed" -> "发送失败"
    "unknown" -> "回执待核实"
    "suppressed" -> "未外发"
    else -> "状态待核实"
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun RemoteWorkCard(
    work: RemoteWork,
    busy: Boolean,
    onAction: (String, String) -> Unit,
    onChoose: (String) -> Unit,
    onOpenFlux: () -> Unit,
    onUnfollow: () -> Unit,
) {
    var expanded by remember(work.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val failed = work.state == "failed" || work.state == "interrupted"
    val offline = work.fluxFollow?.sync == "stale"
    val progress = if (offline) "等待恢复连接" else work.progress?.let { current ->
        current.total?.let { total -> "已完成 ${current.done}/$total" }
    } ?: workStateLabel(work.state)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Flux.panel2)
            .border(1.dp, if (failed) Flux.danger.copy(alpha = 0.45f) else Flux.line, shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FIcon(
                if (work.state == "completed") FIcon.Check else FIcon.Doc,
                size = 19.dp,
                color = if (failed) Flux.danger else Flux.accent,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (offline) "Flux 工作（上次同步）" else work.title.ifBlank { "交给你的工作" },
                    color = Flux.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight(560),
                    lineHeight = 20.sp,
                )
                Text(progress, color = Flux.text3, fontSize = 11.5.sp, modifier = Modifier.padding(top = 3.dp))
            }
            Spacer(Modifier.width(8.dp))
            FIcon(if (expanded) FIcon.ChevronDown else FIcon.ChevronRight, 16.dp, Flux.text4)
        }
        work.result?.summary?.takeIf { it.isNotBlank() && !offline }?.let { summary ->
            SelectionContainer(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                Text(summary, color = Flux.text2, fontSize = 13.sp, lineHeight = 20.sp)
            }
        }
        if (work.updatedAt.isNotBlank()) {
            Text(
                "最近更新 ${work.updatedAt}",
                color = Flux.text4,
                fontSize = 11.sp,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 4.dp),
            )
        }
        work.fluxFollow?.let { follow ->
            if (follow.alias.isNotBlank()) {
                Text("来自 Flux · ${follow.alias}", color = Flux.text3, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp))
            }
            if (follow.sync == "stale") {
                Text(
                    "连接已中断，仅保留上次同步状态${if (follow.lastConfirmedAt.isBlank()) "" else " · ${follow.lastConfirmedAt}"}",
                    color = Flux.danger,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            if (offline) {
                Text("离线时不展示标题、摘要或项目细节。恢复连接并重新核权后更新。", color = Flux.text3, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp))
            }
            if (follow.delivery == "failed") {
                Text("工作已完成，提醒发送失败", color = Flux.danger, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp))
            }
        }
        work.error.takeIf { it.isNotBlank() }?.let { error ->
            Text(error, color = Flux.danger, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp))
        }
        work.decision?.takeIf { "decide" in work.actions }?.let { decision ->
            Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    decision.summary.ifBlank { decision.question }.ifBlank { "需要你确认后继续" },
                    color = Flux.text,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    decision.options.forEach { option ->
                        WorkAction(option, enabled = !busy, primary = option != "拒绝") { onChoose(option) }
                    }
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if ("cancel" in work.actions) WorkAction("停止", !busy) { onAction("cancel", "") }
            if ("resume" in work.actions) {
                val label = when (work.state) {
                    "partial" -> "只补未完成项"
                    "interrupted" -> "核对并继续"
                    else -> "继续"
                }
                WorkAction(label, !busy, primary = true) { onAction("resume", "") }
            }
            if ("retry_delivery" in work.actions) {
                work.deliveries.filter { it.status == "failed" && it.id.isNotBlank() }.forEach { delivery ->
                    WorkAction("重新发送到 ${delivery.channel}", !busy) {
                        onAction("retry_delivery", delivery.id)
                    }
                }
            }
            if ("open_flux" in work.actions) {
                WorkAction("在 Flux 查看", !busy && canOpenFlux(work), primary = true, onClick = onOpenFlux)
            }
            if ("remind_later" in work.actions) {
                WorkAction("稍后提醒（待联调）", enabled = false) {}
            }
            if ("unfollow" in work.actions) WorkAction("停止关注", !busy, onClick = onUnfollow)
        }
        if (expanded && !offline) WorkDetails(work)
    }
}

@Composable
private fun WorkAction(
    label: String,
    enabled: Boolean,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        label,
        fontSize = 12.sp,
        color = if (enabled) {
            if (primary) Flux.ink else Flux.text
        } else Flux.text3,
        modifier = Modifier
            .clip(RoundedCornerShape(15.dp))
            .background(if (primary && enabled) Flux.accent else if (enabled) Flux.panel3 else Flux.panel2)
            .border(1.dp, if (primary && enabled) Flux.accent else Flux.line, RoundedCornerShape(15.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
private fun WorkDetails(work: RemoteWork) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0x66050608))
            .padding(14.dp),
    ) {
        work.result?.artifactId?.takeIf { it.isNotBlank() }?.let {
            Text("报告已保存，打开地址需由服务端结果引用提供。", color = Flux.text3, fontSize = 12.sp, lineHeight = 18.sp)
        }
        work.result?.checks.orEmpty().forEachIndexed { index, check ->
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Text(
                    check.targetId.ifBlank { "项目 ${index + 1}" },
                    color = Flux.text2,
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(check.outcome.ifBlank { "待核实" }, color = Flux.text, fontSize = 12.sp)
            }
            if (check.evidenceRef.isNotBlank()) {
                SelectionContainer {
                    Text("证据引用 ${check.evidenceRef}", color = Flux.text4, fontSize = 11.sp)
                }
            }
        }
        work.deliveries.forEach { delivery -> DeliveryRow(delivery) }
        work.attempt?.let {
            Spacer(Modifier.height(10.dp))
            Text("执行次数 $it", color = Flux.text4, fontSize = 11.sp)
        }
    }
}

@Composable
private fun DeliveryRow(delivery: WorkDelivery) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(delivery.channel, color = Flux.text2, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Pill(deliveryStateLabel(delivery.status), if (delivery.status == "failed") Flux.danger else Flux.text3, Flux.panel3)
    }
    if (delivery.error.isNotBlank()) {
        Text(delivery.error, color = Flux.danger, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
