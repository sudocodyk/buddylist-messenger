package com.sudocodyk.buddylist.domain

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * Minimal, dependency-free reader/writer for MMS PDUs (OMA-TS-MMS-ENC, WAP-230-WSP encodings).
 * Enough for a default SMS app to receive picture/group messages:
 *  - M-Notification.ind (from the WAP Push) -> where to download the message
 *  - M-Retrieve.conf (the downloaded message) -> sender, recipients, subject, text and media parts
 *  - M-NotifyResp.ind (our "got it" reply to the carrier)
 * Android's own PduParser is a hidden API, so apps have to carry their own.
 */
object MmsPdu {
    // X-Mms-Message-Type values
    const val TYPE_SEND_REQ = 0x80
    const val TYPE_NOTIFICATION_IND = 0x82
    const val TYPE_NOTIFYRESP_IND = 0x83
    const val TYPE_RETRIEVE_CONF = 0x84
    const val TYPE_ACKNOWLEDGE_IND = 0x85
    const val TYPE_DELIVERY_IND = 0x86

    // Header field codes (without the 0x80 bit)
    const val H_BCC = 0x01
    const val H_CC = 0x02
    const val H_CONTENT_LOCATION = 0x03
    const val H_CONTENT_TYPE = 0x04
    const val H_DATE = 0x05
    const val H_DELIVERY_REPORT = 0x06
    const val H_EXPIRY = 0x08
    const val H_FROM = 0x09
    const val H_MESSAGE_CLASS = 0x0A
    const val H_MESSAGE_ID = 0x0B
    const val H_MESSAGE_TYPE = 0x0C
    const val H_MMS_VERSION = 0x0D
    const val H_MESSAGE_SIZE = 0x0E
    const val H_PRIORITY = 0x0F
    const val H_READ_REPORT = 0x10
    const val H_STATUS = 0x15
    const val H_SUBJECT = 0x16
    const val H_TO = 0x17
    const val H_TRANSACTION_ID = 0x18
    const val H_RETRIEVE_STATUS = 0x19
    const val H_RETRIEVE_TEXT = 0x1A

    // Addresses recorded in Telephony.Mms.Addr.TYPE
    const val ADDR_FROM = 137
    const val ADDR_TO = 151
    const val ADDR_CC = 130
    const val ADDR_BCC = 129

    const val STATUS_RETRIEVED = 0x81
    const val STATUS_DEFERRED = 0x83
    const val RETRIEVE_STATUS_OK = 0x80
    const val VERSION_1_2 = 0x92

    const val CHARSET_UTF8 = 106

    class PduException(message: String) : Exception(message)

    /** The bits of an M-Notification.ind that matter to download it. */
    data class Notification(
        val transactionId: String,
        val contentLocation: String,
        val from: String?,
        val subject: String?,
        val messageClass: String?,
        val messageSize: Long,
        /** Seconds since epoch (absolute) or from now (relative), as sent. */
        val expirySeconds: Long?,
        val expiryRelative: Boolean,
        val version: Int,
    )

    data class Part(
        val contentType: String,
        val charset: Int?,
        val name: String?,
        val contentId: String?,
        val contentLocation: String?,
        val data: ByteArray,
    ) {
        val isText: Boolean get() = contentType.equals("text/plain", true)
        val isSmil: Boolean get() = contentType.equals("application/smil", true)
        val isMedia: Boolean get() = !isText && !isSmil
        val isImage: Boolean get() = contentType.startsWith("image/", true)

        fun text(): String = decodeText(data, charset)

        /** A safe display file name for this part. */
        val fileName: String
            get() {
                val n = (name ?: contentLocation ?: contentId?.trim('<', '>'))?.substringAfterLast('/')?.replace(Regex("[^A-Za-z0-9._ -]"), "_")?.takeIf { it.isNotBlank() }
                return n ?: ("part" + extensionFor(contentType))
            }

        override fun equals(other: Any?): Boolean = other is Part && contentType == other.contentType && charset == other.charset &&
            name == other.name && contentId == other.contentId && contentLocation == other.contentLocation && data.contentEquals(other.data)
        override fun hashCode(): Int = (contentType.hashCode() * 31 + (name?.hashCode() ?: 0)) * 31 + data.contentHashCode()
    }

