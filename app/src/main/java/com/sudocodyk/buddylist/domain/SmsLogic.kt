package com.sudocodyk.buddylist.domain

/**
 * SMS segment maths (GSM 03.38 7-bit vs UCS-2), used for the compose-bar counter and tests.
 * Actual sending uses SmsManager.divideMessage, which applies the same carrier rules.
 */
object SmsText {
    private const val BASIC = "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞ\u001BÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"
    private const val EXT = "^{}\\[~]|€\u000C"

    fun isGsm7(text: String): Boolean = text.all { it in BASIC || it in EXT }

    private fun septets(c: Char) = if (c in EXT) 2 else 1

    /** Splits [text] into the parts a phone would send. Empty text is zero parts. */
    fun segments(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        return if (isGsm7(text)) {
            val total = text.sumOf { septets(it) }
            if (total <= 160) listOf(text) else chunk(text, 153) { septets(it) }
        } else {
            if (text.length <= 70) listOf(text) else chunkUtf16(text, 67)
        }
    }

    private fun chunk(text: String, limit: Int, cost: (Char) -> Int): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var used = 0
        for (c in text) {
            val w = cost(c)
            if (used + w > limit) { out += sb.toString(); sb.clear(); used = 0 }
            sb.append(c); used += w
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    private fun chunkUtf16(text: String, limit: Int): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            var end = minOf(i + limit, text.length)
            // Never split an emoji's surrogate pair across two parts.
            if (end < text.length && Character.isHighSurrogate(text[end - 1])) end--
            out += text.substring(i, end)
            i = end
        }
        return out
    }

    /** "42/160" for one part, "3 SMS · 12 left" style once it spills over. */
    fun counter(text: String): String {
        val parts = segments(text)
        val gsm = isGsm7(text)
        if (parts.size <= 1) {
            val used = if (gsm) text.sumOf { septets(it) } else text.length
            return "$used/${if (gsm) 160 else 70}"
        }
        val per = if (gsm) 153 else 67
        val lastUsed = if (gsm) parts.last().sumOf { septets(it) } else parts.last().length
        return "${parts.size} SMS · ${per - lastUsed} left"
    }
}

/** Whether this app holds Android's default-SMS role. */
enum class SmsRoleState { DEFAULT, NOT_DEFAULT, UNAVAILABLE }

object SmsRole {
    fun resolve(hasTelephony: Boolean, roleAvailable: Boolean, roleHeld: Boolean): SmsRoleState = when {
        !hasTelephony || !roleAvailable -> SmsRoleState.UNAVAILABLE
        roleHeld -> SmsRoleState.DEFAULT
        else -> SmsRoleState.NOT_DEFAULT
    }

    /** The "Set as Default SMS App" banner shows only while we could be default but are not. */
    fun showBanner(state: SmsRoleState): Boolean = state == SmsRoleState.NOT_DEFAULT

    /** Only the default SMS app may (and must) write messages into Telephony.Sms itself. */
    fun mustWriteProvider(state: SmsRoleState): Boolean = state == SmsRoleState.DEFAULT

    fun label(state: SmsRoleState): String = when (state) {
        SmsRoleState.DEFAULT -> "Buddy List is your default SMS app"
        SmsRoleState.NOT_DEFAULT -> "Not your default SMS app yet"
        SmsRoleState.UNAVAILABLE -> "SMS isn't available on this device"
    }
}

/** Park "away" statuses. Display-only: never sent to anyone. */
object ParkStatus {
    val AVAILABLE = AwayMessage("Available", "")
    val PRESETS = listOf(
        AVAILABLE,
        AwayMessage("At Magic Kingdom", "At Magic Kingdom"),
        AwayMessage("At EPCOT", "At EPCOT"),
        AwayMessage("At Hollywood Studios", "At Hollywood Studios"),
        AwayMessage("At Animal Kingdom", "At Animal Kingdom"),
        AwayMessage("In Line for Space Mountain", "In Line for Space Mountain"),
        AwayMessage("At the Yacht Club", "At the Yacht Club"),
    )

    fun isAvailable(a: AwayMessage?) = a == null || a.label == AVAILABLE.label

    fun shown(a: AwayMessage?): String = if (isAvailable(a)) AVAILABLE.label else a!!.label
}

/**
 * Away statuses are shown on Cody's own screen only. These two functions are the single place
 * outgoing text is decided, so a status can never leak into a message or an auto-reply.
 */
object AwayPolicy {
    /** What actually gets sent when Cody presses Send: exactly what he typed. */
    fun outgoingText(typed: String, @Suppress("UNUSED_PARAMETER") away: AwayMessage?): String = typed.trimEnd()

    /** Auto-replies are never sent, whatever the status. */
    fun autoReply(@Suppress("UNUSED_PARAMETER") incomingText: String, @Suppress("UNUSED_PARAMETER") away: AwayMessage?): String? = null
}
