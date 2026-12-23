package com.sudocodyk.buddylist.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

enum class OutboxTransport { IMESSAGE, SMS }

data class OutboxItem(
    val tempGuid: String,
    val conversationKey: String,
    val chatGuid: String?,
    val transport: OutboxTransport,
    val text: String? = null,
    val attachmentPath: String? = null,
    val attachmentName: String? = null,
    val attachmentMime: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
    val lastError: String? = null,
    val autoRetryable: Boolean = true,
) {
    val isAttachment: Boolean get() = !attachmentPath.isNullOrBlank()

    fun canAutoRetry(maxAttempts: Int = OutboxPolicy.MAX_AUTO_ATTEMPTS): Boolean =
        autoRetryable && attempts < maxAttempts
}

object OutboxPolicy {
    const val MAX_AUTO_ATTEMPTS = 5

    /**
     * True when a send failure is likely transient (park dead zone, socket timeout, proxy 502/503/504)
     * and safe to auto-retry when signal returns. Apple Messages rejections (error != 0) or bad
     * passwords are NOT auto-retried, though they stay available for manual tap-to-retry.
     */
    fun isTransientError(e: Throwable): Boolean = when (e) {
        is BbError.BadPassword -> false
        is BbError.BadUrl -> false
        is BbError.Server -> {
            if (e.appleError != null && e.appleError != 0) false
            else e.code in setOf(408, 429, 502, 503, 504)
        }
        is IOException -> true
        else -> {
            val msg = e.message?.lowercase().orEmpty()
            msg.contains("timeout") || msg.contains("failed to connect") ||
                msg.contains("unable to resolve host") || msg.contains("network") ||
                msg.contains("socket") || msg.contains("reset")
        }
    }
}

/**
 * Atomic disk-backed store for pending/failed outgoing messages (texts & pictures) and per-chat drafts.
 * Pure File + org.json implementation so it can be unit-tested directly on the JVM.
 */