    /** A downloaded M-Retrieve.conf. */
    data class Retrieved(
        val messageId: String?,
        val transactionId: String?,
        val from: String?,
        val to: List<String>,
        val cc: List<String>,
        val subject: String?,
        /** Seconds since epoch (0 when missing). */
        val dateSeconds: Long,
        val contentType: String,
        val retrieveStatus: Int?,
        val retrieveText: String?,
        val version: Int,
        val parts: List<Part>,
    ) {
        val textParts: List<Part> get() = parts.filter { it.isText }
        val mediaParts: List<Part> get() = parts.filter { it.isMedia }
        val text: String get() = textParts.joinToString("\n") { it.text() }.trim()
        val ok: Boolean get() = retrieveStatus == null || retrieveStatus == RETRIEVE_STATUS_OK
    }

    // ---------------------------------------------------------------------------------------
    // Public API

    /** Reads the X-Mms-Message-Type of a PDU, or -1. */
    fun messageType(pdu: ByteArray): Int = runCatching {
        val r = Reader(pdu)
        var type = -1
        readHeaders(r) { field, rr -> if (field == H_MESSAGE_TYPE) { type = rr.u8(); true } else false }
        type
    }.getOrDefault(-1)

    fun parseNotification(pdu: ByteArray): Notification {
        val r = Reader(pdu)
        var type = -1
        var tid: String? = null
        var loc: String? = null
        var from: String? = null
        var subject: String? = null
        var cls: String? = null
        var size = 0L
        var exp: Long? = null
        var expRel = false
        var version = 0
        readHeaders(r) { field, rr ->
            when (field) {
                H_MESSAGE_TYPE -> { type = rr.u8(); true }
                H_TRANSACTION_ID -> { tid = rr.textString(); true }
                H_CONTENT_LOCATION -> { loc = rr.textString(); true }
                H_FROM -> { from = rr.fromValue(); true }
                H_SUBJECT -> { subject = rr.encodedString(); true }
                H_MESSAGE_CLASS -> { cls = rr.messageClass(); true }
                H_MESSAGE_SIZE -> { size = rr.longInteger(); true }
                H_MMS_VERSION -> { version = rr.u8() and 0x7F; true }
                H_EXPIRY -> {
                    val len = rr.valueLength(); val end = rr.pos + len
                    val token = rr.u8()
                    expRel = token == 0x81
                    exp = rr.longInteger()
                    rr.pos = end
                    true
                }
                else -> false
            }
        }
        if (type != TYPE_NOTIFICATION_IND) throw PduException("Not an M-Notification.ind (type=$type)")
        return Notification(
            transactionId = tid ?: throw PduException("Missing transaction id"),
            contentLocation = loc ?: throw PduException("Missing content location"),
            from = from?.let(::cleanAddress), subject = subject?.takeIf { it.isNotBlank() }, messageClass = cls,
            messageSize = size, expirySeconds = exp, expiryRelative = expRel, version = version,
        )
    }

    fun parseRetrieveConf(pdu: ByteArray): Retrieved {
        val r = Reader(pdu)
        var type = -1
        var mid: String? = null
        var tid: String? = null
        var from: String? = null
        val to = ArrayList<String>()
        val cc = ArrayList<String>()
        var subject: String? = null
        var date = 0L
        var ct: ContentType? = null
        var rs: Int? = null
        var rt: String? = null
        var version = 0
        readHeaders(r) { field, rr ->
            when (field) {
                H_MESSAGE_TYPE -> { type = rr.u8(); true }
                H_MESSAGE_ID -> { mid = rr.textString(); true }
                H_TRANSACTION_ID -> { tid = rr.textString(); true }
                H_FROM -> { from = rr.fromValue(); true }
                H_TO -> { to += cleanAddress(rr.encodedString()); true }
                H_CC -> { cc += cleanAddress(rr.encodedString()); true }
                H_SUBJECT -> { subject = rr.encodedString(); true }
                H_DATE -> { date = rr.longInteger(); true }
                H_RETRIEVE_STATUS -> { rs = rr.u8(); true }
                H_RETRIEVE_TEXT -> { rt = rr.encodedString(); true }
                H_MMS_VERSION -> { version = rr.u8() and 0x7F; true }
                H_CONTENT_TYPE -> { ct = rr.contentType(); true }
                else -> false
            }
        }
        if (type != TYPE_RETRIEVE_CONF) throw PduException("Not an M-Retrieve.conf (type=$type)")
        val contentType = ct ?: ContentType("application/vnd.wap.multipart.mixed", emptyMap())
        val parts = if (contentType.type.startsWith("application/vnd.wap.multipart", true) || contentType.type.startsWith("multipart/", true)) {
            readMultipart(r)
        } else if (r.remaining > 0) {
            // Single-part message body.
            listOf(Part(contentType.type, contentType.charset, contentType.name, null, null, r.bytes(r.remaining)))
        } else emptyList()
        return Retrieved(
            messageId = mid, transactionId = tid, from = from?.let(::cleanAddress), to = to.filter { it.isNotBlank() }, cc = cc.filter { it.isNotBlank() },
            subject = subject?.takeIf { it.isNotBlank() }, dateSeconds = date, contentType = contentType.type,
            retrieveStatus = rs, retrieveText = rt, version = version, parts = parts,
        )
    }

