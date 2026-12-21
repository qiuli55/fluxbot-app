package top.qiuli55.fluxbot.data

import android.net.Uri

data class PendingAttachment(
    val key: String,
    val uri: Uri,
    val name: String,
    val mime: String,
    val uploadId: String? = null,
    val error: String = "",
)

data class AttachmentSelection<out T>(
    val items: List<T>,
    val added: List<T>,
    val overflow: Boolean,
)

fun <T> selectAttachments(
    current: List<T>,
    candidates: List<T>,
): AttachmentSelection<T> {
    val added = candidates.take((5 - current.size).coerceAtLeast(0))
    return AttachmentSelection(
        items = current + added,
        added = added,
        overflow = added.size < candidates.size,
    )
}
