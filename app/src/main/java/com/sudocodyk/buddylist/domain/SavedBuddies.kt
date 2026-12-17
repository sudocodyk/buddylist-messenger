package com.sudocodyk.buddylist.domain

/** Which network a message travels over. */
enum class Channel(val label: String) {
    /** iMessage through Cody's BlueBubbles server. */
    IMESSAGE("iMessage"),
    /** Plain carrier SMS sent from this phone (Android default SMS app). */
    SMS("SMS"),
}

/**
 * Normalises phone numbers / emails so the same person matches across BlueBubbles handles,
 * Android SMS threads, contacts and the saved Buddy List.
 *  "+1 (555) 123-4567", "15551234567", "tel:555-123-4567", "smsto:5551234567" -> "5551234567"
 *  "Dan@Example.com" -> "dan@example.com"; short codes stay as-is ("72975").
 *
 * Only US/NANP numbers (+1 plus 10 digits) collapse to their 10 digits. Every other country keeps its
 * full international number with a "+" ("+44 7700 900123" -> "+447700900123"), so "+44..." and
 * "+61..." numbers that happen to share their last 10 digits never merge with each other or with a
 * US number. "00" and "011" international dialling prefixes are treated like "+".
 */
object AddressKey {
    private val schemes = listOf("smsto:", "sms:", "mmsto:", "mms:", "tel:", "imessage:", "mailto:")

    fun stripScheme(raw: String): String {
        var t = raw.trim()
        for (s in schemes) if (t.lowercase().startsWith(s)) { t = t.substring(s.length); break }
        t = t.removePrefix("//")
        t = t.substringBefore('?')
        return try { java.net.URLDecoder.decode(t.replace("+", "%2B"), "UTF-8") } catch (_: Exception) { t }.trim()
    }

    fun of(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val t = stripScheme(raw)
        if (t.contains('@')) return t.lowercase()
        val digits = t.filter { it.isDigit() }
        if (digits.isEmpty()) return t.lowercase()
        return phoneKey(t, digits)
    }

    /** Key for a phone number; see the class comment. */
    fun phoneKey(raw: String, digits: String = raw.filter { it.isDigit() }): String {
        val plus = raw.trimStart().startsWith("+")
        val intl: String? = when {
            plus -> digits
            digits.startsWith("011") && digits.length > 10 -> digits.removePrefix("011")
            digits.startsWith("00") && digits.length > 9 -> digits.removePrefix("00")
            else -> null
        }
        if (intl != null) {
            if (intl.length == 11 && intl.startsWith("1")) return intl.substring(1) // +1 NANP
            return "+$intl"
        }
        return when {
            digits.length == 11 && digits.startsWith("1") -> digits.substring(1) // 1-555-123-4567
            // 12+ digits with no prefix: an international number missing its "+" (e.g. "447700900123").
            digits.length >= 12 && digits[0] != '0' -> "+$digits"
            else -> digits // 10-digit US numbers, national formats, short codes
        }
    }

    fun isPhone(raw: String?): Boolean {
        val t = stripScheme(raw ?: "")
        if (t.isBlank() || t.contains('@')) return false
        val digits = t.count { it.isDigit() }
        return digits >= 3 && t.all { it.isDigit() || it in "+-() .#*" }
    }

    fun isEmail(raw: String?): Boolean {
        val t = stripScheme(raw ?: "")
        return t.contains('@') && t.substringAfter('@').contains('.') && !t.contains(' ')
    }

    fun looksLikeAddress(raw: String?): Boolean = isPhone(raw) || isEmail(raw)

    fun same(a: String?, b: String?): Boolean { val ka = of(a); return ka.isNotEmpty() && ka == of(b) }
}

/** One person Cody saved to his Buddy List. Lives on this phone only (see BuddyBookStore). */
data class SavedBuddy(
    val address: String,
    val displayName: String,
    val channel: Channel,
    val groupName: String = BuddyBook.MY_BUDDIES,
    val order: Int = 0,
    /** Optional character tag shown as the buddy's badge (e.g. "Goofy"). Display only. */
    val character: String? = null,
    val addedAt: Long = 0L,
) {
    val key: String get() = AddressKey.of(address)
}

