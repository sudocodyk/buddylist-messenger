package com.sudocodyk.buddylist.domain

import com.sudocodyk.buddylist.data.Chat
import com.sudocodyk.buddylist.data.Message

/** Chat service helpers and human-readable BlueBubbles / Apple send errors. */
object SendDiagnostics {
    /** "iMessage;-;+1555" -> "iMessage"; "new:+1555" -> "new". */
    fun serviceOf(chatGuid: String?): String {
        if (chatGuid.isNullOrBlank()) return "unknown"
        if (chatGuid.startsWith("new:")) return "new"
        return chatGuid.substringBefore(';').ifBlank { "unknown" }
    }

    /** True for chats that deliver as iMessage: "iMessage;-;" and the "any;-;" prefix some Macs use. */
    fun isImessageService(chatGuid: String?): Boolean {
        val s = serviceOf(chatGuid).lowercase()
        return s == "imessage" || s == "any"
    }

    fun isSmsService(chatGuid: String?): Boolean = serviceOf(chatGuid).equals("SMS", ignoreCase = true)

    /** Higher = better choice for sending an iMessage. */
    fun serviceRank(chatGuid: String): Int = when {
        isImessageService(chatGuid) -> 3
        serviceOf(chatGuid).equals("RCS", ignoreCase = true) -> 2
        isSmsService(chatGuid) -> 1
        else -> 2
    }

    /** Picks the chat to send an iMessage through: iMessage/any first, then the most recent. */
    fun preferredChat(candidates: List<Chat>): Chat? =
        candidates.maxWithOrNull(compareBy<Chat> { serviceRank(it.guid) }.thenBy { it.lastActivity })

    /** Apple chat.db message.error codes (as shown by the official BlueBubbles app). */
    fun appleErrorText(code: Int): String = when (code) {
        0 -> "No error"
        1, 4 -> "The message couldn't be delivered (code $code)."
        3 -> "The message couldn't be sent because the connection to iMessage failed (code 3)."
        6 -> "The message couldn't be sent (code 6)."
        22 -> "iMessage couldn't deliver this message. The recipient may not be reachable on iMessage (code 22)."
        33 -> "iMessage isn't signed in or couldn't be reached on the Mac (code 33). Check Messages on the Mac."
        else -> "iMessage reported an error (code $code)."
    }

    /** A BlueBubbles message that is ours and carries an Apple error never reached the recipient. */
    fun failedOnServer(m: Message): Boolean =
        m.isFromMe && m.error != 0 && !m.guid.startsWith(UnifiedTranscript.SMS_PREFIX) && !m.guid.startsWith(UnifiedTranscript.MMS_PREFIX)

    fun isFailed(m: Message): Boolean = m.localState == Message.LocalState.FAILED || failedOnServer(m)

    /** Red inline label shown under a failed outgoing bubble. */
    fun failureLabel(m: Message): String =
        if (m.error != 0) "! Not delivered (code ${m.error}) · Tap to retry"
        else "! Not delivered · Tap to retry"

    /** Human-readable explanation for a failed message (used in tap-to-retry dialog). */
    fun failureDetail(m: Message): String? =
        m.localError?.takeIf { it.isNotBlank() }
            ?: if (m.error != 0) appleErrorText(m.error) + "\n\n" + describeTarget(m.chatGuid, null) else null

    /** Short label for a chat, safe to show (no password involved). */
    fun describeTarget(chatGuid: String?, method: String?): String = buildString {
        append("Sent via BlueBubbles to ")
        append(chatGuid ?: "unknown chat")
        if (!method.isNullOrBlank()) append(" (method: ").append(method).append(")")
    }
}
