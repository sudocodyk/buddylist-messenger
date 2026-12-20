package com.sudocodyk.buddylist.domain

import com.sudocodyk.buddylist.data.Attachment
import com.sudocodyk.buddylist.data.Message
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class TapbackBadge(
    val symbol: String,
    val fromMe: Boolean,
    val count: Int = 1,
)

sealed class TranscriptLine {
    abstract val key: String

    data class DateSeparator(override val key: String, val label: String) : TranscriptLine()

    data class Im(
        override val key: String,
        val message: Message,
        val sender: String,
        val fromMe: Boolean,
        val senderIndex: Int, // for colouring different people in group chats
        val text: String,
        val attachments: List<Attachment>,
        val edited: Boolean,
        val tapbacks: List<TapbackBadge> = emptyList(),
    ) : TranscriptLine()

    /** Reactions, group renames, unsends. */
    data class Notice(
        override val key: String,
        val text: String,
        val time: Long,
        val isTapbackNotice: Boolean = false,
    ) : TranscriptLine()
}

object Transcript {
    private val REACTION_CODES = mapOf(
        "2000" to "love", "2001" to "like", "2002" to "dislike", "2003" to "laugh", "2004" to "emphasize", "2005" to "question",
        "3000" to "-love", "3001" to "-like", "3002" to "-dislike", "3003" to "-laugh", "3004" to "-emphasize", "3005" to "-question",
    )

    fun tapbackSymbol(type: String, emoji: String?): Pair<String, Boolean>? {
        val t = REACTION_CODES[type] ?: type.lowercase()
        return when (t) {
            "love" -> "❤️" to true
            "like" -> "👍" to true
            "dislike" -> "👎" to true
            "laugh" -> "😂" to true
            "emphasize" -> "!!" to true
            "question" -> "?" to true
            "2006", "emoji" -> (emoji?.takeIf { it.isNotBlank() } ?: "👍") to true
            "-love" -> "❤️" to false
            "-like" -> "👍" to false
            "-dislike" -> "👎" to false
            "-laugh" -> "😂" to false
            "-emphasize" -> "!!" to false
            "-question" -> "?" to false
            "3006", "-emoji" -> (emoji?.takeIf { it.isNotBlank() } ?: "👍") to false
            else -> null
        }
    }

    fun reactionVerb(type: String, emoji: String?): String {
        val t = REACTION_CODES[type] ?: type.lowercase()
        return when (t) {
            "love" -> "loved"
            "like" -> "liked"
            "dislike" -> "disliked"
            "laugh" -> "laughed at"
            "emphasize" -> "emphasized"
            "question" -> "questioned"
            "-love" -> "removed a heart from"
            "-like" -> "removed a like from"
            "-dislike" -> "removed a dislike from"
            "-laugh" -> "removed a laugh from"
            "-emphasize" -> "removed an exclamation from"
            "-question" -> "removed a question mark from"
            "2006", "emoji" -> ("reacted " + (emoji ?: "") + " to").replace("  ", " ")
            "3006", "-emoji" -> "removed a reaction from"
            "2007", "sticker" -> "put a sticker on"
            "3007", "-sticker" -> "removed a sticker from"
            else -> "reacted to"
        }
    }

    /** "p:0/GUID" and "bp:GUID" both point at GUID. */
    fun targetGuid(associated: String): String = associated.substringAfter('/').removePrefix("bp:")

    fun quote(text: String, max: Int = 40): String {
        val t = text.replace('\n', ' ').trim()
        return if (t.length > max) t.take(max - 1).trimEnd() + "…" else t
    }

    fun groupEventText(m: Message): String = when (m.itemType) {
        1 -> if (m.groupActionType == 1) "removed someone from the conversation" else "added someone to the conversation"
        2 -> m.groupTitle?.let { "named the conversation “" + it + "”" } ?: "removed the conversation name"
        3 -> if (m.groupActionType == 0) "left the conversation" else "changed the group photo"
        else -> "updated the conversation"
    }

