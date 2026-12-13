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

enum class SectionKind { GROUP, CHAT_ROOMS, OFFLINE }

data class BuddySection(
    val key: String,
    val title: String,
    val kind: SectionKind,
    val members: List<Buddy>,
    val online: Int,
    val total: Int,
) {
    val header: String get() = if (kind == SectionKind.OFFLINE) "$title ($total)" else "$title ($online/$total)"
}

/**
 * iMessage has no presence, so we derive AIM-style presence from activity:
 *  - Online  = the buddy messaged you within [Settings.onlineMinutes]
 *  - Away    = within [Settings.awayHours] (shown greyed with an idle time)
 *  - Offline = everything else
 */
object BuddyLogic {
    const val RECENT = "Recent Buddies"
    const val CHAT_ROOMS = "Chat Rooms"
    const val OFFLINE = "Offline"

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
        return if (digits.length > 10) digits.takeLast(10) else digits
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

    private val onlineOrder = compareBy<Buddy>({ it.presence.ordinal }, { it.screenName.lowercase() })

    /** The "Online" tab: each group shows who's on, then Chat Rooms, then everyone Offline. */
    fun onlineSections(buddies: List<Buddy>, local: LocalData): List<BuddySection> {
        val out = ArrayList<BuddySection>()
        for (g in local.groups + RECENT) {
            val all = buddies.filter { !it.isGroupChat && it.group == g }
            if (g == RECENT && all.isEmpty()) continue
            val on = all.filter { it.presence != Presence.OFFLINE }.sortedWith(onlineOrder)
            out += BuddySection(g, g, SectionKind.GROUP, on, on.size, all.size)
        }
        val rooms = buddies.filter { it.isGroupChat }
        if (rooms.isNotEmpty()) {
            val active = rooms.filter { it.presence != Presence.OFFLINE }.sortedByDescending { it.lastActivity }
            out += BuddySection(CHAT_ROOMS, CHAT_ROOMS, SectionKind.CHAT_ROOMS, active, active.size, rooms.size)
        }
        val off = buddies.filter { it.presence == Presence.OFFLINE }.sortedByDescending { it.lastActivity }
        out += BuddySection(OFFLINE, OFFLINE, SectionKind.OFFLINE, off, 0, off.size)
        return out
    }

    /** The "List Setup" tab: every buddy in its group regardless of presence. */
    fun setupSections(buddies: List<Buddy>, local: LocalData): List<BuddySection> {
        val out = ArrayList<BuddySection>()
        for (g in local.groups + RECENT) {
            val all = buddies.filter { !it.isGroupChat && it.group == g }.sortedByDescending { it.lastActivity }
            if (g == RECENT && all.isEmpty()) continue
            out += BuddySection(g, g, SectionKind.GROUP, all, all.count { it.presence != Presence.OFFLINE }, all.size)
        }
        val rooms = buddies.filter { it.isGroupChat }.sortedByDescending { it.lastActivity }
        if (rooms.isNotEmpty()) out += BuddySection(CHAT_ROOMS, CHAT_ROOMS, SectionKind.CHAT_ROOMS, rooms, rooms.count { it.presence != Presence.OFFLINE }, rooms.size)
        return out
    }

    /** True when new activity after a quiet spell should count as the buddy "signing on". */
    fun isSignOn(previousIncoming: Long?, newIncoming: Long, onlineMinutes: Int): Boolean =
        previousIncoming == null || newIncoming - previousIncoming >= onlineMinutes * 60_000L
}