/** The saved Buddy List. Only ever changed by an explicit action from Cody, never by a server refresh. */
data class BuddyBook(
    val buddies: List<SavedBuddy> = emptyList(),
    /** True once the old chat-group assignments were copied in (so it only happens once). */
    val migratedLegacy: Boolean = false,
) {
    val sorted: List<SavedBuddy> get() = buddies.sortedWith(compareBy({ it.order }, { it.addedAt }))

    operator fun contains(address: String?): Boolean { val k = AddressKey.of(address); return k.isNotEmpty() && buddies.any { it.key == k } }

    fun find(address: String?): SavedBuddy? { val k = AddressKey.of(address); return if (k.isEmpty()) null else buddies.firstOrNull { it.key == k } }

    companion object {
        const val MY_BUDDIES = "My Buddies"
        const val MAX_BUDDIES = 200
        val CHARACTERS = listOf("Mickey", "Minnie", "Goofy", "Donald", "Daisy", "Pluto")
    }
}

/** Pure edits on a [BuddyBook]. Each returns a new book with orders renumbered 0..n-1. */
object BuddyBookOps {
    private fun renumber(list: List<SavedBuddy>) = list.mapIndexed { i, b -> if (b.order == i) b else b.copy(order = i) }

    /**
     * Pins someone to My Buddies. New pins go to the end of My Buddies so whoever Cody pinned first
     * (Dan) stays #1. Pinning someone who is already saved keeps their spot and only fills in a
     * missing name.
     */
    fun pin(book: BuddyBook, address: String, displayName: String, channel: Channel, now: Long, character: String? = null): BuddyBook {
        val k = AddressKey.of(address)
        if (k.isEmpty()) return book
        val existing = book.find(address)
        if (existing != null) {
            if (existing.displayName.isNotBlank() || displayName.isBlank()) return book
            return book.copy(buddies = book.buddies.map { if (it.key == k) it.copy(displayName = displayName.trim()) else it })
        }
        if (book.buddies.size >= BuddyBook.MAX_BUDDIES) return book
        val sorted = book.sorted
        val nb = SavedBuddy(address.trim(), displayName.trim(), channel, BuddyBook.MY_BUDDIES, sorted.size, character, now)
        return book.copy(buddies = renumber(sorted + nb))
    }

    fun unpin(book: BuddyBook, address: String): BuddyBook {
        val k = AddressKey.of(address)
        return book.copy(buddies = renumber(book.sorted.filterNot { it.key == k }))
    }

    /** Moves a buddy up (delta < 0) or down (delta > 0) within My Buddies. */
    fun move(book: BuddyBook, address: String, delta: Int): BuddyBook {
        val list = book.sorted.toMutableList()
        val i = list.indexOfFirst { it.key == AddressKey.of(address) }
        val j = i + delta
        if (i < 0 || j !in list.indices) return book
        list.add(j, list.removeAt(i))
        return book.copy(buddies = renumber(list))
    }

    fun moveToTop(book: BuddyBook, address: String): BuddyBook {
        val list = book.sorted.toMutableList()
        val i = list.indexOfFirst { it.key == AddressKey.of(address) }
        if (i <= 0) return book
        list.add(0, list.removeAt(i))
        return book.copy(buddies = renumber(list))
    }

    fun rename(book: BuddyBook, address: String, name: String): BuddyBook {
        val k = AddressKey.of(address)
        val n = name.trim().take(40)
        if (n.isEmpty()) return book
        return book.copy(buddies = book.buddies.map { if (it.key == k) it.copy(displayName = n) else it })
    }

    fun setChannel(book: BuddyBook, address: String, channel: Channel): BuddyBook {
        val k = AddressKey.of(address)
        return book.copy(buddies = book.buddies.map { if (it.key == k) it.copy(channel = channel) else it })
    }

    fun setCharacter(book: BuddyBook, address: String, character: String?): BuddyBook {
        val k = AddressKey.of(address)
        return book.copy(buddies = book.buddies.map { if (it.key == k) it.copy(character = character) else it })
    }

    /**
     * One-time import of the old "Move to group" assignments (chatGuid -> group) so anyone Cody had
     * already filed under a group shows up in My Buddies. Only 1:1 chats with a readable address.
     */
    fun migrateLegacy(book: BuddyBook, assignments: Map<String, String>, aliases: Map<String, String>, now: Long): BuddyBook {
        if (book.migratedLegacy) return book
        var b = book
        for ((guid, _) in assignments.entries.sortedBy { it.key }) {
            if (!guid.contains(";-;")) continue
            val addr = guid.substringAfterLast(";-;")
            if (!AddressKey.looksLikeAddress(addr)) continue
            b = pin(b, addr, aliases[guid].orEmpty(), Channel.IMESSAGE, now)
        }
        return b.copy(migratedLegacy = true)
    }
}