    /** M-NotifyResp.ind telling the carrier the message was retrieved (or deferred). */
    fun notifyResp(transactionId: String, status: Int = STATUS_RETRIEVED, version: Int = VERSION_1_2): ByteArray {
        val w = Writer()
        w.header(H_MESSAGE_TYPE); w.u8(TYPE_NOTIFYRESP_IND)
        w.header(H_TRANSACTION_ID); w.textString(transactionId)
        w.header(H_MMS_VERSION); w.u8(version or 0x80)
        w.header(H_STATUS); w.u8(status)
        return w.toByteArray()
    }

    /** "+15551234567/TYPE=PLMN" -> "+15551234567". */
    fun cleanAddress(raw: String?): String {
        val t = raw?.trim().orEmpty()
        val i = t.indexOf("/TYPE=", ignoreCase = true)
        return (if (i >= 0) t.substring(0, i) else t).trim()
    }

    fun charsetName(mib: Int?): String = when (mib) {
        null, 0, CHARSET_UTF8 -> "UTF-8"
        3 -> "US-ASCII"
        4 -> "ISO-8859-1"
        5 -> "ISO-8859-2"
        17 -> "Shift_JIS"
        18 -> "EUC-JP"
        36 -> "KS_C_5601-1987"
        38 -> "EUC-KR"
        113 -> "GBK"
        1000 -> "UTF-16BE" // ISO-10646-UCS-2
        1013 -> "UTF-16BE"
        1014 -> "UTF-16LE"
        1015 -> "UTF-16"
        2025 -> "GB2312"
        2026 -> "Big5"
        else -> "UTF-8"
    }

    fun decodeText(data: ByteArray, charset: Int?): String {
        val cs = runCatching { Charset.forName(charsetName(charset)) }.getOrDefault(Charsets.UTF_8)
        return String(data, cs).trimEnd('\u0000')
    }

