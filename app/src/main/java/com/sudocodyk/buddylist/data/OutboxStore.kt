package com.sudocodyk.buddylist.data

import com.sudocodyk.buddylist.domain.MessageDeduplicator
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
    val lastAttemptAt: Long = 0L,
    val lastError: String? = null,
    val autoRetryable: Boolean = true,
) {
    val isAttachment: Boolean get() = !attachmentPath.isNullOrBlank()

    fun canAutoRetry(maxAttempts: Int = OutboxPolicy.MAX_AUTO_ATTEMPTS): Boolean =
        autoRetryable && attempts < maxAttempts
}

object OutboxPolicy {
    const val MAX_AUTO_ATTEMPTS = 8
    /** How far before [OutboxItem.createdAt] a confirmed copy may be timestamped and still be its echo. */
    const val ECHO_LOOKBACK_MS = 5_000L
    private val BACKOFF_MS = longArrayOf(0L, 5_000L, 15_000L, 30_000L, 60_000L, 120_000L, 180_000L, 300_000L)

    /**
     * Exponential backoff delay before the next automatic retry attempt.
     * Prevents brief ride-queue signal flickers from burning through the retry budget in seconds.
     */
    fun backoffDelayMs(attempts: Int): Long {
        if (attempts <= 0) return 0L
        return BACKOFF_MS[attempts.coerceAtMost(BACKOFF_MS.lastIndex)]
    }

    /** True when [item] is eligible for auto-retry and its backoff cooldown has elapsed. */
    fun isReadyForRetry(
        item: OutboxItem,
        nowMs: Long = System.currentTimeMillis(),
        maxAttempts: Int = MAX_AUTO_ATTEMPTS,
    ): Boolean {
        if (!item.canAutoRetry(maxAttempts)) return false
        if (item.attempts <= 0 || item.lastAttemptAt <= 0L) return true
        val elapsed = nowMs - item.lastAttemptAt
        return elapsed < 0L || elapsed >= backoffDelayMs(item.attempts)
    }

    /** Milliseconds until the earliest cooling-down item becomes ready, or null if none are waiting. */
    fun nextRetryDelayMs(
        items: List<OutboxItem>,
        nowMs: Long = System.currentTimeMillis(),
        maxAttempts: Int = MAX_AUTO_ATTEMPTS,
    ): Long? {
        var soonest: Long? = null
        for (item in items) {
            if (!item.canAutoRetry(maxAttempts)) continue
            if (item.attempts <= 0 || item.lastAttemptAt <= 0L) return 0L
            val remaining = backoffDelayMs(item.attempts) - (nowMs - item.lastAttemptAt)
            val wait = remaining.coerceAtLeast(0L)
            if (soonest == null || wait < soonest) soonest = wait
        }
        return soonest
    }

    /**
     * True when [recentMessages] already contains a server-confirmed outgoing copy of [item]
     * (e.g. the Mac actually delivered the message right before a park Wi-Fi drop killed the HTTP response).
     * Prevents double-sending the same message to Dan on retry.
     */
    fun alreadyDeliveredInChat(item: OutboxItem, recentMessages: Collection<Message>): Boolean {
        val normItemText = MessageDeduplicator.normalizeText(item.text)
        for (m in recentMessages) {
            if (!m.isFromMe || m.error != 0 || m.localState != Message.LocalState.CONFIRMED) continue
            if (m.tempGuid == item.tempGuid || m.guid == item.tempGuid) return true
            if (item.attempts > 0 && !item.isAttachment && normItemText.isNotEmpty() && !MessageDeduplicator.isOptimisticGuid(m.guid)) {
                val sameText = MessageDeduplicator.normalizeText(m.cleanText) == normItemText
                // Asymmetric window: a server echo can land slightly before the local createdAt
                // (clock skew, up to 5s) or up to ECHO_WINDOW_MS after it. An earlier identical
                // text sent well before this item (e.g. "here" 75s ago) must NOT count as this
                // item's echo, or the later send would be silently dropped on retry.
                val withinWindow = m.dateCreated > 0L && item.createdAt > 0L &&
                    m.dateCreated >= item.createdAt - ECHO_LOOKBACK_MS &&
                    m.dateCreated <= item.createdAt + MessageDeduplicator.ECHO_WINDOW_MS
                if (sameText && withinWindow) return true
            }
        }
        return false
    }

