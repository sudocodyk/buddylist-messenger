package com.sudocodyk.buddylist.domain

import com.sudocodyk.buddylist.data.Chat

/** An Android SMS thread as read from Telephony.Sms. */
data class SmsThread(
    val threadId: Long,
    val address: String,
    val snippet: String,
    val date: Long,
    val unread: Int = 0,
    val lastFromMe: Boolean = false,
    /** Everyone in the thread except this phone, when known (MMS). More than one means a group text. */
    val recipients: List<String> = emptyList(),
) {
    val isGroup: Boolean get() = recipients.distinctBy { AddressKey.of(it) }.size > 1
}

/** A picture / video / file inside an MMS, stored in the Telephony MMS provider (content://mms/part/<id>). */
data class SmsAttachment(
    val uri: String,
    val mimeType: String,
    val name: String?,
)

/** One Android SMS row. type follows Telephony.Sms.MESSAGE_TYPE_* (1 inbox, 2 sent, 4 outbox, 5 failed, 6 queued). */
data class SmsMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val type: Int,
    /** Telephony.Sms.STATUS (delivery report): -1 none, 0 delivered, 32 pending, 64 failed. */
    val status: Int = -1,
    /** True for an MMS (picture / group message) row from Telephony.Mms. */
    val isMms: Boolean = false,
    val subject: String? = null,
    val attachments: List<SmsAttachment> = emptyList(),
) {
    val isFromMe: Boolean get() = type != 1
    val failed: Boolean get() = type == 5
    val pending: Boolean get() = type == 4 || type == 6
    val delivered: Boolean get() = isFromMe && !isMms && status == 0
}

/** A person (or group) Cody talks to, merged across iMessage (BlueBubbles) and Android SMS. */
data class Conversation(
    /** Address key for 1:1 conversations, "bb:<guid>" for iMessage groups. */
    val key: String,
    val title: String,
    /** Best address to reach this person (null for groups). */
    val address: String?,
    val imessageGuid: String?,
    val smsThreadId: Long?,
    val lastActivity: Long,
    val preview: String,
    val unread: Int,
    val isGroup: Boolean,
    /** Every 1:1 BlueBubbles chat for this person (iMessage/any, SMS, RCS...), so history can be merged. */
    val bbGuids: List<String> = emptyList(),
) {
    val channels: Set<Channel>
        get() = buildSet {
            if (imessageGuid != null) add(Channel.IMESSAGE)
            if (smsThreadId != null) add(Channel.SMS)
        }
}

object ConversationMerge {
    fun groupKey(guid: String) = "bb:" + guid
    fun smsGroupKey(threadId: Long) = "smsgroup:" + threadId

    /**
     * Merges BlueBubbles chats and SMS threads by normalised address. A 1:1 iMessage chat and an
     * SMS thread with the same number become one conversation with both channels.
     */
    fun merge(
        chats: Collection<Chat>,
        sms: Collection<SmsThread>,
        contactName: (String) -> String?,
        bbUnread: Map<String, Int> = emptyMap(),
        bbPreview: (Chat) -> String = { it.lastMessage?.cleanText.orEmpty() },
    ): List<Conversation> {
        val byKey = LinkedHashMap<String, Conversation>()
        val bestChatActivity = HashMap<String, Long>()
        for (c in chats) {
            if (c.isArchived) continue
            if (c.isGroup) {
                val k = groupKey(c.guid)
                val names = c.participants.map { p -> contactName(p.address)?.substringBefore(' ') ?: BuddyLogic.prettyAddress(p.address) }
                val title = c.displayName?.takeIf { it.isNotBlank() } ?: when {
                    names.isEmpty() -> "Group Chat"
                    names.size <= 3 -> names.joinToString(", ")
                    else -> names.take(2).joinToString(", ") + " & ${names.size - 2} more"
                }
                byKey[k] = Conversation(k, title, null, c.guid, null, c.lastActivity, bbPreview(c), bbUnread[c.guid] ?: 0, true, listOf(c.guid))
                continue
            }
            val addr = c.participants.firstOrNull()?.address ?: c.chatIdentifier ?: c.guid.substringAfterLast(';')
            val k = AddressKey.of(addr)
            if (k.isEmpty()) continue
            val prev = byKey[k]
            val guids = ((prev?.bbGuids ?: emptyList()) + c.guid).distinct()
            // The chat we send through: an iMessage (or "any;-;") chat always beats an SMS/RCS chat on the
            // Mac, even if the SMS one has the newer last message. Within the same service, newest wins
            // (tracked separately from overall lastActivity so an SMS timestamp can't mask a newer iMessage chat).
            val prevGuid = prev?.imessageGuid
            val rank = SendDiagnostics.serviceRank(c.guid)
            val prevRank = prevGuid?.let { SendDiagnostics.serviceRank(it) } ?: Int.MIN_VALUE
            val prevBestAct = bestChatActivity[k] ?: Long.MIN_VALUE
            val takeNew = prev == null || prevGuid == null || rank > prevRank || (rank == prevRank && c.lastActivity > prevBestAct)
            val newerOverall = prev == null || c.lastActivity > prev.lastActivity
            if (takeNew) {
                bestChatActivity[k] = c.lastActivity
                val chosenAddr = if (prev != null && AddressKey.isPhone(prev.address) && !AddressKey.isPhone(addr)) prev.address else addr
                byKey[k] = Conversation(
                    key = k,
                    title = contactName(chosenAddr ?: addr) ?: BuddyLogic.prettyAddress(chosenAddr ?: addr),
                    address = chosenAddr,
                    imessageGuid = c.guid,
                    smsThreadId = prev?.smsThreadId,
                    lastActivity = maxOf(c.lastActivity, prev?.lastActivity ?: 0L),
                    preview = if (newerOverall) bbPreview(c) else prev?.preview.orEmpty(),
                    unread = (bbUnread[c.guid] ?: 0) + (prev?.unread ?: 0),
                    isGroup = false,
                    bbGuids = guids,
                )
            } else {
                byKey[k] = prev!!.copy(
                    unread = prev.unread + (bbUnread[c.guid] ?: 0),
                    lastActivity = maxOf(prev.lastActivity, c.lastActivity),
                    preview = if (newerOverall) bbPreview(c) else prev.preview,
                    bbGuids = guids,
                )
            }
        }
        for (t in sms) {
            if (t.isGroup) {
                // Group text (MMS): its own conversation, never merged into a 1:1 person.
                val k = smsGroupKey(t.threadId)
                val names = t.recipients.map { a -> contactName(a)?.substringBefore(' ') ?: BuddyLogic.prettyAddress(a) }
                val title = if (names.size <= 3) names.joinToString(", ") else names.take(2).joinToString(", ") + " & " + (names.size - 2) + " more"
                byKey[k] = Conversation(k, title.ifBlank { "Group Text" }, null, null, t.threadId, t.date, t.snippet, t.unread, true)
                continue
            }
            val k = AddressKey.of(t.address)
            if (k.isEmpty()) continue
            val prev = byKey[k]
            byKey[k] = if (prev == null) {
                Conversation(k, contactName(t.address) ?: BuddyLogic.prettyAddress(t.address), t.address, null, t.threadId, t.date, t.snippet, t.unread, false)
            } else {
                val newer = t.date > prev.lastActivity
                prev.copy(
                    smsThreadId = t.threadId,
                    lastActivity = maxOf(prev.lastActivity, t.date),
                    preview = if (newer) t.snippet else prev.preview,
                    unread = prev.unread + t.unread,
                    // Prefer the phone number as the reach address when iMessage used an email.
                    address = if (prev.address?.contains('@') == true) t.address else prev.address,
                )
            }
        }
        return byKey.values.sortedByDescending { it.lastActivity }
    }
}