    fun extensionFor(type: String): String = when (type.lowercase()) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/gif" -> ".gif"
        "image/webp" -> ".webp"
        "image/heic" -> ".heic"
        "video/mp4" -> ".mp4"
        "video/3gpp" -> ".3gp"
        "audio/amr" -> ".amr"
        "audio/mp4", "audio/m4a" -> ".m4a"
        "audio/mpeg" -> ".mp3"
        "text/x-vcard", "text/vcard" -> ".vcf"
        "text/plain" -> ".txt"
        else -> ""
    }

    // ---------------------------------------------------------------------------------------
    // WSP well-known content types (WAP-230 Table 40)

    val WELL_KNOWN_TYPES: Array<String> = arrayOf(
        "*/*", "text/*", "text/html", "text/plain", "text/x-hdml", "text/x-ttml", "text/x-vCalendar", "text/x-vCard",
        "text/vnd.wap.wml", "text/vnd.wap.wmlscript", "text/vnd.wap.wta-event", "multipart/*", "multipart/mixed",
        "multipart/form-data", "multipart/byterantes", "multipart/alternative", "application/*", "application/java-vm",
        "application/x-www-form-urlencoded", "application/x-hdmlc", "application/vnd.wap.wmlc", "application/vnd.wap.wmlscriptc",
        "application/vnd.wap.wta-eventc", "application/vnd.wap.uaprof", "application/vnd.wap.wtls-ca-certificate",
        "application/vnd.wap.wtls-user-certificate", "application/x-x509-ca-cert", "application/x-x509-user-cert",
        "image/*", "image/gif", "image/jpeg", "image/tiff", "image/png", "image/vnd.wap.wbmp",
        "application/vnd.wap.multipart.*", "application/vnd.wap.multipart.mixed", "application/vnd.wap.multipart.form-data",
        "application/vnd.wap.multipart.byteranges", "application/vnd.wap.multipart.alternative", "application/xml", "text/xml",
        "application/vnd.wap.wbxml", "application/x-x968-cross-cert", "application/x-x968-ca-cert", "application/x-x968-user-cert",
        "text/vnd.wap.si", "application/vnd.wap.sic", "text/vnd.wap.sl", "application/vnd.wap.slc", "text/vnd.wap.co",
        "application/vnd.wap.coc", "application/vnd.wap.multipart.related", "application/vnd.wap.sia",
        "text/vnd.wap.connectivity-xml", "application/vnd.wap.connectivity-wbxml", "application/pkcs7-mime",
        "application/vnd.wap.hashed-certificate", "application/vnd.wap.signed-certificate", "application/vnd.wap.cert-response",
        "application/xhtml+xml", "application/wml+xml", "text/css", "application/vnd.wap.mms-message",
        "application/vnd.wap.rollover-certificate", "application/vnd.wap.locc+wbxml", "application/vnd.wap.loc+xml",
        "application/vnd.syncml.dm+wbxml", "application/vnd.syncml.dm+xml", "application/vnd.syncml.notification",
        "application/vnd.wap.xhtml+xml", "application/vnd.wv.csp.cir", "application/vnd.oma.dd+xml", "application/vnd.oma.drm.message",
        "application/vnd.oma.drm.content", "application/vnd.oma.drm.rights+xml", "application/vnd.oma.drm.rights+wbxml",
    )

    data class ContentType(val type: String, val params: Map<String, String>) {
        val charset: Int? get() = params["charset"]?.toIntOrNull()
        val name: String? get() = params["name"] ?: params["filename"]
    }

    // ---------------------------------------------------------------------------------------
    // Internals

    /** Walks the PDU header list. [onField] returns true when it consumed the value itself. Stops after Content-Type. */
    private fun readHeaders(r: Reader, onField: (Int, Reader) -> Boolean) {
        while (r.remaining > 0) {
            val b = r.peek()
            if (b and 0x80 != 0) {
                r.u8()
                val field = b and 0x7F
                val start = r.pos
                val handled = runCatching { onField(field, r) }.getOrElse { r.pos = start; false }
                if (!handled) { r.pos = start; r.skipValue() }
                if (field == H_CONTENT_TYPE) return
            } else {
                // Application-header: Token-text name, then an application value.
                r.textString(); r.skipValue()
            }
        }
    }

    private fun readMultipart(r: Reader): List<Part> {
        if (r.remaining <= 0) return emptyList()
        val count = r.uintvar().toInt()
        val parts = ArrayList<Part>(count.coerceIn(0, 64))
        repeat(count) {
            if (r.remaining <= 0) return parts
            val headersLen = r.uintvar().toInt()
            val dataLen = r.uintvar().toInt()
            val headersEnd = r.pos + headersLen
            if (headersLen < 0 || dataLen < 0 || headersEnd > r.size || headersEnd + dataLen > r.size) throw PduException("Truncated part")
            val ct = r.contentType()
            var params = ct.params
            var cid: String? = null
            var cloc: String? = null
            while (r.pos < headersEnd) {
                val b = r.peek()
                if (b and 0x80 != 0) {
                    r.u8()
                    when (b and 0x7F) {
                        0x0E -> cloc = r.textString()                    // Content-Location
                        0x40 -> cid = r.textString()                     // Content-ID (quoted string)
                        0x2E, 0x45 -> {                                  // Content-Disposition
                            val first = r.peek()
                            if (first <= 0x1F) {
                                val len = r.valueLength(); val end = r.pos + len
                                if (r.pos < end) r.u8() // disposition token / text
                                val extra = r.parameters(end)
                                if (extra.isNotEmpty()) params = params + extra.filterKeys { it == "name" || it == "filename" }.filterKeys { it !in params }
                                r.pos = end
                            } else r.skipValue()
                        }
                        else -> r.skipValue()
                    }
                } else {
                    val name = r.textString().lowercase()
                    when (name) {
                        "content-id" -> cid = r.textString()
                        "content-location" -> cloc = r.textString()
                        else -> r.skipValue()
                    }
                }
            }
            r.pos = headersEnd
            val data = r.bytes(dataLen)
            val cs = params["charset"]?.toIntOrNull()
            parts += Part(ct.type, cs, params["name"] ?: params["filename"], cid?.takeIf { it.isNotBlank() }, cloc?.takeIf { it.isNotBlank() }, data)
        }
        return parts
    }

    class Reader(private val buf: ByteArray) {
        var pos = 0
        val size: Int get() = buf.size
        val remaining: Int get() = buf.size - pos

        fun peek(): Int { if (pos >= buf.size) throw PduException("Unexpected end"); return buf[pos].toInt() and 0xFF }
        fun u8(): Int { val v = peek(); pos++; return v }
        fun bytes(n: Int): ByteArray { if (n < 0 || pos + n > buf.size) throw PduException("Unexpected end"); val out = buf.copyOfRange(pos, pos + n); pos += n; return out }

        fun uintvar(): Long {
            var v = 0L
            for (i in 0 until 5) {
                val b = u8()
                v = (v shl 7) or (b and 0x7F).toLong()
                if (b and 0x80 == 0) return v
            }
            throw PduException("Bad uintvar")
        }

        fun valueLength(): Int {
            val b = u8()
            return when {
                b <= 30 -> b
                b == 31 -> uintvar().toInt()
                else -> throw PduException("Bad value-length")
            }
        }

        /** Text-string / Quoted-string, NUL terminated. */
        fun textString(): String {
            if (peek() == 0x7F || peek() == 0x22) pos++ // quote
            val start = pos
            while (pos < buf.size && buf[pos].toInt() != 0) pos++
            val s = String(buf, start, pos - start, Charsets.UTF_8)
            if (pos < buf.size) pos++ // NUL
            return s
        }

        fun longInteger(): Long {
            val len = u8()
            if (len > 30) throw PduException("Bad long-integer")
            var v = 0L
            repeat(len) { v = (v shl 8) or u8().toLong() }
            return v
        }

        fun integerValue(): Long = if (peek() and 0x80 != 0) (u8() and 0x7F).toLong() else longInteger()

        /** Encoded-string-value: Text-string | Value-length Char-set Text-string. */
        fun encodedString(): String {
            val b = peek()
            if (b > 31) return textString()
            val len = valueLength(); val end = pos + len
            val charset = integerValue().toInt()
            val start = pos
            var stop = pos
            while (stop < end && buf[stop].toInt() != 0) stop++
            var s = start
            if (s < stop && (buf[s].toInt() and 0xFF) == 0x7F) s++
            val text = runCatching { String(buf, s, stop - s, Charset.forName(charsetName(charset))) }.getOrDefault(String(buf, s, stop - s, Charsets.UTF_8))
            pos = end
            return text
        }

        /** From: Value-length (Address-present-token Encoded-string-value | Insert-address-token). */
        fun fromValue(): String? {
            val len = valueLength(); val end = pos + len
            val token = u8()
            val out = if (token == 0x80 && pos < end) encodedString() else null
            pos = end
            return out
        }

        fun messageClass(): String = if (peek() and 0x80 != 0) when (u8()) {
            0x80 -> "personal"; 0x81 -> "advertisement"; 0x82 -> "informational"; 0x83 -> "auto"; else -> "personal"
        } else textString()

        fun contentType(): ContentType {
            val b = peek()
            return when {
                b and 0x80 != 0 -> ContentType(wellKnown(u8() and 0x7F), emptyMap())
                b > 31 -> ContentType(textString(), emptyMap())
                else -> {
                    val len = valueLength(); val end = pos + len
                    val t = peek()
                    val type = when {
                        t and 0x80 != 0 -> wellKnown(u8() and 0x7F)
                        t > 31 -> textString()
                        else -> wellKnown(longInteger().toInt())
                    }
                    val params = parameters(end)
                    pos = end
                    ContentType(type, params)
                }
            }
        }

        private fun wellKnown(code: Int): String = WELL_KNOWN_TYPES.getOrNull(code) ?: "application/octet-stream"

        fun parameters(end: Int): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            while (pos < end) {
                val b = peek()
                if (b and 0x80 != 0) {
                    u8()
                    when (b and 0x7F) {
                        0x01 -> out["charset"] = (if (peek() and 0x80 != 0 || peek() <= 30) integerValue() else { textString(); CHARSET_UTF8.toLong() }).toString()
                        0x03, 0x09 -> out["type"] = if (peek() and 0x80 != 0) wellKnown(u8() and 0x7F) else textString()
                        0x05, 0x17 -> out["name"] = textString()
                        0x06, 0x18 -> out["filename"] = textString()
                        0x0A, 0x19 -> out["start"] = textString()
                        0x0B, 0x1A -> out["start-info"] = textString()
                        else -> skipValue()
                    }
                } else {
                    val name = textString().lowercase()
                    val v = if (pos < end && peek() and 0x80 != 0) (u8() and 0x7F).toString() else if (pos < end && peek() <= 30) longInteger().toString() else if (pos < end) textString() else ""
                    if (name.isNotEmpty()) out[name] = v
                }
            }
            return out
        }

        /** Skips one WSP field value of unknown meaning. */
        fun skipValue() {
            val b = peek()
            when {
                b <= 30 -> { pos++; pos += b }
                b == 31 -> { pos++; val n = uintvar().toInt(); pos += n }
                b < 0x80 -> textString()
                else -> pos++
            }
            if (pos > buf.size) throw PduException("Unexpected end")
        }
    }

    /** Small PDU writer (used for M-NotifyResp.ind and by tests). */
    class Writer {
        private val out = ByteArrayOutputStream()
        fun u8(v: Int) = out.write(v and 0xFF)
        fun header(field: Int) = u8(field or 0x80)
        fun bytes(b: ByteArray) = out.write(b)
        fun textString(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            if (b.isNotEmpty() && (b[0].toInt() and 0xFF) >= 0x80) u8(0x7F)
            bytes(b); u8(0)
        }
        fun quotedString(s: String) { u8(0x22); bytes(s.toByteArray(Charsets.UTF_8)); u8(0) }
        fun uintvar(value: Long) {
            var v = value
            val stack = ArrayList<Int>()
            stack += (v and 0x7F).toInt(); v = v shr 7
            while (v > 0) { stack += ((v and 0x7F) or 0x80).toInt(); v = v shr 7 }
            for (i in stack.indices.reversed()) u8(stack[i])
        }
        fun valueLength(n: Int) { if (n <= 30) u8(n) else { u8(31); uintvar(n.toLong()) } }
        fun longInteger(v: Long) {
            val tmp = ArrayList<Int>()
            var x = v
            do { tmp += (x and 0xFF).toInt(); x = x shr 8 } while (x > 0)
            u8(tmp.size); for (i in tmp.indices.reversed()) u8(tmp[i])
        }
        /** Encoded-string-value with an explicit UTF-8 charset. */
        fun encodedStringUtf8(s: String) {
            val body = Writer().apply { u8(0x80 or CHARSET_UTF8); textString(s) }.toByteArray()
            valueLength(body.size); bytes(body)
        }
        fun toByteArray(): ByteArray = out.toByteArray()
        val size: Int get() = out.size()
    }
}

