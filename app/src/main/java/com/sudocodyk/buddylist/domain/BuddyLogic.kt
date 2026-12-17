package com.sudocodyk.buddylist.domain

import com.sudocodyk.buddylist.data.Chat

enum class Presence { ONLINE, AWAY, OFFLINE }

data class Buddy(
    val chatGuid: String,
    val screenName: String,
    val realName: String,
    val addresses: List<String>,
    val isGroupChat: Boolean,
    val lastIncoming: Long?,
    val lastActivity: Long,
    val presence: Presence,
    val idleMinutes: Long?,
    val unread: Int,
    val group: String,
    val preview: String,
)

/**
 * iMessage has no presence, so we derive AIM-style presence from activity:
 *  - Online  = the buddy messaged you within [Settings.onlineMinutes]
 *  - Away    = within [Settings.awayHours] (shown greyed with an idle time)
 *  - Offline = everything else
 */
object BuddyLogic {
    const val RECENT = "Recent Buddies"
    const val CHAT_ROOMS = "Chat Rooms"

    fun presence(lastIncoming: Long?, now: Long, onlineMinutes: Int, awayHours: Int): Presence {
        if (lastIncoming == null || lastIncoming <= 0) return Presence.OFFLINE
        val age = now - lastIncoming
        return when {
            age < onlineMinutes * 60_000L -> Presence.ONLINE
            age < awayHours * 3_600_000L -> Presence.AWAY
            else -> Presence.OFFLINE
        }
    }

    /** "Jenny Smith" -> "JennySmith"; AIM screen names were letters and digits, max 16. */
    fun squash(name: String): String {
        val s = name.filter { it.isLetterOrDigit() }
        return s.take(16).ifEmpty { "Buddy" }
    }

    fun normalizeAddress(a: String): String {
        val t = a.trim()
        if (t.contains('@')) return t.lowercase()
        val digits = t.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        // Same rules as AddressKey: only +1 numbers collapse to 10 digits; other countries keep their code.
        return AddressKey.phoneKey(t, digits)
    }

    fun prettyAddress(a: String): String {
        if (a.contains('@')) return a
        val d = a.filter { it.isDigit() }
        val ten = if (d.length == 11 && d.startsWith("1")) d.drop(1) else d
        return if (ten.length == 10) "(${ten.substring(0, 3)}) ${ten.substring(3, 6)}-${ten.substring(6)}" else a
    }

    /** Screen name for an address with no alias: contact name squashed, else digits / email user. */
    fun defaultScreenName(address: String, contactName: String?): String = when {
        !contactName.isNullOrBlank() -> squash(contactName)
        address.contains('@') -> squash(address.substringBefore('@'))
        else -> normalizeAddress(address).ifEmpty { "Buddy" }
    }

    fun idleLabel(minutes: Long): String = when {
        minutes < 60 -> "${minutes}m"
        minutes < 60 * 24 -> "${minutes / 60}h" + (if (minutes % 60 >= 1 && minutes < 600) " ${minutes % 60}m" else "")
        else -> "${minutes / (60 * 24)}d"
    }

    fun buildBuddies(
        chats: Collection<Chat>,
        contactName: (String) -> String?,
        lastIncoming: Map<String, Long>,
        unread: Map<String, Int>,
        local: LocalData,
        now: Long,
        preview: (Chat) -> String = { "" },
    ): List<Buddy> = chats.filter { !it.isArchived }.map { chat ->
        val inc = lastIncoming[chat.guid]
        val pres = presence(inc, now, local.settings.onlineMinutes, local.settings.awayHours)
        val addrs = chat.participants.map { it.address }
        val alias = local.aliases[chat.guid]?.takeIf { it.isNotBlank() }
        val realName: String
        val sn: String
        if (chat.isGroup) {
            val names = addrs.map { a -> contactName(a)?.substringBefore(' ') ?: prettyAddress(a) }
            realName = chat.displayName?.takeIf { it.isNotBlank() } ?: when {
                names.isEmpty() -> "Group Chat"
                names.size <= 3 -> names.joinToString(", ")
                else -> names.take(2).joinToString(", ") + " & ${names.size - 2} more"
            }
            sn = alias ?: realName
        } else {
            val a = addrs.firstOrNull() ?: chat.chatIdentifier ?: chat.guid.substringAfterLast(';')
            val cn = contactName(a)
            realName = cn ?: prettyAddress(a)
            sn = alias ?: defaultScreenName(a, cn)
        }
        Buddy(
            chatGuid = chat.guid,
            screenName = sn,
            realName = realName,
            addresses = addrs.ifEmpty { listOfNotNull(chat.chatIdentifier) },
            isGroupChat = chat.isGroup,
            lastIncoming = inc,
            lastActivity = chat.lastActivity,
            presence = pres,
            idleMinutes = if (pres == Presence.AWAY && inc != null) (now - inc) / 60_000L else null,
            unread = unread[chat.guid] ?: 0,
            group = if (chat.isGroup) CHAT_ROOMS else local.assignments[chat.guid]?.takeIf { it in local.groups } ?: RECENT,
            preview = preview(chat),
        )
    }

    // The old "Online" / "List Setup" section builders lived here. The Online one ended with an
    // "Offline" group holding every chat the server returned (up to 1,000), which was the giant list
    // at the bottom of the Buddy List. The home screen is now built by BuddyHomeBuilder: saved
    // buddies plus at most 10 recent chats.

    /** True when new activity after a quiet spell should count as the buddy "signing on". */
    fun isSignOn(previousIncoming: Long?, newIncoming: Long, onlineMinutes: Int): Boolean =
        previousIncoming == null || newIncoming - previousIncoming >= onlineMinutes * 60_000L
}
