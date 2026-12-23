package com.sudocodyk.buddylist.data

/** A BlueBubbles handle (a phone number or email address on iMessage/SMS). */
data class Handle(
    val address: String,
    val service: String? = null,
)

data class Attachment(
    val guid: String,
    val mimeType: String?,
    val transferName: String?,
    val totalBytes: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val isSticker: Boolean = false,
    val hideAttachment: Boolean = false,
) {
    val isImage: Boolean get() = mimeType?.startsWith("image/") == true
    val displayName: String get() = transferName?.takeIf { it.isNotBlank() } ?: "attachment"
}

data class Message(
    val guid: String,
    val text: String?,
    val isFromMe: Boolean,
    val dateCreated: Long,
    val handleAddress: String? = null,
    val chatGuid: String? = null,
    val attachments: List<Attachment> = emptyList(),
    val associatedMessageGuid: String? = null,
    val associatedMessageType: String? = null,
    val associatedMessageEmoji: String? = null,
    val itemType: Int = 0,
    val groupTitle: String? = null,
    val groupActionType: Int = 0,
    val error: Int = 0,
    val subject: String? = null,
    val balloonBundleId: String? = null,
    val dateDelivered: Long? = null,
    val dateRead: Long? = null,
    val dateEdited: Long? = null,
    val dateRetracted: Long? = null,
    val tempGuid: String? = null,
    /** Local-only: a message we are sending that the server hasn't confirmed yet. */
    val localState: LocalState = LocalState.CONFIRMED,
    /** Local-only: why this outgoing message failed (shown when Cody taps "Not delivered"). */
    val localError: String? = null,
) {
    enum class LocalState { CONFIRMED, SENDING, FAILED }

    /** A tapback / reaction attached to another message. */
    val isReaction: Boolean get() = !associatedMessageType.isNullOrBlank() && !associatedMessageGuid.isNullOrBlank()

    /** Group rename, participant added/removed, etc. */
    val isGroupEvent: Boolean get() = itemType != 0

    val isUnsent: Boolean get() = dateRetracted != null && dateRetracted > 0

    val isEdited: Boolean get() = dateEdited != null && dateEdited > 0

    /** Text with the object-replacement characters iMessage uses as attachment placeholders removed. */
    val cleanText: String
        get() = (text ?: "").replace("\uFFFC", "").replace("\uFFFD", "").trim()
}

data class Chat(
    val guid: String,
    val displayName: String?,
    val chatIdentifier: String?,
    val style: Int,
    val participants: List<Handle>,
    val lastMessage: Message?,
    val isArchived: Boolean = false,
) {
    /** iMessage group chats use style 43 and ";+;" GUIDs; 1:1 chats use 45 and ";-;". */
    val isGroup: Boolean get() = style == 43 || guid.contains(";+;") || participants.size > 1

    val lastActivity: Long get() = lastMessage?.dateCreated ?: 0L
}

data class Contact(
    val displayName: String,
    val phoneNumbers: List<String>,
    val emails: List<String>,
)

data class ServerInfo(
    val serverVersion: String?,
    val osVersion: String?,
    val privateApi: Boolean,
    val helperConnected: Boolean,
    val detectedImessage: String?,
    val proxyService: String?,
)