class OutboxStore(
    private val file: File,
    private val outboxFilesDir: File = File(file.parentFile ?: File("."), "outbox"),
) {
    companion object {
        const val FILE_NAME = "outbox_state.json"
    }

    data class Snapshot(
        val items: List<OutboxItem> = emptyList(),
        val drafts: Map<String, String> = emptyMap(),
    )

    private val lock = Any()

    fun load(): Snapshot = synchronized(lock) {
        if (!file.exists()) return Snapshot()
        return runCatching { fromJson(JSONObject(file.readText())) }.getOrDefault(Snapshot())
    }

    fun loadItems(): List<OutboxItem> = load().items

    fun loadDrafts(): Map<String, String> = load().drafts

    fun find(tempGuid: String): OutboxItem? = loadItems().firstOrNull { it.tempGuid == tempGuid }

    fun eligibleForAutoRetry(maxAttempts: Int = OutboxPolicy.MAX_AUTO_ATTEMPTS): List<OutboxItem> =
        loadItems().filter { it.canAutoRetry(maxAttempts) }

    fun upsert(item: OutboxItem) = synchronized(lock) {
        val snap = load()
        val updated = snap.items.filterNot { it.tempGuid == item.tempGuid } + item
        saveLocked(snap.copy(items = updated))
    }

    fun markAttempt(tempGuid: String, error: String?, autoRetryable: Boolean) = synchronized(lock) {
        val snap = load()
        val updated = snap.items.map { item ->
            if (item.tempGuid == tempGuid) {
                item.copy(
                    attempts = item.attempts + 1,
                    lastError = error,
                    autoRetryable = autoRetryable,
                )
            } else {
                item
            }
        }
        saveLocked(snap.copy(items = updated))
    }

    /** Removes an outbox entry and cleans up any app-owned attachment file belonging to it. */
    fun remove(tempGuid: String, deleteAttachmentFile: Boolean = true): OutboxItem? = synchronized(lock) {
        val snap = load()
        val existing = snap.items.firstOrNull { it.tempGuid == tempGuid } ?: return null
        val updated = snap.items.filterNot { it.tempGuid == tempGuid }
        saveLocked(snap.copy(items = updated))
        if (deleteAttachmentFile) cleanupAttachmentFile(existing.attachmentPath)
        existing
    }

    fun setDraft(conversationKey: String, text: String) = synchronized(lock) {
        val snap = load()
        val nextDrafts = snap.drafts.toMutableMap()
        if (text.isEmpty()) nextDrafts.remove(conversationKey) else nextDrafts[conversationKey] = text
        if (nextDrafts != snap.drafts) {
            saveLocked(snap.copy(drafts = nextDrafts))
        }
    }

    fun clearDraft(conversationKey: String) = setDraft(conversationKey, "")

    private fun cleanupAttachmentFile(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val f = File(path)
            val rootCanonical = outboxFilesDir.canonicalFile
            val fileCanonical = f.canonicalFile
            if (fileCanonical.path.startsWith(rootCanonical.path)) {
                f.delete()
                val parent = f.parentFile
                if (parent != null && parent.canonicalFile != rootCanonical && parent.listFiles().isNullOrEmpty()) {
                    parent.delete()
                }
            }
        }
    }

    private fun saveLocked(snapshot: Snapshot) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(snapshot).toString())
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    private fun toJson(snapshot: Snapshot): JSONObject = JSONObject().apply {
        put("version", 1)
        put(
            "items",
            JSONArray().apply {
                for (item in snapshot.items) {
                    put(
                        JSONObject().apply {
                            put("tempGuid", item.tempGuid)
                            put("conversationKey", item.conversationKey)
                            put("chatGuid", item.chatGuid ?: JSONObject.NULL)
                            put("transport", item.transport.name)
                            put("text", item.text ?: JSONObject.NULL)
                            put("attachmentPath", item.attachmentPath ?: JSONObject.NULL)
                            put("attachmentName", item.attachmentName ?: JSONObject.NULL)
                            put("attachmentMime", item.attachmentMime ?: JSONObject.NULL)
                            put("createdAt", item.createdAt)
                            put("attempts", item.attempts)
                            put("lastError", item.lastError ?: JSONObject.NULL)
                            put("autoRetryable", item.autoRetryable)
                        }
                    )
                }
            },
        )
        put(
            "drafts",
            JSONObject().apply {
                snapshot.drafts.forEach { (k, v) -> put(k, v) }
            },
        )
    }

    private fun fromJson(j: JSONObject): Snapshot {
        val items = ArrayList<OutboxItem>()
        val arr = j.optJSONArray("items")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val tempGuid = o.optString("tempGuid").takeIf { it.isNotBlank() } ?: continue
                val key = o.optString("conversationKey").takeIf { it.isNotBlank() } ?: continue
                val transport = runCatching {
                    OutboxTransport.valueOf(o.optString("transport", OutboxTransport.IMESSAGE.name))
                }.getOrDefault(OutboxTransport.IMESSAGE)
                items += OutboxItem(
                    tempGuid = tempGuid,
                    conversationKey = key,
                    chatGuid = o.optNullableString("chatGuid"),
                    transport = transport,
                    text = o.optNullableString("text"),
                    attachmentPath = o.optNullableString("attachmentPath"),
                    attachmentName = o.optNullableString("attachmentName"),
                    attachmentMime = o.optNullableString("attachmentMime"),
                    createdAt = o.optLong("createdAt", 0L),
                    attempts = o.optInt("attempts", 0),
                    lastError = o.optNullableString("lastError"),
                    autoRetryable = o.optBoolean("autoRetryable", true),
                )
            }
        }
        val drafts = LinkedHashMap<String, String>()
        val dObj = j.optJSONObject("drafts")
        if (dObj != null) {
            val keys = dObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = dObj.optString(k, "")
                if (v.isNotEmpty()) drafts[k] = v
            }
        }
        return Snapshot(items = items, drafts = drafts)
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }
}