/** Works out who is in an MMS conversation (everyone except this phone). */
object MmsRecipients {
    /**
     * [selfNumbers] are this phone's own numbers when known. If unknown and the message was sent
     * to exactly one number, that number is this phone.
     */
    fun participants(from: String?, to: List<String>, cc: List<String>, selfNumbers: Collection<String>): List<String> {
        val selfKeys = selfNumbers.map { AddressKey.of(it) }.filter { it.isNotEmpty() }.toSet()
        val all = buildList {
            from?.takeIf { it.isNotBlank() && !it.equals("insert-address-token", true) }?.let { add(it) }
            addAll(to); addAll(cc)
        }
        val seen = HashSet<String>()
        var out = all.filter { a -> val k = AddressKey.of(a); k.isNotEmpty() && k !in selfKeys && seen.add(k) }
        if (selfKeys.isEmpty() && to.size == 1 && cc.isEmpty() && from != null && !AddressKey.same(from, to[0])) {
            out = out.filterNot { AddressKey.same(it, to[0]) }
        }
        return out
    }

    /** Snippet for the Buddy List row / notification. */
    fun snippet(text: String?, subject: String?, mediaTypes: List<String>): String {
        val t = text?.trim().orEmpty()
        if (t.isNotEmpty()) return t
        subject?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return when {
            mediaTypes.any { it.startsWith("image/", true) } -> if (mediaTypes.count { it.startsWith("image/", true) } > 1) "[Pictures]" else "[Picture]"
            mediaTypes.any { it.startsWith("video/", true) } -> "[Video]"
            mediaTypes.any { it.startsWith("audio/", true) } -> "[Audio]"
            mediaTypes.any { it.contains("vcard", true) } -> "[Contact card]"
            mediaTypes.isNotEmpty() -> "[Attachment]"
            else -> "[Picture message]"
        }
    }
}
