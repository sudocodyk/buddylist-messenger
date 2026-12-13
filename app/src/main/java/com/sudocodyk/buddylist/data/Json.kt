package com.sudocodyk.buddylist.data

import org.json.JSONArray
import org.json.JSONObject

/** Parsers for the BlueBubbles server's JSON (shapes verified against bluebubbles-server's serializers). */
object BbJson {

    /** org.json's optString returns the text "null" for JSON nulls; this doesn't. */
    fun JSONObject.str(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    fun JSONObject.long(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key, 0L)

    fun JSONObject.int(key: String, def: Int = 0): Int =
        if (!has(key) || isNull(key)) def else optInt(key, def)

    fun JSONObject.bool(key: String): Boolean =
        if (!has(key) || isNull(key)) false else optBoolean(key, false)

    inline fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T?): List<T> {
        if (this == null) return emptyList()
        val out = ArrayList<T>(length())
        for (i in 0 until length()) {
            val o = optJSONObject(i) ?: continue
            f(o)?.let(out::add)
        }
        return out
    }

    fun handle(o: JSONObject): Handle? {
        val address = o.str("address") ?: return null
        return Handle(address, o.str("service"))
    }

    fun attachment(o: JSONObject): Attachment? {
        val guid = o.str("guid") ?: return null
        return Attachment(
            guid = guid,
            mimeType = o.str("mimeType"),
            transferName = o.str("transferName"),
            totalBytes = o.long("totalBytes") ?: 0L,
            width = o.int("width"),
            height = o.int("height"),
            isSticker = o.bool("isSticker"),
            hideAttachment = o.bool("hideAttachment"),
        )
    }

    fun message(o: JSONObject, chatGuidHint: String? = null): Message? {
        val guid = o.str("guid") ?: return null
        val chatGuid = o.optJSONArray("chats")?.optJSONObject(0)?.str("guid") ?: chatGuidHint
        val handleAddress = o.optJSONObject("handle")?.str("address")
        return Message(
            guid = guid,
            text = o.str("text"),
            isFromMe = o.bool("isFromMe"),
            dateCreated = o.long("dateCreated") ?: 0L,
            handleAddress = handleAddress,
            chatGuid = chatGuid,
            attachments = o.optJSONArray("attachments").mapObjects(::attachment),
            associatedMessageGuid = o.str("associatedMessageGuid"),
            associatedMessageType = o.str("associatedMessageType"),
            associatedMessageEmoji = o.str("associatedMessageEmoji"),
            itemType = o.int("itemType"),
            groupTitle = o.str("groupTitle"),
            groupActionType = o.int("groupActionType"),
            error = o.int("error"),
            subject = o.str("subject"),
            balloonBundleId = o.str("balloonBundleId"),
            dateDelivered = o.long("dateDelivered"),
            dateRead = o.long("dateRead"),
            dateEdited = o.long("dateEdited"),
            dateRetracted = o.long("dateRetracted"),
            tempGuid = o.str("tempGuid"),
        )
    }

    fun chat(o: JSONObject): Chat? {
        val guid = o.str("guid") ?: return null
        val last = o.optJSONObject("lastMessage")?.let { message(it, guid) }
            ?: o.optJSONArray("messages")?.optJSONObject(0)?.let { message(it, guid) }
        return Chat(
            guid = guid,
            displayName = o.str("displayName"),
            chatIdentifier = o.str("chatIdentifier"),
            style = o.int("style"),
            participants = o.optJSONArray("participants").mapObjects(::handle),
            lastMessage = last?.copy(chatGuid = guid),
            isArchived = o.bool("isArchived"),
        )
    }

    private fun addresses(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            when (val v = arr.opt(i)) {
                is String -> if (v.isNotBlank()) out += v
                is JSONObject -> v.str("address")?.let(out::add)
            }
        }
        return out
    }

    fun contact(o: JSONObject): Contact? {
        val first = o.str("firstName")
        val last = o.str("lastName")
        val name = o.str("displayName")
            ?: listOfNotNull(first, last).joinToString(" ").takeIf { it.isNotBlank() }
            ?: o.str("nickname")
            ?: return null
        return Contact(name, addresses(o.optJSONArray("phoneNumbers")), addresses(o.optJSONArray("emails")))
    }

    fun serverInfo(o: JSONObject): ServerInfo = ServerInfo(
        serverVersion = o.str("server_version"),
        osVersion = o.str("os_version"),
        privateApi = o.bool("private_api"),
        helperConnected = o.bool("helper_connected"),
        detectedImessage = o.str("detected_imessage"),
        proxyService = o.str("proxy_service"),
    )
}
