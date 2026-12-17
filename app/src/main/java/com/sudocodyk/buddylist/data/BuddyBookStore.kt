package com.sudocodyk.buddylist.data

import com.sudocodyk.buddylist.domain.BuddyBook
import com.sudocodyk.buddylist.domain.Channel
import com.sudocodyk.buddylist.domain.SavedBuddy
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Durable storage for Cody's saved Buddy List (filesDir/buddy_list.json).
 *
 * - Writes are atomic: JSON goes to a temp file, is fsync'd, then renamed over the real file, and the
 *   previous good copy is kept as .bak. A crash mid-write can never leave a half-written list.
 * - Reads fall back to .bak if the main file is unreadable, and a corrupt file is moved aside rather
 *   than overwritten, so nothing Cody saved is ever silently lost.
 * - Nothing in BlueBubbles sign-on, reconnects or chat refreshes writes here; only Cody's own
 *   Pin / Unpin / Rename / Reorder actions do.
 */
class BuddyBookStore(private val file: File) {
    private val tmp get() = File(file.path + ".tmp")
    private val bak get() = File(file.path + ".bak")

    @Synchronized
    fun load(): BuddyBook {
        for (f in listOf(file, bak)) {
            if (!f.isFile) continue
            val parsed = runCatching { fromJson(JSONObject(f.readText(Charsets.UTF_8))) }.getOrNull()
            if (parsed != null) {
                // Recovered from the backup: put it back as the main copy so the next save can't
                // overwrite the good backup with the broken file.
                if (f == bak) runCatching { bak.copyTo(file, overwrite = true) }
                return parsed
            }
            runCatching { f.copyTo(File(f.path + ".corrupt-" + System.currentTimeMillis()), overwrite = true) }
        }
        return BuddyBook()
    }

    @Synchronized
    fun save(book: BuddyBook) {
        file.parentFile?.mkdirs()
        val bytes = toJson(book).toString(2).toByteArray(Charsets.UTF_8)
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (file.isFile) runCatching { file.copyTo(bak, overwrite = true) }
        if (!tmp.renameTo(file)) {
            // Some filesystems refuse rename-over; fall back to delete + rename (bak still holds the old copy).
            file.delete()
            if (!tmp.renameTo(file)) throw java.io.IOException("Couldn't save the Buddy List")
        }
    }

    companion object {
        const val FILE_NAME = "buddy_list.json"
        private const val VERSION = 1

        fun toJson(book: BuddyBook): JSONObject = JSONObject()
            .put("version", VERSION)
            .put("migratedLegacy", book.migratedLegacy)
            .put("buddies", JSONArray().apply {
                book.sorted.forEach { b ->
                    put(JSONObject()
                        .put("address", b.address)
                        .put("displayName", b.displayName)
                        .put("channel", b.channel.name)
                        .put("group", b.groupName)
                        .put("order", b.order)
                        .put("character", b.character ?: JSONObject.NULL)
                        .put("addedAt", b.addedAt))
                }
            })

        fun fromJson(j: JSONObject): BuddyBook {
            val arr = j.optJSONArray("buddies") ?: JSONArray()
            val list = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val addr = o.optString("address").trim()
                if (addr.isEmpty()) return@mapNotNull null
                SavedBuddy(
                    address = addr,
                    displayName = o.optString("displayName"),
                    channel = Channel.entries.firstOrNull { it.name == o.optString("channel") } ?: Channel.SMS,
                    groupName = o.optString("group").ifBlank { BuddyBook.MY_BUDDIES },
                    order = o.optInt("order", i),
                    character = if (o.isNull("character")) null else o.optString("character").ifBlank { null },
                    addedAt = o.optLong("addedAt", 0L),
                )
            }.distinctBy { it.key }
            return BuddyBook(list, j.optBoolean("migratedLegacy", false))
        }
    }
}
