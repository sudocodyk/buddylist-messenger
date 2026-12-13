package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.BbJson
import com.sudocodyk.buddylist.data.BlueBubblesClient
import com.sudocodyk.buddylist.data.LocalStore
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.Emoticons
import com.sudocodyk.buddylist.domain.LocalData
import com.sudocodyk.buddylist.domain.Presence
import com.sudocodyk.buddylist.domain.SectionKind
import com.sudocodyk.buddylist.domain.Smiley
import com.sudocodyk.buddylist.domain.TextPiece
import com.sudocodyk.buddylist.domain.ThemeId
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.domain.TranscriptLine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    // Shapes copied from bluebubbles-server ChatSerializer / MessageSerializer / HandleSerializer output.
    private val chatJson = """
        {"originalROWID":12,"guid":"iMessage;-;+15551234567","style":45,"chatIdentifier":"+15551234567","isArchived":false,
         "displayName":null,"participants":[{"originalROWID":3,"address":"+15551234567","service":"iMessage","uncanonicalizedId":null,"country":"us"}],
         "isFiltered":false,"groupId":null,"properties":null,"lastAddressedHandle":null,
         "lastMessage":{"originalROWID":99,"guid":"ABC-1","text":"hey!! ￼","attributedBody":null,
            "handle":{"originalROWID":3,"address":"+15551234567","service":"iMessage"},"handleId":3,"otherHandle":0,
            "attachments":[{"originalROWID":5,"guid":"ATT-1","uti":"public.jpeg","mimeType":"image/jpeg","transferName":"IMG_0001.jpeg","totalBytes":12345,"height":480,"width":640}],
            "subject":null,"error":0,"dateCreated":1765650000000,"dateRead":null,"dateDelivered":null,"isDelivered":true,"isFromMe":false,
            "itemType":0,"groupTitle":null,"groupActionType":0,"balloonBundleId":null,"associatedMessageGuid":null,"associatedMessageType":null,
            "expressiveSendStyleId":null,"threadOriginatorGuid":null,"hasPayloadData":false,"dateEdited":null,"dateRetracted":null,"partCount":1}}
    """.trimIndent()

    @Test fun parsesChatWithLastMessage() {
        val c = BbJson.chat(JSONObject(chatJson))!!
        assertEquals("iMessage;-;+15551234567", c.guid)
        assertFalse(c.isGroup)
        assertNull(c.displayName)
        assertEquals("+15551234567", c.participants.single().address)
        val m = c.lastMessage!!
        assertEquals("hey!!", m.cleanText)
        assertEquals(c.guid, m.chatGuid)
        assertEquals("+15551234567", m.handleAddress)
        assertTrue(m.attachments.single().isImage)
        assertEquals(640, m.attachments.single().width)
        assertFalse(m.isReaction)
        assertNull(m.dateEdited)
    }

    @Test fun parsesSocketMessageWithChats() {
        val j = JSONObject("""{"guid":"G2","text":"yo","isFromMe":false,"dateCreated":5,"handle":{"address":"a@b.com"},
            "chats":[{"guid":"iMessage;+;chat123","style":43}],"associatedMessageGuid":"p:0/G1","associatedMessageType":"love"}""")
        val m = BbJson.message(j)!!
        assertEquals("iMessage;+;chat123", m.chatGuid)
        assertTrue(m.isReaction)
        assertEquals("G1", Transcript.targetGuid(m.associatedMessageGuid!!))
        assertEquals("G1", Transcript.targetGuid("bp:G1"))
    }

    @Test fun parsesContactsWithBothAddressShapes() {
        val c = BbJson.contact(JSONObject("""{"firstName":"Jenny","lastName":"Smith","displayName":null,
            "phoneNumbers":[{"address":"+1 (555) 123-4567"}],"emails":["jen@example.com"]}"""))!!
        assertEquals("Jenny Smith", c.displayName)
        assertEquals(listOf("+1 (555) 123-4567"), c.phoneNumbers)
        assertEquals(listOf("jen@example.com"), c.emails)
    }

    @Test fun normalizesServerUrls() {
        assertEquals("https://abc.ngrok.app/", BlueBubblesClient.normalizeUrl(" abc.ngrok.app/ ").toString())
        assertEquals("http://192.168.1.20:1234/", BlueBubblesClient.normalizeUrl("192.168.1.20:1234").toString())
        assertEquals("https://x.trycloudflare.com/", BlueBubblesClient.normalizeUrl("https://x.trycloudflare.com/api/v1").toString())
        assertNull(BlueBubblesClient.normalizeUrl("   "))
    }

    @Test fun presenceWindows() {
        val now = 10_000_000_000L
        assertEquals(Presence.ONLINE, BuddyLogic.presence(now - 5 * 60_000, now, 30, 6))
        assertEquals(Presence.AWAY, BuddyLogic.presence(now - 2 * 3_600_000, now, 30, 6))
        assertEquals(Presence.OFFLINE, BuddyLogic.presence(now - 7 * 3_600_000, now, 30, 6))
        assertEquals(Presence.OFFLINE, BuddyLogic.presence(null, now, 30, 6))
        assertTrue(BuddyLogic.isSignOn(null, now, 30))
        assertTrue(BuddyLogic.isSignOn(now - 31 * 60_000, now, 30))
        assertFalse(BuddyLogic.isSignOn(now - 5 * 60_000, now, 30))
    }

    @Test fun screenNamesAndAddresses() {
        assertEquals("JennySmith", BuddyLogic.squash("Jenny Smith"))
        assertEquals("5551234567", BuddyLogic.normalizeAddress("+1 (555) 123-4567"))
        assertEquals("(555) 123-4567", BuddyLogic.prettyAddress("+15551234567"))
        assertEquals("jen", BuddyLogic.defaultScreenName("jen@example.com", null))
        assertEquals("2h 5m", BuddyLogic.idleLabel(125))
        assertEquals("42m", BuddyLogic.idleLabel(42))
    }

    @Test fun buddyListSections() {
        val now = 1_765_650_000_000L + 60_000
        val chat = BbJson.chat(JSONObject(chatJson))!!
        val group = BbJson.chat(JSONObject("""{"guid":"iMessage;+;chat9","style":43,"displayName":"Band",
            "participants":[{"address":"+15550000001"},{"address":"+15550000002"}]}"""))!!
        val local = LocalData(assignments = mapOf(chat.guid to "Family"), aliases = mapOf(chat.guid to "xXJenXx"))
        val buddies = BuddyLogic.buildBuddies(listOf(chat, group), { if (it.endsWith("4567")) "Jenny Smith" else null },
            mapOf(chat.guid to chat.lastActivity), emptyMap(), local, now)
        val jen = buddies.first { !it.isGroupChat }
        assertEquals("xXJenXx", jen.screenName)
        assertEquals("Jenny Smith", jen.realName)
        assertEquals(Presence.ONLINE, jen.presence)
        val sections = BuddyLogic.onlineSections(buddies, local)
        val fam = sections.first { it.key == "Family" }
        assertEquals("Family (1/1)", fam.header)
        assertEquals("Buddies (0/0)", sections.first { it.key == "Buddies" }.header)
        assertTrue(sections.none { it.key == BuddyLogic.RECENT })
        assertEquals(SectionKind.OFFLINE, sections.last().kind)
        assertEquals("Offline (1)", sections.last().header) // the quiet group chat
        assertEquals("Band", buddies.first { it.isGroupChat }.screenName)
    }

    @Test fun transcriptRendersReactionsEditsAndUnsends() {
        val base = com.sudocodyk.buddylist.data.Message(guid = "M1", text = "want pizza tonight?", isFromMe = true, dateCreated = 1000)
        val reply = base.copy(guid = "M2", text = "yes!!", isFromMe = false, handleAddress = "+15551234567", dateCreated = 2000, dateEdited = 2500)
        val like = base.copy(guid = "M3", text = "Liked “want pizza tonight?”", isFromMe = false, handleAddress = "+15551234567",
            dateCreated = 3000, associatedMessageGuid = "p:0/M1", associatedMessageType = "like")
        val unsent = base.copy(guid = "M4", text = "", isFromMe = false, handleAddress = "+15551234567", dateCreated = 4000, dateRetracted = 4100)
        val rename = base.copy(guid = "M5", text = null, isFromMe = false, handleAddress = "+15551234567", dateCreated = 5000, itemType = 2, groupTitle = "Pizza Crew")
        val lines = Transcript.build(listOf(base, reply, like, unsent, rename), "CodyH") { "xXJenXx" }
        val ims = lines.filterIsInstance<TranscriptLine.Im>()
        assertEquals(listOf("CodyH", "xXJenXx"), ims.map { it.sender })
        assertTrue(ims[1].edited)
        val notices = lines.filterIsInstance<TranscriptLine.Notice>().map { it.text }
        assertEquals("xXJenXx liked “want pizza tonight?”", notices[0])
        assertEquals("xXJenXx unsent a message", notices[1])
        assertEquals("xXJenXx named the conversation “Pizza Crew”", notices[2])
        assertEquals("removed a heart from", Transcript.reactionVerb("3000", null))
    }

    @Test fun awayPlaceholders() {
        val s = Transcript.expandAway("Brb %n!", "xXJenXx", 0)
        assertEquals("Brb xXJenXx!", s)
        assertFalse(Transcript.expandAway("%d %t", "x", 0).contains("%"))
    }

    @Test fun emoticonsParseOnlyStandalone() {
        val pieces = Emoticons.parse("hi :-) see http://x.com/:-)foo O:-) ok :P")
        val faces = pieces.filterIsInstance<TextPiece.Face>().map { it.smiley }
        assertEquals(listOf(Smiley.SMILE, Smiley.INNOCENT, Smiley.TONGUE), faces)
        assertEquals("hi :-) see http://x.com/:-)foo O:-) ok :P", pieces.joinToString("") { when (it) { is TextPiece.Plain -> it.text; is TextPiece.Face -> it.code } })
    }

    @Test fun localDataRoundTrips() {
        val d = LocalData(
            groups = listOf("Buddies", "Band"), assignments = mapOf("g1" to "Band"), aliases = mapOf("g1" to "xXDrummerXx"),
            collapsed = setOf("Offline"), activeAway = AwayMessage("Sleeping", "zzz %n"),
        ).let { it.copy(settings = it.settings.copy(theme = ThemeId.SIDEKICK, onlineMinutes = 45), textStyle = it.textStyle.copy(bold = true, color = 0xFF0000FF)) }
        val back = LocalStore.fromJson(JSONObject(LocalStore.toJson(d).toString()))
        assertEquals(d, back)
        assertNotNull(back.activeAway)
    }

    @Test fun soundEventsHaveUniqueKeysMatchingRawResources() {
        val keys = com.sudocodyk.buddylist.platform.Sounds.Fx.entries.map { it.key }
        assertEquals(4, keys.toSet().size)
        assertEquals(setOf("door_open", "door_close", "im_receive", "im_send"), keys.toSet())
    }
}
