package com.sudocodyk.buddylist.platform.sms

import android.Manifest
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.sudocodyk.buddylist.data.Contact
import com.sudocodyk.buddylist.domain.AddressKey
import com.sudocodyk.buddylist.domain.MmsRecipients
import com.sudocodyk.buddylist.domain.SmsDelivery
import com.sudocodyk.buddylist.domain.SmsPaging
import com.sudocodyk.buddylist.domain.SmsMessage
import com.sudocodyk.buddylist.domain.SmsRole
import com.sudocodyk.buddylist.domain.SmsRoleState
import com.sudocodyk.buddylist.domain.SmsThread
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** App-wide "SMS changed" pulses from the receivers, so an open Buddy List refreshes right away. */
object SmsEvents {
    data class Incoming(val address: String, val body: String)

    private val _changed = MutableSharedFlow<Unit>(extraBufferCapacity = 16)
    val changed = _changed.asSharedFlow()
    private val _incoming = MutableSharedFlow<Incoming>(extraBufferCapacity = 16)
    val incoming = _incoming.asSharedFlow()

    fun pulse() { _changed.tryEmit(Unit) }
    fun received(address: String, body: String) { _incoming.tryEmit(Incoming(address, body)); pulse() }
}

/** Reads and writes real Android SMS (Telephony.Sms) and sends through SmsManager. */
class SmsRepository(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun hasTelephony(): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    fun roleState(): SmsRoleState {
        val tel = hasTelephony()
        return if (Build.VERSION.SDK_INT >= 29) {
            val rm = context.getSystemService(RoleManager::class.java)
            SmsRole.resolve(tel, rm?.isRoleAvailable(RoleManager.ROLE_SMS) == true, rm?.isRoleHeld(RoleManager.ROLE_SMS) == true)
        } else {
            SmsRole.resolve(tel, true, Telephony.Sms.getDefaultSmsPackage(context) == context.packageName)
        }
    }

    /** The system "make Buddy List your default SMS app?" prompt. */
    fun requestRoleIntent(): Intent? = if (Build.VERSION.SDK_INT >= 29) {
        context.getSystemService(RoleManager::class.java)?.takeIf { it.isRoleAvailable(RoleManager.ROLE_SMS) }?.createRequestRoleIntent(RoleManager.ROLE_SMS)
    } else {
        @Suppress("DEPRECATION")
        Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun canRead(): Boolean = granted(Manifest.permission.READ_SMS)
    fun canSend(): Boolean = hasTelephony() && granted(Manifest.permission.SEND_SMS)
    fun canReadContacts(): Boolean = granted(Manifest.permission.READ_CONTACTS)

    /** Most recent SMS + MMS threads (newest first). */
    fun threads(maxThreads: Int = 300, maxRows: Int = 6000): List<SmsThread> {
        val sms = smsThreads(maxThreads, maxRows)
        if (!canRead()) return sms
        val byId = LinkedHashMap<Long, SmsThread>()
        sms.forEach { byId[it.threadId] = it }
        // MMS: picture messages and group texts live in Telephony.Mms, in the same thread ids.
        val mms = MmsStore(context)
        val rows = mms.rows(null, maxRows / 3)
        val unreadMms = HashMap<Long, Int>()
        rows.forEach { r -> if (r.box == 1 && !r.read) unreadMms[r.threadId] = (unreadMms[r.threadId] ?: 0) + 1 }
        val newestMms = LinkedHashMap<Long, MmsStore.MmsRow>()
        rows.forEach { r -> if (r.threadId !in newestMms) newestMms[r.threadId] = r }
        val self = if (newestMms.isEmpty()) emptyList() else mms.selfNumbers()
        for ((tid, r) in newestMms) {
            if (byId.size >= maxThreads && tid !in byId) continue
            val prev = byId[tid]
            val a = mms.addrs(r.id)
            // Received: sender + everyone else it went to; sent by us: everyone it went to. Minus this phone.
            val people = if (r.box == 1) MmsRecipients.participants(a.from, a.to, a.cc, self) else MmsRecipients.participants(null, a.to, a.cc, self)
            val newer = prev == null || r.dateMillis > prev.date
            val snippet = if (newer) mms.parts(r.id).let { p -> MmsRecipients.snippet(p.text, r.subject, p.attachments.map { it.mimeType }) } else prev!!.snippet
            val address = prev?.address ?: people.firstOrNull() ?: a.from ?: continue
            byId[tid] = SmsThread(
                threadId = tid, address = address, snippet = snippet,
                date = maxOf(prev?.date ?: 0L, r.dateMillis), unread = (prev?.unread ?: 0) + (unreadMms[tid] ?: 0),
                lastFromMe = if (newer) r.box != 1 else prev!!.lastFromMe,
                recipients = people,
            )
        }
        return byId.values.sortedByDescending { it.date }
    }

    private fun smsThreads(maxThreads: Int, maxRows: Int): List<SmsThread> {
        if (!canRead()) return emptyList()
        val out = LinkedHashMap<Long, SmsThread>()
        val unread = HashMap<Long, Int>()
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ),
                null, null, Telephony.Sms.DEFAULT_SORT_ORDER,
            )?.use { c ->
                var rows = 0
                while (c.moveToNext() && rows < maxRows) {
                    rows++
                    val tid = c.getLong(0)
                    val type = c.getInt(4)
                    if (type == Telephony.Sms.MESSAGE_TYPE_INBOX && c.getInt(5) == 0) unread[tid] = (unread[tid] ?: 0) + 1
                    if (tid in out) continue
                    if (out.size >= maxThreads) continue
                    val addr = c.getString(1) ?: continue
                    out[tid] = SmsThread(tid, addr, c.getString(2).orEmpty(), c.getLong(3), 0, type != Telephony.Sms.MESSAGE_TYPE_INBOX)
                }
            }
        }
        return out.values.map { it.copy(unread = unread[it.threadId] ?: 0) }
    }

    /** One page of a thread: the newest [limit] SMS + MMS, oldest first, and whether older ones exist. */
    data class Page(val messages: List<SmsMessage>, val hasMore: Boolean)

    /**
     * Messages in a thread, oldest first: the newest [limit] across SMS and MMS. There is no hard
     * ceiling; "Load earlier messages" asks again with a bigger limit (SmsPaging).
     */
    fun messages(threadId: Long, limit: Int = SmsPaging.FIRST_PAGE): Page {
        if (!canRead()) return Page(emptyList(), false)
        val sms = ArrayList<SmsMessage>()
        var smsTotal = 0
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.STATUS),
                Telephony.Sms.THREAD_ID + "=?", arrayOf(threadId.toString()), Telephony.Sms.DEFAULT_SORT_ORDER,
            )?.use { c ->
                smsTotal = c.count
                while (c.moveToNext() && sms.size < limit) {
                    sms += SmsMessage(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), c.getInt(5), status = if (c.isNull(6)) -1 else c.getInt(6))
                }
            }
        }
        val mms = MmsStore(context)
        val mmsTotal = IntArray(1)
        val mmsRows = mms.rows(threadId, limit, mmsTotal)
        // Light rows first; only the MMS that make the page get their parts/addresses read.
        val light = sms.map { Triple(it.date, it as Any, false) } + mmsRows.map { Triple(it.dateMillis, it as Any, true) }
        val (page, more) = SmsPaging.newest(light, emptyList(), smsTotal + mmsTotal[0], limit) { it.first }
        val out = page.map { (_, item, isMms) -> if (isMms) mms.message(item as MmsStore.MmsRow) else item as SmsMessage }
        return Page(out.asReversed(), more)
    }

    /**
     * Marks outbox rows that never got a sent report (radio lost the broadcast, app killed mid-send)
     * as failed, so they show "Not sent. Tap to try again." instead of "Sending..." forever.
     */
    fun recoverStaleOutbox(now: Long = System.currentTimeMillis()): Int {
        if (roleState() != SmsRoleState.DEFAULT) return 0
        var fixed = 0
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.TYPE, Telephony.Sms.DATE),
                Telephony.Sms.TYPE + " IN (?, ?)", arrayOf(Telephony.Sms.MESSAGE_TYPE_OUTBOX.toString(), Telephony.Sms.MESSAGE_TYPE_QUEUED.toString()), null,
            )?.use { c ->
                while (c.moveToNext()) {
                    if (SmsDelivery.isStaleOutbox(c.getInt(1), c.getLong(2), now)) {
                        markType(Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, c.getLong(0).toString()), Telephony.Sms.MESSAGE_TYPE_FAILED)
                        fixed++
                    }
                }
            }
        }
        return fixed
    }

    fun markRead(threadId: Long) {
        if (roleState() != SmsRoleState.DEFAULT) return
        runCatching {
            val v = ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) }
            resolver.update(Telephony.Sms.CONTENT_URI, v, Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.READ + "=0", arrayOf(threadId.toString()))
        }
        runCatching {
            val v = ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) }
            resolver.update(Telephony.Mms.CONTENT_URI, v, Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.READ + "=0", arrayOf(threadId.toString()))
        }
    }

    /** Default SMS app duty: store an incoming SMS in the inbox. */
    fun insertIncoming(address: String, body: String, date: Long, subId: Int?): Uri? {
        if (roleState() != SmsRoleState.DEFAULT) return null
        return runCatching {
            val v = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, date)
                put(Telephony.Sms.DATE_SENT, date)
                put(Telephony.Sms.READ, 0)
                put(Telephony.Sms.SEEN, 0)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
                if (subId != null && subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
            }
            resolver.insert(Telephony.Sms.Inbox.CONTENT_URI, v)
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun smsManager(): SmsManager =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault() else SmsManager.getDefault()

    /**
     * Sends [text] to [address] as SMS (multipart when longer than one segment). As the default SMS
     * app we write it to Telephony.Sms ourselves (outbox, then sent/failed); otherwise Android does.
     */
    fun send(address: String, text: String) {
        if (!canSend()) throw IllegalStateException("SMS permission isn't granted yet. Open Setup and tap Set as Default SMS App.")
        val sm = smsManager()
        val parts = sm.divideMessage(text)
        val uri = if (roleState() == SmsRoleState.DEFAULT) runCatching {
            val v = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, text)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
                put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING) // until the delivery report arrives
            }
            resolver.insert(Telephony.Sms.Outbox.CONTENT_URI, v)
        }.getOrNull() else null
        val base = (System.nanoTime() and 0x3FFFFFF).toInt() * 2
        fun report(action: String, i: Int): PendingIntent {
            val intent = Intent(context, SmsStatusReceiver::class.java)
                .setAction(action)
                .putExtra(SmsStatusReceiver.EXTRA_URI, uri?.toString())
                .putExtra(SmsStatusReceiver.EXTRA_PART, i)
                .putExtra(SmsStatusReceiver.EXTRA_PARTS, parts.size)
            // Delivery reports come back with the status PDU as fill-in extras, so that one must be mutable.
            val mutability = if (action == SmsStatusReceiver.ACTION_DELIVERED && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
            val code = base + i * 2 + if (action == SmsStatusReceiver.ACTION_DELIVERED) 1 else 0
            return PendingIntent.getBroadcast(context, code, intent, mutability or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val sent = ArrayList<PendingIntent>()
        val delivered = ArrayList<PendingIntent>()
        for (i in parts.indices) {
            sent += report(SmsStatusReceiver.ACTION_SENT, i)
            delivered += report(SmsStatusReceiver.ACTION_DELIVERED, i)
        }
        try {
            if (parts.size <= 1) sm.sendTextMessage(address, null, text, sent.firstOrNull(), delivered.firstOrNull())
            else sm.sendMultipartTextMessage(address, null, parts, sent, delivered)
        } catch (e: Exception) {
            uri?.let { markType(it, Telephony.Sms.MESSAGE_TYPE_FAILED) }
            throw e
        }
        SmsEvents.pulse()
    }

    fun markType(uri: Uri, type: Int) {
        runCatching { resolver.update(uri, ContentValues().apply { put(Telephony.Sms.TYPE, type) }, null, null) }
    }

    /** Delivery report result (Telephony.Sms.STATUS_*). */
    fun markStatus(uri: Uri, status: Int) {
        runCatching { resolver.update(uri, ContentValues().apply { put(Telephony.Sms.STATUS, status) }, null, null) }
    }

    fun currentType(uri: Uri): Int? = runCatching {
        resolver.query(uri, arrayOf(Telephony.Sms.TYPE), null, null, null)?.use { c -> if (c.moveToFirst()) c.getInt(0) else null }
    }.getOrNull()

    /** Calls [onChange] (on the main thread) whenever SMS/MMS storage changes. */
    fun observe(onChange: () -> Unit): ContentObserver? {
        if (!canRead()) return null
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        return runCatching {
            resolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, obs)
            resolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, obs)
            obs
        }.getOrNull()
    }

    fun unobserve(obs: ContentObserver?) { obs?.let { runCatching { resolver.unregisterContentObserver(it) } } }

    /** Contact name for a phone number (needs READ_CONTACTS). */
    fun contactName(address: String): String? {
        if (!canReadContacts() || !AddressKey.isPhone(address)) return null
        return runCatching {
            val u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
            resolver.query(u, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    /** Android phonebook, for the Add Buddy search only (never shown on the Buddy List itself). */
    fun phoneContacts(): List<Contact> {
        if (!canReadContacts()) return emptyList()
        val byName = LinkedHashMap<String, MutableList<String>>()
        runCatching {
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    val num = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    val list = byName.getOrPut(n) { ArrayList() }
                    if (list.none { AddressKey.same(it, num) }) list += num
                }
            }
        }
        return byName.map { (n, nums) -> Contact(n, nums, emptyList()) }
    }
}
