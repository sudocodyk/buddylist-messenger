package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.BlueBubblesClient
import com.sudocodyk.buddylist.data.Chat
import com.sudocodyk.buddylist.data.Handle
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.domain.Channel
import com.sudocodyk.buddylist.domain.ConversationMerge
import com.sudocodyk.buddylist.domain.MessageDeduplicator
import com.sudocodyk.buddylist.domain.SendDiagnostics
import com.sudocodyk.buddylist.domain.UnifiedTranscript
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V203BlueBubblesSendFixTest {

    private fun dm(guid: String, addr: String, ts: Long, text: String) = Chat(
        guid = guid,
        displayName = null,
        chatIdentifier = addr,
        style = 45,
        participants = listOf(Handle(addr)),
        lastMessage = Message("m-$guid-$ts", text, isFromMe = true, dateCreated = ts, chatGuid = guid),
    )

    @Test
    fun smsChatWithNewerMessageNeverHijacksImessageGuid() {
        val dan = "+14805550142"
        val im = dm("iMessage;-;+14805550142", dan, 1_000L, "older iMessage")
        val sms = dm("SMS;-;+14805550142", dan, 2_000L, "newer SMS on Mac")

        // Both orderings must pick iMessage;-; as imessageGuid while keeping both in bbGuids
        for (order in listOf(listOf(im, sms), listOf(sms, im))) {
            val convs = ConversationMerge.merge(
                chats = order,
                sms = emptyList(),
                contactName = { "Dan" },
                bbUnread = mapOf(im.guid to 1, sms.guid to 2),
            )
            assertEquals(1, convs.size)
            val c = convs.single()
            assertEquals("iMessage;-;+14805550142", c.imessageGuid)
            assertEquals(setOf(im.guid, sms.guid), c.bbGuids.toSet())
            assertEquals(2_000L, c.lastActivity)
            assertEquals("newer SMS on Mac", c.preview)
            assertEquals(3, c.unread)
        }
    }

    @Test
    fun newerImessageChatBeatsOlderImessageEvenWhenSmsIsNewestOverall() {
        val dan = "+14805550142"
        val smsNewest = dm("SMS;-;+14805550142", dan, 3_000L, "sms newest")
        val imOlder = dm("iMessage;-;+14805550142", dan, 1_000L, "im older")
        val anyNewer = dm("any;-;+14805550142", dan, 2_000L, "any newer")

        val convs = ConversationMerge.merge(
            chats = listOf(smsNewest, imOlder, anyNewer),
            sms = emptyList(),
            contactName = { "Dan" },
        )
        val c = convs.single()
        assertEquals("any;-;+14805550142", c.imessageGuid)
        assertEquals(3_000L, c.lastActivity)
        assertEquals("sms newest", c.preview)
        assertEquals(setOf(smsNewest.guid, imOlder.guid, anyNewer.guid), c.bbGuids.toSet())
    }

    @Test
    fun preferredChatRanksImessageAndAnyAboveRcsAndSms() {
        val dan = "+14805550142"
        val sms = dm("SMS;-;+14805550142", dan, 9_000L, "sms")
        val rcs = dm("RCS;-;+14805550142", dan, 8_000L, "rcs")
        val im = dm("iMessage;-;+14805550142", dan, 1_000L, "im")
        assertEquals(im.guid, SendDiagnostics.preferredChat(listOf(sms, rcs, im))?.guid)
        assertEquals(rcs.guid, SendDiagnostics.preferredChat(listOf(sms, rcs))?.guid)
    }

    @Test
    fun serverErrorExtractsAppleErrorCodeAndDetailMessage() {
        val json = JSONObject(
            """{
              "status": 500,
              "message": "Message sent with an error. See attached message",
              "error": { "type": "IMessage Error", "message": "Message failed to send!" },
              "data": { "guid": "p:0/abc", "error": 33, "text": "Second test" }
            }"""
        )
        val err = BlueBubblesClient.serverError(500, json)
        assertEquals(500, err.code)
        assertEquals("Message sent with an error. See attached message", err.message)
        assertEquals(33, err.appleError)
        assertEquals("Message failed to send!", err.detail)
        assertTrue(SendDiagnostics.appleErrorText(33).contains("signed in"))
        assertTrue(SendDiagnostics.appleErrorText(22).contains("reachable"))
    }

    @Test
    fun serverErrorHandlesZeroAndMissingAppleError() {
        val json = JSONObject(
            """{
              "status": 500,
              "message": "Failed to send message!",
              "error": { "message": "Failed to send message!" },
              "data": { "error": 0 }
            }"""
        )
        val err = BlueBubblesClient.serverError(500, json)
        assertNull(err.appleError)
        assertNull(err.detail)
    }

    @Test
    fun failedOnServerAndFailureLabelsDetectAppleErrorsOnConfirmedMessages() {
        val serverErr = Message(
            guid = "p:0/real-guid",
            text = "Second test",
            isFromMe = true,
            dateCreated = 1_000L,
            chatGuid = "iMessage;-;+14805550142",
            error = 33,
            localState = Message.LocalState.CONFIRMED,
        )
        assertTrue(SendDiagnostics.failedOnServer(serverErr))
        assertTrue(SendDiagnostics.isFailed(serverErr))
        assertEquals("! Not delivered (code 33) · Tap to retry", SendDiagnostics.failureLabel(serverErr))
        val detail = SendDiagnostics.failureDetail(serverErr)
        assertNotNull(detail)
        assertTrue(detail!!.contains("code 33"))
        assertTrue(detail.contains("iMessage;-;+14805550142"))

        val incoming = serverErr.copy(isFromMe = false)
        assertFalse(SendDiagnostics.failedOnServer(incoming))
        assertFalse(SendDiagnostics.isFailed(incoming))
    }

    @Test
    fun deduplicatorPreservesServerErrorAndLocalErrorAcrossMerges() {
        val temp = "temp-123"
        val pending = Message(
            guid = temp,
            text = "Hello Dan",
            isFromMe = true,
            dateCreated = 1_000L,
            chatGuid = "iMessage;-;+14805550142",
            tempGuid = temp,
            localState = Message.LocalState.SENDING,
        )
        val rejected = Message(
            guid = "p:0/srv-1",
            text = "Hello Dan",
            isFromMe = true,
            dateCreated = 1_005L,
            chatGuid = "iMessage;-;+14805550142",
            tempGuid = temp,
            error = 33,
            localState = Message.LocalState.FAILED,
            localError = "Code 33 diagnostic",
        )
        val merged1 = MessageDeduplicator.mergeSingle(listOf(pending), rejected)
        assertEquals(1, merged1.size)
        assertEquals(Message.LocalState.FAILED, merged1.single().localState)
        assertEquals(33, merged1.single().error)
        assertEquals("Code 33 diagnostic", merged1.single().localError)

        // Later history refresh returns the same server message with CONFIRMED localState + error=33
        val historyCopy = rejected.copy(localState = Message.LocalState.CONFIRMED, localError = null)
        val merged2 = MessageDeduplicator.mergeSingle(merged1, historyCopy)
        assertEquals(1, merged2.size)
        assertEquals(Message.LocalState.FAILED, merged2.single().localState)
        assertEquals(33, merged2.single().error)
        assertEquals("Code 33 diagnostic", merged2.single().localError)
    }

    @Test
    fun macSmsChatMessagesAreColoredSmsNotImessageAndNotMarkedAndroid() {
        val macSms = Message("p:0/sms-1", "hi", true, 1_000L, chatGuid = "SMS;-;+14805550142")
        val macIm = Message("p:0/im-1", "hi", true, 1_000L, chatGuid = "iMessage;-;+14805550142")
        val androidSms = Message("sms:42", "hi", true, 1_000L, chatGuid = "14805550142")

        assertEquals(Channel.SMS, UnifiedTranscript.channelOf(macSms))
        assertFalse(UnifiedTranscript.isAndroid(macSms))

        assertEquals(Channel.IMESSAGE, UnifiedTranscript.channelOf(macIm))
        assertFalse(UnifiedTranscript.isAndroid(macIm))

        assertEquals(Channel.SMS, UnifiedTranscript.channelOf(androidSms))
        assertTrue(UnifiedTranscript.isAndroid(androidSms))
    }
}
