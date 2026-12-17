package com.sudocodyk.buddylist.domain

/**
 * Turns a downloaded M-Retrieve.conf into the rows a default SMS app writes to Android's MMS
 * provider (Telephony.Mms inbox row, its addr rows and its part rows). Pure so it can be unit tested;
 * platform/sms/MmsStore converts these maps to ContentValues.
 */
object MmsPersist {
    data class PartRow(val values: Map<String, Any?>, /** Binary payload written to the part's file, null for text/SMIL. */ val data: ByteArray?) {
        override fun equals(other: Any?) = other is PartRow && values == other.values && (data?.contentEquals(other.data ?: ByteArray(0)) ?: (other.data == null))
        override fun hashCode() = values.hashCode()
    }

    data class Plan(
        /** Everyone in the conversation except this phone (for Telephony.Threads.getOrCreateThreadId). */
        val participants: List<String>,
        val sender: String?,
        val pdu: Map<String, Any?>,
        val addrs: List<Map<String, Any?>>,
        val parts: List<PartRow>,
        val snippet: String,
        val text: String,
    ) {
        val isGroup: Boolean get() = participants.size > 1
    }

    const val MSG_BOX_INBOX = 1
    const val M_TYPE_RETRIEVE_CONF = 132

    fun plan(
        conf: MmsPdu.Retrieved,
        notification: MmsPdu.Notification?,
        subId: Int,
        selfNumbers: Collection<String>,
        nowMillis: Long,
    ): Plan {
        val from = conf.from ?: notification?.from
        val participants = MmsRecipients.participants(from, conf.to, conf.cc, selfNumbers)
        val subject = conf.subject ?: notification?.subject
        val sentSec = if (conf.dateSeconds > 0) conf.dateSeconds else nowMillis / 1000
        val media = conf.mediaParts
        val pdu = linkedMapOf<String, Any?>(
            "date" to nowMillis / 1000,           // received time, like SMS rows (seconds for MMS)
            "date_sent" to sentSec,
            "msg_box" to MSG_BOX_INBOX,
            "read" to 0,
            "seen" to 0,
            "m_type" to M_TYPE_RETRIEVE_CONF,
            "v" to (if (conf.version > 0) conf.version else 0x12),
            "ct_t" to conf.contentType,
            "m_id" to conf.messageId,
            "tr_id" to (conf.transactionId ?: notification?.transactionId),
            "ct_l" to notification?.contentLocation,
            "m_cls" to (notification?.messageClass ?: "personal"),
            "m_size" to (notification?.messageSize?.takeIf { it > 0 } ?: conf.parts.sumOf { it.data.size.toLong() }),
            "exp" to notification?.expirySeconds,
            "retr_st" to conf.retrieveStatus,
            "text_only" to (if (media.isEmpty()) 1 else 0),
        )
        if (!subject.isNullOrBlank()) { pdu["sub"] = subject; pdu["sub_cs"] = MmsPdu.CHARSET_UTF8 }
        if (subId >= 0) pdu["sub_id"] = subId

        val addrs = ArrayList<Map<String, Any?>>()
        fun addr(a: String, type: Int) { if (a.isNotBlank()) addrs += linkedMapOf("address" to a, "type" to type, "charset" to MmsPdu.CHARSET_UTF8) }
        addr(from ?: "insert-address-token", MmsPdu.ADDR_FROM)
        conf.to.forEach { addr(it, MmsPdu.ADDR_TO) }
        conf.cc.forEach { addr(it, MmsPdu.ADDR_CC) }

        val parts = conf.parts.mapIndexed { i, p ->
            val v = linkedMapOf<String, Any?>(
                "seq" to (if (p.isSmil) -1 else i),
                "ct" to p.contentType.lowercase(),
                "name" to p.name,
                "fn" to p.fileName,
                "cid" to p.contentId?.let { if (it.startsWith("<")) it else "<$it>" },
                "cl" to (p.contentLocation ?: p.fileName),
            )
            if (p.isText || p.isSmil) {
                v["chset"] = MmsPdu.CHARSET_UTF8   // stored as decoded UTF-8 text
                v["text"] = p.text()
                PartRow(v, null)
            } else {
                p.charset?.let { v["chset"] = it }
                PartRow(v, p.data)
            }
        }
        val text = conf.text
        return Plan(
            participants = participants, sender = from, pdu = pdu, addrs = addrs, parts = parts,
            snippet = MmsRecipients.snippet(text, subject, media.map { it.contentType }), text = text,
        )
    }
}

/** A downloaded-or-not MMS we were told about, kept until it's in the provider (so a failed download can be retried). */
data class PendingMms(
    val transactionId: String,
    val contentLocation: String,
    val from: String?,
    val subject: String?,
    val messageClass: String?,
    val messageSize: Long,
    val expirySeconds: Long?,
    val expiryRelative: Boolean,
    val subId: Int,
    val receivedAt: Long,
    val attempts: Int = 0,
    val lastAttemptAt: Long = 0,
) {
    fun notification(): MmsPdu.Notification = MmsPdu.Notification(
        transactionId, contentLocation, from, subject, messageClass, messageSize, expirySeconds, expiryRelative, 0x12,
    )

    /** Absolute expiry in millis, if the carrier gave one. */
    val expiresAt: Long? get() = expirySeconds?.let { if (expiryRelative) receivedAt + it * 1000 else it * 1000 }

    companion object {
        const val MAX_ATTEMPTS = 6

        fun from(n: MmsPdu.Notification, subId: Int, now: Long) = PendingMms(
            n.transactionId, n.contentLocation, n.from, n.subject, n.messageClass, n.messageSize, n.expirySeconds, n.expiryRelative, subId, now,
        )
    }
}

object MmsRetry {
    /** Back-off between automatic download attempts: 30 s, 2 min, 10 min, 30 min, then hourly. */
    fun delayAfter(attempts: Int): Long = when (attempts) {
        0 -> 0L
        1 -> 30_000L
        2 -> 2 * 60_000L
        3 -> 10 * 60_000L
        4 -> 30 * 60_000L
        else -> 60 * 60_000L
    }

    /** Whether a pending MMS should be tried again now. [force] = Cody tapped "try again". */
    fun shouldRetry(p: PendingMms, now: Long, force: Boolean = false): Boolean {
        val exp = p.expiresAt
        if (exp != null && now > exp) return false
        if (force) return true
        if (p.attempts >= PendingMms.MAX_ATTEMPTS) return false
        return now - p.lastAttemptAt >= delayAfter(p.attempts)
    }

    fun expired(p: PendingMms, now: Long): Boolean = p.expiresAt?.let { now > it } ?: (now - p.receivedAt > 7L * 24 * 3600_000)
}