    fun dayLabel(ts: Long): String = SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.US).format(Date(ts))

    fun timeLabel(ts: Long): String = SimpleDateFormat("h:mm:ss a", Locale.US).format(Date(ts))

    fun shortTime(ts: Long): String = SimpleDateFormat("h:mm a", Locale.US).format(Date(ts))

    private fun dayKey(ts: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

    /**
     * Builds transcript lines from messages sorted oldest-first, attaching active iMessage tapbacks
     * directly onto their target bubbles for v2 floating-tapback rendering.
     */
    fun build(messages: List<Message>, myName: String, nameFor: (String?) -> String): List<TranscriptLine> {
        val clean = MessageDeduplicator.deduplicateDisplay(messages)
        val byGuid = clean.associateBy { it.guid }
        val tapbacksByTarget = HashMap<String, LinkedHashMap<String, Pair<String, Boolean>>>()
        for (m in clean) {
            if (m.isReaction && m.associatedMessageGuid != null && m.associatedMessageType != null) {
                val parsed = tapbackSymbol(m.associatedMessageType, m.associatedMessageEmoji) ?: continue
                val target = targetGuid(m.associatedMessageGuid)
                val senderKey = if (m.isFromMe) "__me__" else (m.handleAddress ?: "other")
                val map = tapbacksByTarget.getOrPut(target) { LinkedHashMap() }
                if (parsed.second) map[senderKey] = parsed.first to m.isFromMe
                else map.remove(senderKey)
            }
        }

        val senderOrder = LinkedHashMap<String, Int>()
        val out = ArrayList<TranscriptLine>(clean.size + 8)
        var lastDay = -1
        for (m in clean) {
            if (m.dateCreated > 0) {
                val d = dayKey(m.dateCreated)
                if (d != lastDay) {
                    out += TranscriptLine.DateSeparator("day-" + d, dayLabel(m.dateCreated))
                    lastDay = d
                }
            }
            val who = if (m.isFromMe) myName else nameFor(m.handleAddress)
            when {
                m.isReaction -> {
                    val target = byGuid[targetGuid(m.associatedMessageGuid!!)]
                    val what = target?.let { t ->
                        val tt = t.cleanText
                        when {
                            tt.isNotEmpty() -> "“" + quote(tt) + "”"
                            t.attachments.any { it.isImage } -> "a picture"
                            t.attachments.isNotEmpty() -> "an attachment"
                            else -> "a message"
                        }
                    } ?: "a message"
                    out += TranscriptLine.Notice(
                        key = m.guid,
                        text = who + " " + reactionVerb(m.associatedMessageType!!, m.associatedMessageEmoji) + " " + what,
                        time = m.dateCreated,
                        isTapbackNotice = target != null,
                    )
                }
                m.isGroupEvent -> out += TranscriptLine.Notice(m.guid, who + " " + groupEventText(m), m.dateCreated)
                m.isUnsent && m.cleanText.isEmpty() -> out += TranscriptLine.Notice(m.guid, who + " unsent a message", m.dateCreated)
                else -> {
                    val visible = m.attachments.filter { !it.hideAttachment }
                    var text = m.cleanText
                    if (!m.subject.isNullOrBlank()) text = if (text.isEmpty()) m.subject else m.subject + " — " + text
                    if (text.isEmpty() && visible.isEmpty()) {
                        text = if (m.balloonBundleId != null) "[iMessage app content]" else continue
                    }
                    val idx = if (m.isFromMe) -1 else senderOrder.getOrPut(m.handleAddress ?: "?") { senderOrder.size }
                    val badges = tapbacksByTarget[m.guid]?.values
                        ?.groupBy { it.first }
                        ?.map { (sym, entries) -> TapbackBadge(sym, entries.any { it.second }, entries.size) }
                        .orEmpty()
                    out += TranscriptLine.Im(m.guid, m, who, m.isFromMe, idx, text, visible, m.isEdited, badges)
                }
            }
        }
        return out
    }

    /** AIM away-message placeholders: %n buddy's screen name, %d date, %t time. */
    fun expandAway(text: String, buddyName: String, now: Long): String = text
        .replace("%n", buddyName)
        .replace("%d", SimpleDateFormat("M/d/yyyy", Locale.US).format(Date(now)))
        .replace("%t", SimpleDateFormat("h:mm:ss a", Locale.US).format(Date(now)))
}
