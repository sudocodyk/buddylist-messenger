package com.sudocodyk.buddylist.domain

import com.sudocodyk.buddylist.data.Message
import kotlin.math.abs

/**
 * Display-only reconciliation and deduplication for outgoing sent messages.
 *
 * Recipients never receive duplicates — this strictly prevents optimistic local sent bubbles
 * from appearing twice on Cody's own screen when BlueBubbles Socket.IO echoes, REST responses,
 * history refreshes, or Telephony SMS provider updates arrive.
 */
object MessageDeduplicator {
    /** Two outgoing copies within this window with identical content are the same sent message. */
    const val ECHO_WINDOW_MS = 120_000L

    fun isOptimisticGuid(guid: String): Boolean =
        guid.startsWith("temp-") || guid.startsWith("local-")

    fun isOptimistic(m: Message): Boolean =
        m.localState == Message.LocalState.SENDING || isOptimisticGuid(m.guid)

    fun normalizeText(text: String?): String =
        text.orEmpty()
            .replace("\uFFFC", "")
            .replace("\r\n", "\n")
            .trim()

    private fun sameContent(a: Message, b: Message): Boolean {
        val ta = normalizeText(a.cleanText)
        val tb = normalizeText(b.cleanText)
        if (ta.isNotEmpty() || tb.isNotEmpty()) return ta == tb
        // Attachment-only messages: match by attachment count and display name when available.
        if (a.attachments.isEmpty() || b.attachments.isEmpty()) return false
        if (a.attachments.size != b.attachments.size) return false
        val namesA = a.attachments.map { it.displayName.lowercase() }.sorted()
        val namesB = b.attachments.map { it.displayName.lowercase() }.sorted()
        return namesA == namesB || a.attachments.size == 1
    }

    private fun withinWindow(a: Message, b: Message, windowMs: Long = ECHO_WINDOW_MS): Boolean {
        if (a.dateCreated <= 0L || b.dateCreated <= 0L) return true
        return abs(a.dateCreated - b.dateCreated) <= windowMs
    }

    /**
     * A stale optimistic copy: a local temp bubble that is no longer in flight (e.g. sendText returned
     * null and the bubble was marked CONFIRMED while it still carries its temp guid).
     */
    private fun isStaleOptimistic(m: Message): Boolean =
        isOptimisticGuid(m.guid) && m.localState != Message.LocalState.SENDING

    private fun isEchoOfOptimistic(existing: Message, incoming: Message): Boolean {
        if (!existing.isFromMe || !incoming.isFromMe) return false
        // Match either direction: existing is optimistic & incoming is confirmed server echo,
        // or existing is confirmed server echo & incoming is a stale optimistic bubble.
        val oneOptimistic = isOptimistic(existing) != isOptimistic(incoming)
        if (!oneOptimistic) return false
        // A bubble that is still SENDING is a live, intentional send. Its own echo is reconciled in
        // mergeSingle (by tempGuid, or by content against the in-flight bubble). It must never be
        // swallowed on display by an earlier confirmed message with the same text, which is what
        // made an intentional second identical send briefly disappear.
        val optimistic = if (isOptimistic(existing)) existing else incoming
        if (optimistic.localState == Message.LocalState.SENDING) return false
        return sameContent(existing, incoming) && withinWindow(existing, incoming)
    }

    /** True when [confirmed] is the server copy that carries [optimistic]'s temp guid. */
    private fun linkedByTempGuid(optimistic: Message, confirmed: Message): Boolean {
        val t = confirmed.tempGuid?.takeIf { it.isNotBlank() } ?: return false
        return t == optimistic.guid || t == optimistic.tempGuid
    }

