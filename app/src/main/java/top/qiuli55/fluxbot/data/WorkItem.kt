package top.qiuli55.fluxbot.data

import org.json.JSONArray
import org.json.JSONObject
import android.net.Uri

data class WorkProgress(val done: Int = 0, val total: Int? = null)
data class WorkCheck(val targetId: String = "", val outcome: String = "", val evidenceRef: String = "")
data class WorkResult(
    val summary: String = "",
    val artifactId: String = "",
    val checks: List<WorkCheck> = emptyList(),
)
data class WorkDelivery(
    val id: String = "",
    val channel: String = "",
    val status: String = "",
    val error: String = "",
)

data class FluxFollow(
    val linkRef: String,
    val bindingGeneration: Long,
    val alias: String = "",
    val openRef: String = "",
    val sourceRevision: Long,
    val sync: String,
    val lastConfirmedAt: String = "",
    val delivery: String,
    val revoked: Boolean = false,
)

fun parseFluxFollow(value: JSONObject?): FluxFollow? {
    if (value == null) return null
    val linkRef = value.optStringOrEmpty("link_ref")
    val sourceRevision = value.optLong("source_revision", -1)
    val generation = value.optLong("binding_generation", -1)
    val sync = value.optStringOrEmpty("sync")
    val delivery = value.optStringOrEmpty("delivery")
    if (linkRef.isBlank() || sourceRevision < 0 || generation < 0 ||
        sync !in setOf("fresh", "stale", "revoked") ||
        delivery !in setOf("none", "pending", "delivered", "failed", "unknown")
    ) return null
    val revoked = sync == "revoked" || value.optBoolean("revoked")
    return FluxFollow(
        linkRef = linkRef,
        bindingGeneration = generation,
        alias = value.optStringOrEmpty("alias"),
        openRef = if (revoked || sync == "stale") "" else value.optStringOrEmpty("open_ref"),
        sourceRevision = sourceRevision,
        sync = sync,
        lastConfirmedAt = value.optStringOrEmpty("last_confirmed_at"),
        delivery = delivery,
        revoked = revoked,
    )
}

data class WorkDecision(
    val decisionId: String,
    val taskId: String,
    val question: String = "",
    val summary: String = "",
    val options: List<String> = emptyList(),
    val expectedRevision: Long,
    val expiresAt: String = "",
)

/** 只使用契约里的完整工作视图；revision 决定是否能覆盖旧状态。 */
data class RemoteWork(
    val id: String,
    val botId: String = "",
    val originTurnId: String = "",
    val source: String = "",
    val attempt: Int? = null,
    val runId: String = "",
    val revision: Long,
    val state: String = "",
    val title: String = "",
    val progress: WorkProgress? = null,
    val result: WorkResult? = null,
    val deliveries: List<WorkDelivery> = emptyList(),
    val actions: List<String> = emptyList(),
    val decision: WorkDecision? = null,
    val updatedAt: String = "",
    val error: String = "",
    val fluxFollow: FluxFollow? = null,
)

private fun parseWorkDecision(value: JSONObject?): WorkDecision? {
    if (value == null) return null
    val decisionId = value.optStringOrEmpty("decision_id")
    val taskId = value.optStringOrEmpty("task_id")
    val expectedRevision = value.optLong("expected_revision", -1)
    if (decisionId.isBlank() || taskId.isBlank() || expectedRevision < 0) return null
    val options = value.optJSONArray("options")?.let { array ->
        (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
    }.orEmpty()
    return WorkDecision(
        decisionId = decisionId,
        taskId = taskId,
        question = value.optStringOrEmpty("question"),
        summary = value.optStringOrEmpty("summary"),
        options = options,
        expectedRevision = expectedRevision,
        expiresAt = value.optStringOrEmpty("expires_at"),
    )
}

fun parseRemoteWork(value: JSONObject?): RemoteWork? {
    if (value == null) return null
    val id = value.optStringOrEmpty("work_id")
    val revision = value.optLong("revision", -1)
    if (id.isEmpty() || revision < 0) return null
    val progress = value.optJSONObject("progress")?.let {
        WorkProgress(it.optInt("done"), if (it.has("total") && !it.isNull("total")) it.optInt("total") else null)
    }
    val result = value.optJSONObject("result")?.let {
        val checks = it.optJSONArray("checks")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { check ->
                    WorkCheck(
                        targetId = check.optStringOrEmpty("target_id"),
                        outcome = check.optStringOrEmpty("outcome"),
                        evidenceRef = check.optStringOrEmpty("evidence_ref"),
                    )
                }
            }
        }.orEmpty()
        WorkResult(it.optString("summary"), it.optString("artifact_id"), checks)
    }
    val deliveries = value.optJSONArray("deliveries")?.let { array ->
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let {
                WorkDelivery(
                    id = it.optString("delivery_id"),
                    channel = it.optString("channel"),
                    status = it.optString("status"),
                    error = it.optString("error"),
                )
            }
        }
    }.orEmpty()
    val actions = value.optJSONArray("actions")?.let { array ->
        (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
    }.orEmpty()
    val rawFollow = value.opt("flux_follow")
    val follow = parseFluxFollow(value.optJSONObject("flux_follow")) ?: if (rawFollow != null && rawFollow != JSONObject.NULL) FluxFollow(
        linkRef = "", bindingGeneration = 0, sourceRevision = 0,
        sync = "revoked", delivery = "unknown", revoked = true,
    ) else null
    return RemoteWork(
        id = id,
        botId = value.optString("bot_id"),
        originTurnId = value.optString("origin_turn_id"),
        source = value.optString("source"),
        attempt = if (value.has("attempt") && !value.isNull("attempt")) value.optInt("attempt") else null,
        runId = value.optString("run_id"),
        revision = revision,
        state = value.optString("state"),
        title = value.optString("title"),
        progress = progress,
        result = result,
        deliveries = deliveries,
        actions = actions,
        decision = parseWorkDecision(value.optJSONObject("decision")),
        updatedAt = value.optString("updated_at"),
        error = value.optString("error"),
        fluxFollow = follow,
    )
}

fun mergeWork(works: List<RemoteWork>, value: JSONObject?): List<RemoteWork> {
    val work = parseRemoteWork(value) ?: return works
    val index = works.indexOfFirst { it.id == work.id }
    if (index < 0) return works + redactFluxWork(work)
    if (works[index].revision >= work.revision) return works
    return works.toMutableList().also {
        it[index] = redactFluxWork(work)
    }
}

private fun redactFluxWork(work: RemoteWork): RemoteWork {
    val follow = work.fluxFollow ?: return work
    if (follow.sync != "stale" && follow.sync != "revoked") return work
    return RemoteWork(
        id = work.id,
        botId = work.botId,
        revision = work.revision,
        state = if (follow.revoked) "revoked" else work.state,
        actions = if (follow.revoked) emptyList() else work.actions.filter { it == "unfollow" },
        updatedAt = follow.lastConfirmedAt,
        fluxFollow = follow.copy(alias = "", openRef = ""),
    )
}

fun canOpenFlux(work: RemoteWork): Boolean =
    work.fluxFollow?.let { it.sync == "fresh" && !it.revoked && it.openRef.isNotBlank() } == true &&
        "open_flux" in work.actions

fun fluxOpenUri(openRef: String): String = "flux://work/open?ref=${Uri.encode(openRef)}"
