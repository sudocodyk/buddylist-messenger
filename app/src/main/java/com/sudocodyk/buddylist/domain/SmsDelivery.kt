package com.sudocodyk.buddylist.domain

/** Delivery report / stuck outbox rules for outgoing SMS (values follow Telephony.Sms.STATUS_*). */
object SmsDelivery {
    const val STATUS_NONE = -1
    const val STATUS_COMPLETE = 0
    const val STATUS_PENDING = 32
    const val STATUS_FAILED = 64

    const val TYPE_INBOX = 1
    const val TYPE_SENT = 2
    const val TYPE_OUTBOX = 4
    const val TYPE_FAILED = 5
    const val TYPE_QUEUED = 6

    /** An outbox row older than this with no sent report is treated as failed (so it can be retried). */
    const val STALE_OUTBOX_MS = 5 * 60_000L

    /**
     * Maps the TP-Status of a delivery report to a Telephony.Sms status.
     * GSM (3GPP, TS 23.040 9.2.3.15): 0x00-0x1F done, 0x20-0x3F still trying, 0x40+ failed.
     * CDMA (3GPP2): SmsMessage.getStatus() carries the error class in bits 24-25
     * (0 none, 2 temporary, 3 permanent).
     */
    fun fromReport(tpStatus: Int, format3gpp2: Boolean): Int {
        if (format3gpp2) {
            return when ((tpStatus shr 24) and 0x03) {
                0 -> STATUS_COMPLETE
                2 -> STATUS_PENDING
                else -> STATUS_FAILED
            }
        }
        return when {
            tpStatus < 0 -> STATUS_NONE
            tpStatus < 0x20 -> STATUS_COMPLETE
            tpStatus < 0x40 -> STATUS_PENDING
            else -> STATUS_FAILED
        }
    }

    /** True when an outgoing row has been waiting too long for the radio's sent report. */
    fun isStaleOutbox(type: Int, dateMillis: Long, now: Long, timeoutMs: Long = STALE_OUTBOX_MS): Boolean =
        (type == TYPE_OUTBOX || type == TYPE_QUEUED) && dateMillis > 0 && now - dateMillis >= timeoutMs

    /**
     * A multipart text is SENT only once every part reported OK; any failed part fails it.
     * [okParts] is the set of part indexes that reported OK so far.
     */
    fun multipartType(okParts: Set<Int>, failed: Boolean, partCount: Int): Int? = when {
        failed -> TYPE_FAILED
        partCount <= 0 -> null
        (0 until partCount).all { it in okParts } -> TYPE_SENT
        else -> null
    }
}

/** Paging for long SMS/MMS threads: start with the newest [FIRST_PAGE], then load earlier in steps. */
object SmsPaging {
    const val FIRST_PAGE = 300
    const val STEP = 300

    fun nextLimit(current: Int): Int = (current.coerceAtLeast(FIRST_PAGE)).let { if (it > Int.MAX_VALUE - STEP) Int.MAX_VALUE else it + STEP }

    /** The newest [limit] of two newest-first streams merged, plus whether anything older is left. */
    fun <T> newest(a: List<T>, b: List<T>, totalAvailable: Int, limit: Int, date: (T) -> Long): Pair<List<T>, Boolean> {
        val merged = (a + b).sortedByDescending(date).take(limit)
        return merged to (totalAvailable > merged.size)
    }
}