    /**
     * True when a send failure is likely transient (park dead zone, DNS failure, socket timeout,
     * proxy 502/503/504, HTTP 429) and safe to auto-retry when signal returns.
     * Apple Messages rejections (error != 0), bad passwords, bad URLs, and TLS/cleartext policy
     * errors are NOT auto-retried, though they stay available for manual tap-to-retry.
     */
    fun isTransientError(e: Throwable): Boolean = when (e) {
        is BbError.BadPassword -> false
        is BbError.BadUrl -> false
        is BbError.Insecure -> false
        is BbError.Tls -> false
        is BbError.Unreachable -> true
        is BbError.Throttled -> true
        is BbError.Server -> {
            if (e.appleError != null && e.appleError != 0) false
            else e.code in setOf(408, 429, 502, 503, 504)
        }
        is IOException -> true
        else -> {
            val msg = e.message?.lowercase().orEmpty()
            msg.contains("timeout") || msg.contains("failed to connect") ||
                msg.contains("unable to resolve host") || msg.contains("network") ||
                msg.contains("socket") || msg.contains("reset") ||
                msg.contains("didn't respond in time") || msg.contains("connection to the server was lost")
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

    fun readyForAutoRetry(
        nowMs: Long = System.currentTimeMillis(),
        maxAttempts: Int = OutboxPolicy.MAX_AUTO_ATTEMPTS,
    ): List<OutboxItem> = loadItems().filter { OutboxPolicy.isReadyForRetry(it, nowMs, maxAttempts) }

    fun upsert(item: OutboxItem) = synchronized(lock) {
        val snap = load()
        val updated = snap.items.filterNot { it.tempGuid == item.tempGuid } + item
        saveLocked(snap.copy(items = updated))
    }

    fun markAttempt(
        tempGuid: String,
        error: String?,
        autoRetryable: Boolean,
        attemptedAt: Long = System.currentTimeMillis(),
    ) = synchronized(lock) {
        val snap = load()
        val updated = snap.items.map { item ->
            if (item.tempGuid == tempGuid) {
                item.copy(
                    attempts = item.attempts + 1,
                    lastAttemptAt = attemptedAt,
                    lastError = error,
                    autoRetryable = autoRetryable,
                )
            } else {
                item
            }
        }
        saveLocked(snap.copy(items = updated))
    }

    /** Resets retry counter/backoff when Cody manually taps Retry on a failed message. */
    fun resetForManualRetry(tempGuid: String) = synchronized(lock) {
        val snap = load()
        val updated = snap.items.map { item ->
            if (item.tempGuid == tempGuid) {
                item.copy(attempts = 0, lastAttemptAt = 0L, autoRetryable = true)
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
                            put("lastAttemptAt", item.lastAttemptAt)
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
                for ((k, v) in snapshot.drafts) {
                    if (v.isNotEmpty()) put(k, v)
                }
            },
        )
    }

    private fun fromJson(root: JSONObject): Snapshot {
        val items = ArrayList<OutboxItem>()
        val arr = root.optJSONArray("items")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val tempGuid = o.optString("tempGuid").takeIf { it.isNotBlank() } ?: continue
                val convKey = o.optString("conversationKey").takeIf { it.isNotBlank() } ?: continue
                val transport = runCatching { OutboxTransport.valueOf(o.optString("transport")) }
                    .getOrDefault(OutboxTransport.IMESSAGE)
                items += OutboxItem(
                    tempGuid = tempGuid,
                    conversationKey = convKey,
                    chatGuid = o.optNullableString("chatGuid"),
                    transport = transport,
                    text = o.optNullableString("text"),
                    attachmentPath = o.optNullableString("attachmentPath"),
                    attachmentName = o.optNullableString("attachmentName"),
                    attachmentMime = o.optNullableString("attachmentMime"),
                    createdAt = o.optLong("createdAt", 0L),
                    attempts = o.optInt("attempts", 0),
                    lastAttemptAt = o.optLong("lastAttemptAt", 0L),
                    lastError = o.optNullableString("lastError"),
                    autoRetryable = o.optBoolean("autoRetryable", true),
                )
            }
        }
        val drafts = LinkedHashMap<String, String>()
        val dObj = root.optJSONObject("drafts")
        if (dObj != null) {
            val keys = dObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = dObj.optString(k)
                if (v.isNotEmpty()) drafts[k] = v
            }
        }
        return Snapshot(items = items, drafts = drafts)
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}
