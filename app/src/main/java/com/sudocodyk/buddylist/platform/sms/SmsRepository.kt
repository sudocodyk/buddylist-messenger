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

    /** Most recent SMS threads (newest first), scanning at most [maxRows] messages. */
    fun threads(maxThreads: Int = 300, maxRows: Int = 6000): List<SmsThread> {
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

    /** Messages in a thread, oldest first. */
    fun messages(threadId: Long, limit: Int = 300): List<SmsMessage> {
        if (!canRead()) return emptyList()
        val out = ArrayList<SmsMessage>()
        runCatching {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
                Telephony.Sms.THREAD_ID + "=?", arrayOf(threadId.toString()), Telephony.Sms.DEFAULT_SORT_ORDER,
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out += SmsMessage(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), c.getInt(5))
                }
            }
        }
        return out.asReversed().toList()
    }

    fun markRead(threadId: Long) {
        if (roleState() != SmsRoleState.DEFAULT) return
        runCatching {
            val v = ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) }
            resolver.update(Telephony.Sms.CONTENT_URI, v, Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.READ + "=0", arrayOf(threadId.toString()))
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
            }
            resolver.insert(Telephony.Sms.Outbox.CONTENT_URI, v)
        }.getOrNull() else null
        val sent = ArrayList<PendingIntent>()
        for (i in parts.indices) {
            val intent = Intent(context, SmsStatusReceiver::class.java)
                .setAction(SmsStatusReceiver.ACTION_SENT)
                .putExtra(SmsStatusReceiver.EXTRA_URI, uri?.toString())
                .putExtra(SmsStatusReceiver.EXTRA_PART, i)
                .putExtra(SmsStatusReceiver.EXTRA_PARTS, parts.size)
            sent += PendingIntent.getBroadcast(context, (System.nanoTime() and 0x7FFFFFF).toInt() + i, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        try {
            if (parts.size <= 1) sm.sendTextMessage(address, null, text, sent.firstOrNull(), null)
            else sm.sendMultipartTextMessage(address, null, parts, sent, null)
        } catch (e: Exception) {
            uri?.let { markType(it, Telephony.Sms.MESSAGE_TYPE_FAILED) }
            throw e
        }
        SmsEvents.pulse()
    }

    fun markType(uri: Uri, type: Int) {
        runCatching { resolver.update(uri, ContentValues().apply { put(Telephony.Sms.TYPE, type) }, null, null) }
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