/** A row on the Buddy List home screen. */
data class HomeRow(
    val rowKey: String,
    val title: String,
    val address: String?,
    val conversation: Conversation?,
    val saved: SavedBuddy?,
    val preview: String,
    val lastActivity: Long,
    val unread: Int,
) {
    val isPinned: Boolean get() = saved != null
    val channels: Set<Channel> get() = conversation?.channels?.takeIf { it.isNotEmpty() } ?: setOfNotNull(saved?.channel)
}

/** What the Buddy List home shows: Cody's saved buddies, then a small capped list of recent chats. */
data class BuddyHome(
    val myBuddies: List<HomeRow>,
    val recent: List<HomeRow>,
    /** Conversations left out of Recent Chats because of the cap (reachable from Add Buddy search). */
    val moreRecent: Int,
) {
    val rowCount: Int get() = myBuddies.size + recent.size
}

object BuddyHomeBuilder {
    const val RECENT_CAP = 10

    /**
     * Builds the home screen. Inputs are ONLY the saved book and real conversations; the phonebook is
     * never an input, so contacts can never be dumped into the Buddy List. Recent Chats is capped.
     */
    fun build(book: BuddyBook, conversations: List<Conversation>, cap: Int = RECENT_CAP): BuddyHome {
        val convByKey = conversations.associateBy { it.key }
        val savedKeys = HashSet<String>()
        val mine = book.sorted.map { s ->
            val k = s.key
            savedKeys += k
            val c = convByKey[k]
            HomeRow(
                rowKey = k,
                title = s.displayName.ifBlank { c?.title ?: BuddyLogic.prettyAddress(s.address) },
                address = s.address,
                conversation = c,
                saved = s,
                preview = c?.preview.orEmpty(),
                lastActivity = c?.lastActivity ?: 0L,
                unread = c?.unread ?: 0,
            )
        }
        val others = conversations.filter { it.key !in savedKeys && it.lastActivity > 0 }.sortedByDescending { it.lastActivity }
        val c = cap.coerceIn(0, RECENT_CAP)
        val recent = others.take(c).map { conv ->
            HomeRow(conv.key, conv.title, conv.address, conv, null, conv.preview, conv.lastActivity, conv.unread)
        }
        return BuddyHome(mine, recent, (others.size - recent.size).coerceAtLeast(0))
    }
}

/** Picks which network a message goes out on. */
object ChannelPolicy {
    fun available(conversation: Conversation?, address: String?, imessageReady: Boolean, smsReady: Boolean): List<Channel> = buildList {
        val addr = address ?: conversation?.address
        val isGroup = conversation?.isGroup == true
        if (imessageReady && (conversation?.imessageGuid != null || (!isGroup && AddressKey.looksLikeAddress(addr)))) add(Channel.IMESSAGE)
        if (smsReady && !isGroup && AddressKey.isPhone(addr)) add(Channel.SMS)
    }

    fun preferred(
        conversation: Conversation?,
        saved: SavedBuddy?,
        address: String?,
        imessageReady: Boolean,
        smsReady: Boolean,
    ): Channel? {
        val options = available(conversation, address, imessageReady, smsReady)
        if (options.isEmpty()) return null
        saved?.channel?.let { if (it in options) return it }
        if (conversation?.imessageGuid != null && Channel.IMESSAGE in options) return Channel.IMESSAGE
        if (Channel.SMS in options) return Channel.SMS
        return options.first()
    }
}
