package com.sudocodyk.buddylist.platform.sms

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.FileProvider
import com.sudocodyk.buddylist.BuddyApp
import com.sudocodyk.buddylist.domain.AddressKey
import com.sudocodyk.buddylist.domain.AwayPolicy
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.ConversationMerge
import com.sudocodyk.buddylist.domain.MmsPdu
import com.sudocodyk.buddylist.domain.MmsPersist
import com.sudocodyk.buddylist.domain.MmsRetry
import com.sudocodyk.buddylist.domain.PendingMms
import com.sudocodyk.buddylist.domain.SmsAttachment
import com.sudocodyk.buddylist.domain.SmsMessage
import com.sudocodyk.buddylist.platform.Notifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "BuddyMms"

/** MMS we were told about but haven't stored yet (survives app restarts so downloads can be retried). */
class PendingMmsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pending_mms", Context.MODE_PRIVATE)

    @Synchronized fun all(): List<PendingMms> = runCatching {
        val arr = JSONArray(prefs.getString("list", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PendingMms(
                transactionId = o.getString("tid"), contentLocation = o.getString("loc"),
                from = o.optString("from").takeIf { o.has("from") && it.isNotEmpty() },
                subject = o.optString("sub").takeIf { o.has("sub") && it.isNotEmpty() },
                messageClass = o.optString("cls").takeIf { o.has("cls") && it.isNotEmpty() },
                messageSize = o.optLong("size"),
                expirySeconds = if (o.has("exp")) o.getLong("exp") else null, expiryRelative = o.optBoolean("expRel"),
                subId = o.optInt("subId", -1), receivedAt = o.optLong("at"), attempts = o.optInt("tries"), lastAttemptAt = o.optLong("last"),
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized fun find(contentLocation: String): PendingMms? = all().firstOrNull { it.contentLocation == contentLocation }

    @Synchronized fun put(p: PendingMms) = save(all().filterNot { it.contentLocation == p.contentLocation } + p)

    @Synchronized fun remove(contentLocation: String) = save(all().filterNot { it.contentLocation == contentLocation })

    private fun save(list: List<PendingMms>) {
        val arr = JSONArray()
        list.takeLast(50).forEach { p ->
            arr.put(JSONObject().apply {
                put("tid", p.transactionId); put("loc", p.contentLocation)
                p.from?.let { put("from", it) }; p.subject?.let { put("sub", it) }; p.messageClass?.let { put("cls", it) }
                put("size", p.messageSize); p.expirySeconds?.let { put("exp", it) }; put("expRel", p.expiryRelative)
                put("subId", p.subId); put("at", p.receivedAt); put("tries", p.attempts); put("last", p.lastAttemptAt)
            })
        }
        prefs.edit().putString("list", arr.toString()).apply()
    }
}

/**
 * Downloads MMS through the platform MMS service (SmsManager.downloadMultimediaMessage) into a
 * FileProvider file, then parses and stores it in Telephony.Mms. Only used while Buddy List is the
 * default SMS app (the only time Android delivers WAP_PUSH_DELIVER to it).
 */
object MmsDownloader {
    const val ACTION_DOWNLOADED = "com.sudocodyk.buddylist.MMS_DOWNLOADED"
    const val EXTRA_LOCATION = "loc"
    const val EXTRA_FILE = "file"

    /** Packages that write the downloaded PDU into our file (differs across Android builds). */
    private val MMS_SERVICE_PACKAGES = listOf("com.android.mms.service", "com.android.phone")

    fun dir(context: Context): File = File(context.cacheDir, "mms").apply { mkdirs() }

    /** Starts (or retries) a download. Returns false if it couldn't even be started. */
    fun start(context: Context, p: PendingMms): Boolean {
        val store = PendingMmsStore(context)
        val now = System.currentTimeMillis()
        store.put(p.copy(attempts = p.attempts + 1, lastAttemptAt = now))
        return try {
            val f = File(dir(context), "dl-" + Integer.toHexString(p.contentLocation.hashCode()) + "-" + now + ".pdu")
            f.createNewFile()
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
            MMS_SERVICE_PACKAGES.forEach { pkg ->
                runCatching { context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            val intent = Intent(context, MmsDownloadedReceiver::class.java)
                .setAction(ACTION_DOWNLOADED)
                .putExtra(EXTRA_LOCATION, p.contentLocation)
                .putExtra(EXTRA_FILE, f.absolutePath)
            // Mutable so the MMS service can attach its result extras (explicit component, so this is safe).
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(context, (p.contentLocation.hashCode() xor now.toInt()) and 0x7FFFFFFF, intent, flags)
            smsManager(context, p.subId).downloadMultimediaMessage(context, p.contentLocation, uri, null, pi)
            true
        } catch (e: Exception) {
            Log.w(TAG, "MMS download couldn't start", e)
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun smsManager(context: Context, subId: Int): SmsManager {
        val base = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault() else SmsManager.getDefault()
        return if (subId >= 0) runCatching {
            if (Build.VERSION.SDK_INT >= 31) base.createForSubscriptionId(subId) else SmsManager.getSmsManagerForSubscriptionId(subId)
        }.getOrDefault(base) else base
    }

    /** Called from MmsDownloadedReceiver (off the main thread). */
    fun onDownloaded(context: Context, intent: Intent, resultCode: Int) {
        val loc = intent.getStringExtra(EXTRA_LOCATION) ?: return
        val file = intent.getStringExtra(EXTRA_FILE)?.let(::File)
        val store = PendingMmsStore(context)
        val pending = store.find(loc)
        try {
            val bytes = file?.takeIf { it.exists() }?.readBytes()
            if (resultCode != Activity.RESULT_OK || bytes == null || bytes.isEmpty()) {
                Log.w(TAG, "MMS download failed: result=$resultCode http=" + intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0))
                onFailed(context, pending)
                return
            }
            val conf = MmsPdu.parseRetrieveConf(bytes)
            if (!conf.ok) {
                Log.w(TAG, "MMS retrieve status " + conf.retrieveStatus + " " + conf.retrieveText)
                onFailed(context, pending)
                return
            }
            val subId = pending?.subId ?: -1
            val plan = MmsPersist.plan(conf, pending?.notification(), subId, MmsStore(context).selfNumbers(), System.currentTimeMillis())
            val saved = MmsStore(context).persist(plan)
            store.remove(loc)
            sendNotifyResp(context, conf.transactionId ?: pending?.transactionId, subId)
            check(AwayPolicy.autoReply(plan.text, null) == null) // never auto-reply
            val sender = plan.sender.orEmpty()
            SmsEvents.received(sender, plan.snippet)
            val app = context.applicationContext as? BuddyApp
            if (app?.isForeground != true) {
                val repo = SmsRepository(context)
                val name = repo.contactName(sender) ?: BuddyLogic.prettyAddress(sender).ifBlank { "Picture message" }
                val key = if (plan.isGroup && saved != null) ConversationMerge.smsGroupKey(saved.second) else AddressKey.of(sender)
                Notifier(context).postConversation(key, if (plan.isGroup) "$name (group)" else name, plan.snippet)
            }
        } catch (e: Exception) {
            Log.w(TAG, "MMS couldn't be read", e)
            onFailed(context, pending)
        } finally {
            file?.delete()
        }
    }

    private fun onFailed(context: Context, p: PendingMms?) {
        SmsEvents.pulse()
        if (p == null) return
        val name = p.from?.let { SmsRepository(context).contactName(it) ?: BuddyLogic.prettyAddress(it) } ?: "Someone"
        val now = System.currentTimeMillis()
        if (MmsRetry.expired(p, now)) {
            PendingMmsStore(context).remove(p.contentLocation)
            Notifier(context).postConversation(p.from?.let { AddressKey.of(it) } ?: "mms", name, "A picture message expired before it could be downloaded.")
            return
        }
        Notifier(context).postConversation(
            p.from?.let { AddressKey.of(it) } ?: "mms", name,
            "Picture message couldn't download yet (check mobile data). Buddy List will try again.",
        )
    }

    /** Tells the carrier we have the message, so it isn't sent again. Best effort. */
    private fun sendNotifyResp(context: Context, transactionId: String?, subId: Int) {
        if (transactionId.isNullOrBlank()) return
        runCatching {
            val f = File(dir(context), "resp-" + System.currentTimeMillis() + ".pdu")
            f.writeBytes(MmsPdu.notifyResp(transactionId))
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
            MMS_SERVICE_PACKAGES.forEach { pkg -> runCatching { context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
            smsManager(context, subId).sendMultimediaMessage(context, uri, null, null, null)
        }.onFailure { Log.w(TAG, "NotifyResp not sent", it) }
    }

    /** Retries pending downloads (app start / foreground / SMS refresh). [force] ignores the back-off. */
    fun retryPending(context: Context, force: Boolean = false) {
        if (SmsRepository(context).roleState() != com.sudocodyk.buddylist.domain.SmsRoleState.DEFAULT) return
        val store = PendingMmsStore(context)
        val now = System.currentTimeMillis()
        store.all().forEach { p ->
            when {
                MmsRetry.expired(p, now) -> store.remove(p.contentLocation)
                MmsRetry.shouldRetry(p, now, force) -> start(context, p)
            }
        }
        dir(context).listFiles()?.filter { now - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
    }
}

/** Reads and writes MMS in Android's Telephony.Mms provider. */
class MmsStore(private val context: Context) {
    private val resolver get() = context.contentResolver

    /** This phone's own numbers, when Android will tell us (used to leave "me" out of group recipients). */
    @SuppressLint("MissingPermission", "HardwareIds")
    fun selfNumbers(): List<String> {
        val out = ArrayList<String>()
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                val sm = context.getSystemService(SubscriptionManager::class.java)
                sm?.activeSubscriptionInfoList?.forEach { info -> runCatching { sm.getPhoneNumber(info.subscriptionId) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { out += it } }
            }
        }
        runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(TelephonyManager::class.java)?.line1Number?.takeIf { it.isNotBlank() }?.let { out += it }
        }
        return out.distinct()
    }

    private fun Map<String, Any?>.toValues(): ContentValues = ContentValues().also { v ->
        for ((k, value) in this) when (value) {
            null -> {}
            is Int -> v.put(k, value)
            is Long -> v.put(k, value)
            is String -> v.put(k, value)
            is Boolean -> v.put(k, if (value) 1 else 0)
            else -> v.put(k, value.toString())
        }
    }

    /** Writes the message, its addresses and parts. Returns (message uri, thread id). */
    fun persist(plan: MmsPersist.Plan): Pair<Uri, Long>? {
        val recipients = plan.participants.ifEmpty { listOfNotNull(plan.sender?.takeIf { it.isNotBlank() }) }.toSet()
        val threadId = if (recipients.isEmpty()) 0L else Telephony.Threads.getOrCreateThreadId(context, recipients)
        val values = plan.pdu.toValues().apply { put(Telephony.Mms.THREAD_ID, threadId) }
        val msgUri = resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, values) ?: return null
        val id = msgUri.lastPathSegment?.toLongOrNull() ?: return null
        try {
            val addrUri = Uri.parse("content://mms/$id/addr")
            plan.addrs.forEach { a -> resolver.insert(addrUri, a.toValues().apply { put("msg_id", id) }) }
            val partUri = Uri.parse("content://mms/$id/part")
            plan.parts.forEach { p ->
                val pv = p.values.toValues().apply { put("mid", id) }
                val inserted = resolver.insert(partUri, pv)
                if (inserted != null && p.data != null) {
                    resolver.openOutputStream(inserted)?.use { it.write(p.data) }
                }
            }
        } catch (e: Exception) {
            // Don't leave a half-written message behind.
            runCatching { resolver.delete(Uri.parse("content://mms/$id"), null, null) }
            throw e
        }
        return msgUri to threadId
    }

    /** True when this MMS is already in the provider (the carrier re-sent its notification). */
    fun exists(transactionId: String, contentLocation: String): Boolean = runCatching {
        resolver.query(Telephony.Mms.CONTENT_URI, arrayOf("_id"), "m_type != 130 AND (tr_id=? OR ct_l=?)", arrayOf(transactionId, contentLocation), null)?.use { it.count > 0 } ?: false
    }.getOrDefault(false)

    data class MmsRow(val id: Long, val threadId: Long, val dateMillis: Long, val box: Int, val read: Boolean, val subject: String?)

    /** Newest-first MMS rows (optionally one thread), at most [limit]. [total] receives the full count. */
    fun rows(threadId: Long?, limit: Int, total: IntArray? = null): List<MmsRow> {
        val out = ArrayList<MmsRow>()
        runCatching {
            val sel = StringBuilder("m_type != 130") // skip undownloaded notification-ind rows other apps may have left
            val args = ArrayList<String>()
            if (threadId != null) { sel.append(" AND thread_id=?"); args += threadId.toString() }
            resolver.query(
                Telephony.Mms.CONTENT_URI, arrayOf("_id", "thread_id", "date", "msg_box", "read", "sub"),
                sel.toString(), args.toTypedArray(), "date DESC",
            )?.use { c ->
                total?.set(0, c.count)
                while (c.moveToNext() && out.size < limit) {
                    out += MmsRow(c.getLong(0), c.getLong(1), c.getLong(2) * 1000, c.getInt(3), c.getInt(4) != 0, c.getString(5))
                }
            }
        }
        return out
    }

    data class Addrs(val from: String?, val to: List<String>, val cc: List<String>)

    fun addrs(id: Long): Addrs {
        var from: String? = null
        val to = ArrayList<String>(); val cc = ArrayList<String>()
        runCatching {
            resolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val a = MmsPdu.cleanAddress(c.getString(0))
                    if (a.isBlank() || a.equals("insert-address-token", true)) continue
                    when (c.getInt(1)) {
                        MmsPdu.ADDR_FROM -> from = a
                        MmsPdu.ADDR_TO -> to += a
                        MmsPdu.ADDR_CC -> cc += a
                    }
                }
            }
        }
        return Addrs(from, to, cc)
    }

    data class Parts(val text: String, val attachments: List<SmsAttachment>)

    fun parts(id: Long): Parts {
        val texts = ArrayList<String>()
        val atts = ArrayList<SmsAttachment>()
        runCatching {
            resolver.query(Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text", "name", "fn", "cl", "_data"), "mid=?", arrayOf(id.toString()), "seq ASC")?.use { c ->
                while (c.moveToNext()) {
                    val pid = c.getLong(0)
                    val ct = c.getString(1)?.lowercase().orEmpty()
                    when {
                        ct == "application/smil" -> {}
                        ct == "text/plain" -> {
                            val t = c.getString(2) ?: runCatching {
                                resolver.openInputStream(Uri.parse("content://mms/part/$pid"))?.use { it.readBytes().toString(Charsets.UTF_8) }
                            }.getOrNull()
                            t?.takeIf { it.isNotBlank() }?.let { texts += it }
                        }
                        else -> atts += SmsAttachment("content://mms/part/$pid", ct.ifBlank { "application/octet-stream" }, c.getString(3) ?: c.getString(4) ?: c.getString(5))
                    }
                }
            }
        }
        return Parts(texts.joinToString("\n").trim(), atts)
    }

    /** Full SmsMessage for an MMS row (text, attachments, sender). type: 1 inbox, 2 sent, 4 outbox, 5 failed. */
    fun message(row: MmsRow): SmsMessage {
        val p = parts(row.id)
        val a = addrs(row.id)
        val type = when (row.box) { 1 -> 1; 2 -> 2; 4 -> 4; 5 -> 5; else -> 2 }
        val address = if (type == 1) a.from.orEmpty() else (a.to + a.cc).firstOrNull().orEmpty()
        val subject = row.subject?.takeIf { it.isNotBlank() }
        return SmsMessage(row.id, row.threadId, address, p.text, row.dateMillis, type, isMms = true, subject = subject, attachments = p.attachments)
    }
}
