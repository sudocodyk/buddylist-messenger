package com.sudocodyk.buddylist.domain

import com.sudocodyk.buddylist.data.Contact
import com.sudocodyk.buddylist.data.Message

/** A result in the Add Buddy / New Message search. */
data class SearchHit(
    val name: String,
    val address: String,
    val source: Source,
    val isSaved: Boolean,
    val conversationKey: String?,
) {
    enum class Source(val label: String) { CHAT("Recent chat"), CONTACT("Contact"), NEW("New number") }
}

/**
 * Type-to-filter search over contacts and conversations. It only returns results for a non-empty
 * query and never more than [MAX_RESULTS], so the phonebook can't spill out as a giant list.
 */
object BuddySearch {
    const val MAX_RESULTS = 30

    private fun nameMatches(name: String, q: String): Int {
        val n = name.lowercase()
        return when {
            n.startsWith(q) -> 3
            n.split(' ', '-', '.', ',').any { it.startsWith(q) } -> 2
            n.contains(q) -> 1
            else -> 0
        }
    }

    fun search(query: String, contacts: List<Contact>, conversations: List<Conversation>, book: BuddyBook, limit: Int = MAX_RESULTS): List<SearchHit> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val qDigits = q.filter { it.isDigit() }
        val digitQuery = qDigits.length >= 3 && q.all { it.isDigit() || it in "+-() ." }
        val seen = HashSet<String>()
        val scored = ArrayList<Pair<Int, SearchHit>>()
        fun consider(name: String, address: String, source: SearchHit.Source, convKey: String?, boost: Int) {
            val k = AddressKey.of(address)
            if (k.isEmpty() || k in seen) return
            val score = if (digitQuery) (if (AddressKey.of(address).contains(AddressKey.of(qDigits)) || address.filter { it.isDigit() }.contains(qDigits)) 2 else 0)
            else maxOf(nameMatches(name, q), if (address.lowercase().contains(q)) 1 else 0)
            if (score == 0) return
            seen += k
            scored += (score * 10 + boost) to SearchHit(name, address, source, k in book.buddies.map { it.key }.toSet(), convKey)
        }
        for (c in conversations) if (!c.isGroup && c.address != null) consider(c.title, c.address, SearchHit.Source.CHAT, c.key, 5)
        for (c in contacts) for (a in c.phoneNumbers + c.emails) consider(c.displayName, a, SearchHit.Source.CONTACT, null, 0)
        val out = scored.sortedWith(compareByDescending<Pair<Int, SearchHit>> { it.first }.thenBy { it.second.name.lowercase() }).map { it.second }.toMutableList()
        val reachable = (AddressKey.isPhone(query) && AddressKey.stripScheme(query).count { it.isDigit() } >= 7) || AddressKey.isEmail(query)
        if (reachable && AddressKey.of(query) !in seen) {
            out.add(0, SearchHit(BuddyLogic.prettyAddress(AddressKey.stripScheme(query)), AddressKey.stripScheme(query), SearchHit.Source.NEW, AddressKey.of(query) in book, null))
        }
        return out.take(limit.coerceIn(0, MAX_RESULTS))
    }
}

/** Puts iMessage (BlueBubbles) and Android SMS messages into one transcript. */
object UnifiedTranscript {
    const val SMS_PREFIX = "sms:"
    const val MMS_PREFIX = "mms:"

    fun fromSms(s: SmsMessage, chatKey: String): Message = Message(
        guid = (if (s.isMms) MMS_PREFIX else SMS_PREFIX) + s.id,
        text = s.body,
        isFromMe = s.isFromMe,
        dateCreated = s.date,
        handleAddress = if (s.isFromMe) null else s.address,
        chatGuid = chatKey,
        subject = s.subject,
        attachments = s.attachments.map { a ->
            com.sudocodyk.buddylist.data.Attachment(guid = a.uri, mimeType = a.mimeType, transferName = a.name)
        },
        dateDelivered = if (s.delivered) s.date else null,
        localState = when {
            s.failed -> Message.LocalState.FAILED
            s.pending -> Message.LocalState.SENDING
            else -> Message.LocalState.CONFIRMED
        },
    )

    fun channelOf(m: Message): Channel =
        if (m.guid.startsWith(SMS_PREFIX) || m.guid.startsWith(MMS_PREFIX) || SendDiagnostics.isSmsService(m.chatGuid)) Channel.SMS
        else Channel.IMESSAGE

    /** True for an Android SMS/MMS row (as opposed to a BlueBubbles message from the Mac). */
    fun isAndroid(m: Message): Boolean = m.guid.startsWith(SMS_PREFIX) || m.guid.startsWith(MMS_PREFIX)

    /** Optimistic SMS rows are dropped once the real provider row with the same text shows up. */
    fun stillPending(pending: List<SmsMessage>, stored: List<SmsMessage>): List<SmsMessage> = pending.filter { p ->
        p.failed || stored.none { s -> s.isFromMe && !s.isMms && s.body == p.body && s.date >= p.date - 120_000 }
    }

    fun merge(bb: List<Message>, sms: List<SmsMessage>, pending: List<SmsMessage>, chatKey: String): List<Message> {
        val all = MessageDeduplicator.deduplicateDisplay(bb) + (sms + stillPending(pending, sms)).map { fromSms(it, chatKey) }
        return MessageDeduplicator.deduplicateDisplay(
            all.sortedBy { if (it.dateCreated > 0) it.dateCreated else Long.MAX_VALUE }
        )
    }
}