    /**
     * Merges a single incoming/updated [m] into [list], reconciling optimistic local sent bubbles
     * with confirmed server echoes by guid, tempGuid, or outgoing content+timestamp window.
     */
    fun mergeSingle(list: List<Message>, m: Message): List<Message> {
        // 1. Exact guid match
        var idx = list.indexOfFirst { it.guid == m.guid }
        // 2. tempGuid match in either direction
        if (idx < 0 && !m.tempGuid.isNullOrBlank()) {
            idx = list.indexOfFirst { it.guid == m.tempGuid || it.tempGuid == m.tempGuid }
        }
        if (idx < 0) {
            idx = list.indexOfFirst { !it.tempGuid.isNullOrBlank() && it.tempGuid == m.guid }
        }
        // 3. Optimistic outgoing bubble matched against confirmed server echo (even if localState was already CONFIRMED)
        if (idx < 0 && m.isFromMe && !isOptimistic(m)) {
            // Incoming confirmed server echo: pair it 1-to-1 with ONE pending optimistic bubble.
            // Prefer a bubble explicitly linked by tempGuid, then the oldest in-flight (SENDING) bubble
            // with the same content, then a stale temp bubble. Older confirmed sends are never candidates,
            // so two intentional identical sends stay two messages.
            idx = list.indexOfFirst { it.isFromMe && isOptimistic(it) && linkedByTempGuid(it, m) }
            if (idx < 0) {
                idx = list.indexOfFirst {
                    it.isFromMe && it.localState == Message.LocalState.SENDING &&
                        sameContent(it, m) && withinWindow(it, m)
                }
            }
            if (idx < 0) {
                idx = list.indexOfFirst {
                    it.isFromMe && isStaleOptimistic(it) && sameContent(it, m) && withinWindow(it, m)
                }
            }
        } else if (idx < 0 && m.isFromMe) {
            idx = list.indexOfLast { isEchoOfOptimistic(it, m) }
        }

        if (idx >= 0) {
            val existing = list[idx]
            val winner = pickRicher(existing, m)
            val out = list.toMutableList()
            out[idx] = winner
            return deduplicateDisplay(out.sortedBy { if (it.dateCreated > 0) it.dateCreated else Long.MAX_VALUE })
        }

        val out = list.toMutableList()
        var pos = out.size
        while (pos > 0 && out[pos - 1].dateCreated > m.dateCreated && out[pos - 1].localState == Message.LocalState.CONFIRMED) pos--
        out.add(pos, m)
        return deduplicateDisplay(out)
    }

    /**
     * Collapses duplicate optimistic/confirmed outgoing pairs on display while preserving
     * intentionally repeated distinct confirmed messages sent back-to-back.
     */
    fun deduplicateDisplay(messages: List<Message>): List<Message> {
        if (messages.size <= 1) return messages
        val out = ArrayList<Message>(messages.size)
        val seenGuids = HashMap<String, Int>()
        val seenTempGuids = HashMap<String, Int>()

        for (m in messages) {
            // Exact guid duplicate
            val byGuid = seenGuids[m.guid]
            if (byGuid != null) {
                out[byGuid] = pickRicher(out[byGuid], m)
                continue
            }
            // tempGuid duplicate
            val byTemp = m.tempGuid?.takeIf { it.isNotBlank() }?.let { seenTempGuids[it] }
                ?: seenTempGuids[m.guid]
            if (byTemp != null) {
                out[byTemp] = pickRicher(out[byTemp], m)
                seenGuids[out[byTemp].guid] = byTemp
                continue
            }
            // Optimistic outgoing vs confirmed outgoing echo within window
            if (m.isFromMe) {
                val echoIdx = out.indexOfLast { isEchoOfOptimistic(it, m) }
                if (echoIdx >= 0) {
                    out[echoIdx] = pickRicher(out[echoIdx], m)
                    seenGuids[out[echoIdx].guid] = echoIdx
                    out[echoIdx].tempGuid?.takeIf { it.isNotBlank() }?.let { seenTempGuids[it] = echoIdx }
                    continue
                }
            }

            val newIdx = out.size
            out += m
            seenGuids[m.guid] = newIdx
            m.tempGuid?.takeIf { it.isNotBlank() }?.let { seenTempGuids[it] = newIdx }
        }
        return out
    }

    private fun pickRicher(a: Message, b: Message): Message {
        val aOpt = isOptimistic(a)
        val bOpt = isOptimistic(b)
        val primary = when {
            aOpt && !bOpt -> b
            !aOpt && bOpt -> a
            b.localState == Message.LocalState.CONFIRMED && a.localState != Message.LocalState.CONFIRMED -> b
            else -> b
        }
        val secondary = if (primary === a) b else a
        val effectiveError = if (primary.error != 0) primary.error else secondary.error
        val effectiveState = when {
            primary.isFromMe && effectiveError != 0 -> Message.LocalState.FAILED
            !isOptimistic(primary) -> Message.LocalState.CONFIRMED
            else -> primary.localState
        }
        return primary.copy(
            tempGuid = primary.tempGuid ?: secondary.tempGuid,
            dateDelivered = primary.dateDelivered ?: secondary.dateDelivered,
            dateRead = primary.dateRead ?: secondary.dateRead,
            attachments = primary.attachments.ifEmpty { secondary.attachments },
            error = effectiveError,
            localState = effectiveState,
            localError = primary.localError ?: secondary.localError,
        )
    }
}
