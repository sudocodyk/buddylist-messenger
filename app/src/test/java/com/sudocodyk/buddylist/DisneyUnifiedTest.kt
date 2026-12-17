package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.BuddyBookStore
import com.sudocodyk.buddylist.data.Chat
import com.sudocodyk.buddylist.data.Contact
import com.sudocodyk.buddylist.data.Handle
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.domain.AddressKey
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.AwayPolicy
import com.sudocodyk.buddylist.domain.BuddyBook
import com.sudocodyk.buddylist.domain.BuddyBookOps
import com.sudocodyk.buddylist.domain.BuddyHomeBuilder
import com.sudocodyk.buddylist.domain.BuddySearch
import com.sudocodyk.buddylist.domain.Channel
import com.sudocodyk.buddylist.domain.ChannelPolicy
import com.sudocodyk.buddylist.domain.Conversation
import com.sudocodyk.buddylist.domain.ConversationMerge
import com.sudocodyk.buddylist.domain.LocalData
import com.sudocodyk.buddylist.domain.ParkStatus
import com.sudocodyk.buddylist.domain.SearchHit
import com.sudocodyk.buddylist.domain.SmsMessage
import com.sudocodyk.buddylist.domain.SmsRole
import com.sudocodyk.buddylist.domain.SmsRoleState
import com.sudocodyk.buddylist.domain.SmsText
import com.sudocodyk.buddylist.domain.SmsThread
import com.sudocodyk.buddylist.domain.UnifiedTranscript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DisneyUnifiedTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = 1_765_650_000_000L
    private val dan = "+1 (480) 555-0142"

    private fun store() = BuddyBookStore(File(tmp.root, BuddyBookStore.FILE_NAME))
    private fun bbChat(addr: String, last: Long, text: String = "hey", fromMe: Boolean = false) =
        Chat("iMessage;-;$addr", null, addr, 45, listOf(Handle(addr)), Message("m-$addr-$last", text, fromMe, last, addr, "iMessage;-;$addr"))
    private fun conv(i: Int, last: Long) = Conversation(
        key = AddressKey.of("+1480555" + i.toString().padStart(4, '0')), title = "Person $i", address = "+1480555" + i.toString().padStart(4, '0'),
        imessageGuid = "iMessage;-;$i", smsThreadId = null, lastActivity = last, preview = "hi", unread = 0, isGroup = false,
    )

    // ---- 1. Durable Buddy List persistence ---------------------------------------------------------

    @Test fun savedBuddyListRoundTripsThroughDisk() {
        var book = BuddyBook()
        book = BuddyBookOps.pin(book, dan, "Dan", Channel.SMS, now)
        book = BuddyBookOps.pin(book, "jenny@example.com", "Jenny", Channel.IMESSAGE, now + 1, character = "Minnie")
        store().save(book)
        val back = store().load()
        assertEquals(book, back)
        assertEquals(listOf("Dan", "Jenny"), back.sorted.map { it.displayName })
        assertEquals("Minnie", back.sorted[1].character)
        assertEquals(Channel.SMS, back.find("4805550142")!!.channel)
    }

    @Test fun pinUnpinReorderRenameDeleteAllPersist() {
        val s = store()
        var b = BuddyBook()
        b = BuddyBookOps.pin(b, dan, "Dan", Channel.SMS, now); s.save(b)
        b = BuddyBookOps.pin(b, "+14805550100", "Mom", Channel.IMESSAGE, now); s.save(b)
        b = BuddyBookOps.pin(b, "+14805550101", "Tyler", Channel.SMS, now); s.save(b)
        assertEquals(listOf("Dan", "Mom", "Tyler"), s.load().sorted.map { it.displayName })
        b = BuddyBookOps.move(b, "+14805550101", -1); s.save(b)
        assertEquals(listOf("Dan", "Tyler", "Mom"), s.load().sorted.map { it.displayName })
        b = BuddyBookOps.moveToTop(b, "+14805550100"); s.save(b)
        assertEquals(listOf("Mom", "Dan", "Tyler"), s.load().sorted.map { it.displayName })
        b = BuddyBookOps.rename(b, dan, "Dan the Man"); s.save(b)
        assertEquals("Dan the Man", s.load().find("4805550142")!!.displayName)
        b = BuddyBookOps.unpin(b, "4805550100"); s.save(b)
        val back = s.load()
        assertEquals(listOf("Dan the Man", "Tyler"), back.sorted.map { it.displayName })
        assertEquals(listOf(0, 1), back.sorted.map { it.order })
    }

    @Test fun newPinsKeepDanAtNumberOne() {
        var b = BuddyBookOps.pin(BuddyBook(), dan, "Dan", Channel.SMS, now)
        repeat(5) { i -> b = BuddyBookOps.pin(b, "+1480555020$i", "Friend $i", Channel.SMS, now + i) }
        assertEquals("Dan", b.sorted.first().displayName)
        val home = BuddyHomeBuilder.build(b, emptyList())
        assertEquals("Dan", home.myBuddies.first().title)
    }

    @Test fun pinningTheSamePersonTwiceInAnotherFormatDoesNotDuplicate() {
        var b = BuddyBookOps.pin(BuddyBook(), dan, "Dan", Channel.SMS, now)
        b = BuddyBookOps.pin(b, "tel:4805550142", "Daniel", Channel.IMESSAGE, now + 5)
        b = BuddyBookOps.pin(b, "smsto:+14805550142", "", Channel.IMESSAGE, now + 6)
        assertEquals(1, b.buddies.size)
        assertEquals("Dan", b.buddies.single().displayName)
        assertEquals(Channel.SMS, b.buddies.single().channel)
    }

    @Test fun reconnectsAndChatRefreshesNeverTouchSavedBuddies() {
        val s = store()
        val saved = BuddyBookOps.pin(BuddyBook(), dan, "Dan", Channel.SMS, now)
        s.save(saved)
        val before = File(tmp.root, BuddyBookStore.FILE_NAME).readText()
        // BlueBubbles signs on, refreshes 1,000 chats, drops, reconnects with nothing, refreshes again.
        val big = (0 until 1000).map { conv(it, now - it * 1000L) }
        repeat(3) {
            BuddyHomeBuilder.build(s.load(), big)
            BuddyHomeBuilder.build(s.load(), emptyList())
            ConversationMerge.merge(emptyList(), emptyList(), { null })
        }
        assertEquals(before, File(tmp.root, BuddyBookStore.FILE_NAME).readText())
        // And Dan is still on the list even while iMessage is signed off with zero chats loaded.
        val offline = BuddyHomeBuilder.build(s.load(), emptyList())
        assertEquals(listOf("Dan"), offline.myBuddies.map { it.title })
        assertNull(offline.myBuddies.single().conversation)
    }

    @Test fun atomicSaveLeavesNoTempFileAndKeepsBackup() {
        val s = store()
        s.save(BuddyBookOps.pin(BuddyBook(), dan, "Dan", Channel.SMS, now))
        s.save(BuddyBookOps.pin(s.load(), "+14805550100", "Mom", Channel.SMS, now))
        assertFalse(File(tmp.root, BuddyBookStore.FILE_NAME + ".tmp").exists())
        assertTrue(File(tmp.root, BuddyBookStore.FILE_NAME + ".bak").exists())
    }

    @Test fun corruptMainFileFallsBackToBackupAndIsNotLost() {
        val s = store()
        s.save(BuddyBookOps.pin(BuddyBook(), dan, "Dan", Channel.SMS, now))
        s.save(BuddyBookOps.pin(s.load(), "+14805550100", "Mom", Channel.SMS, now))
        File(tmp.root, BuddyBookStore.FILE_NAME).writeText("{ half-writ")
        val back = s.load()
        assertEquals(listOf("Dan"), back.sorted.map { it.displayName }) // the previous good copy
        assertTrue(tmp.root.listFiles()!!.any { it.name.contains(".corrupt-") })
        // Saving again must not clobber the good backup with the broken file.
        s.save(BuddyBookOps.pin(back, "+14805550101", "Tyler", Channel.SMS, now))
        assertEquals(listOf("Dan", "Tyler"), s.load().sorted.map { it.displayName })
    }

    @Test fun missingFileLoadsEmptyBook() {
        assertEquals(BuddyBook(), store().load())
    }

    @Test fun legacyGroupAssignmentsMigrateOnce() {
        val local = LocalData(
            assignments = mapOf("iMessage;-;+14805550142" to "Buddies", "iMessage;+;chat9" to "Family"),
            aliases = mapOf("iMessage;-;+14805550142" to "DanTheMan"),
        )
        val b = BuddyBookOps.migrateLegacy(BuddyBook(), local.assignments, local.aliases, now)
        assertTrue(b.migratedLegacy)
        assertEquals(listOf("DanTheMan"), b.sorted.map { it.displayName })
        val again = BuddyBookOps.migrateLegacy(BuddyBookOps.unpin(b, dan), local.assignments, local.aliases, now)
        assertTrue(again.buddies.isEmpty()) // unpinning sticks; no re-import
    }

    @Test fun buddyListIsCappedAtMaximum() {
        var b = BuddyBook()
        repeat(BuddyBook.MAX_BUDDIES + 20) { i -> b = BuddyBookOps.pin(b, "+1480" + (5000000 + i), "P$i", Channel.SMS, now) }
        assertEquals(BuddyBook.MAX_BUDDIES, b.buddies.size)
    }

    // ---- 2. No 1,000-buddy dump ---------------------------------------------------------------------

    @Test fun recentChatsIsCappedAtTenEvenWithAThousandChats() {
        val book = BuddyBookOps.pin(BuddyBook(), "+14805550005", "Dan", Channel.SMS, now)
        val convs = (0 until 1000).map { conv(it, now - it * 60_000L) }
        val home = BuddyHomeBuilder.build(book, convs)
        assertEquals(listOf("Dan"), home.myBuddies.map { it.title })
        assertEquals(BuddyHomeBuilder.RECENT_CAP, home.recent.size)
        assertEquals(11, home.rowCount)
        assertEquals(989, home.moreRecent)
        assertTrue(home.recent.none { it.rowKey == AddressKey.of("+14805550005") }) // pinned people aren't repeated
        assertEquals((0 until 11).filter { it != 5 }.take(10).map { "Person $it" }, home.recent.map { it.title })
    }

    @Test fun capCannotBeRaisedAboveTen() {
        val home = BuddyHomeBuilder.build(BuddyBook(), (0 until 500).map { conv(it, now - it) }, cap = 1000)
        assertEquals(10, home.recent.size)
    }

    @Test fun chatsWithNoActivityNeverShow() {
        val home = BuddyHomeBuilder.build(BuddyBook(), listOf(conv(1, 0L), conv(2, now)))
        assertEquals(listOf("Person 2"), home.recent.map { it.title })
    }

    @Test fun phonebookIsOnlyReachableThroughSearchAndSearchIsCapped() {
        val contacts = (0 until 1000).map { Contact("Contact Number $it", listOf("+1602555" + it.toString().padStart(4, '0')), emptyList()) }
        assertTrue(BuddySearch.search("", contacts, emptyList(), BuddyBook()).isEmpty())
        assertTrue(BuddySearch.search("   ", contacts, emptyList(), BuddyBook()).isEmpty())
        val hits = BuddySearch.search("contact", contacts, emptyList(), BuddyBook())
        assertEquals(BuddySearch.MAX_RESULTS, hits.size)
        // The home screen has no contacts input at all: 1,000 contacts + 0 chats = empty list.
        assertEquals(0, BuddyHomeBuilder.build(BuddyBook(), emptyList()).rowCount)
    }

    @Test fun searchFindsDanByNameOrDigitsAndOffersNewNumbers() {
        val contacts = listOf(Contact("Dan Rivera", listOf(dan), emptyList()), Contact("Danielle", listOf("+16025550199"), emptyList()), Contact("Mom", listOf("+16025550100"), emptyList()))
        val byName = BuddySearch.search("dan", contacts, emptyList(), BuddyBook())
        assertEquals(listOf("Dan Rivera", "Danielle"), byName.map { it.name })
        assertEquals("Dan Rivera", BuddySearch.search("0142", contacts, emptyList(), BuddyBook()).single().name)
        val fresh = BuddySearch.search("(602) 555-7777", contacts, emptyList(), BuddyBook())
        assertEquals(SearchHit.Source.NEW, fresh.first().source)
        val saved = BuddyBookOps.pin(BuddyBook(), dan, "Dan", Channel.SMS, now)
        assertTrue(BuddySearch.search("dan", contacts, emptyList(), saved).first { it.name == "Dan Rivera" }.isSaved)
    }

    // ---- 3. Unified iMessage + SMS ------------------------------------------------------------------

    @Test fun phoneNumbersNormaliseAcrossFormats() {
        val k = "4805550142"
        listOf("+1 (480) 555-0142", "14805550142", "480-555-0142", "tel:+14805550142", "smsto:4805550142", "sms:+1%20480%20555%200142?body=hi", "mmsto:(480)555-0142")
            .forEach { assertEquals(it, k, AddressKey.of(it)) }
        assertEquals("dan@example.com", AddressKey.of("Dan@Example.COM"))
        assertEquals("72975", AddressKey.of("72975"))
        assertTrue(AddressKey.isPhone("+1 (480) 555-0142"))
        assertFalse(AddressKey.isPhone("dan@example.com"))
        assertTrue(AddressKey.isEmail("dan@example.com"))
        assertTrue(AddressKey.same("+14805550142", "(480) 555-0142"))
    }

    @Test fun iMessageAndSmsForTheSamePersonMergeIntoOneConversation() {
        val chats = listOf(bbChat("+14805550142", now - 60_000, "see you at epcot"), bbChat("+16025550100", now - 3_600_000))
        val sms = listOf(SmsThread(7, "480-555-0142", "running late", now, unread = 2), SmsThread(9, "+15205550123", "code 1234", now - 10))
        val convs = ConversationMerge.merge(chats, sms, { if (AddressKey.same(it, dan)) "Dan Rivera" else null }, mapOf("iMessage;-;+14805550142" to 1))
        assertEquals(3, convs.size)
        val d = convs.first()
        assertEquals("4805550142", d.key)
        assertEquals("Dan Rivera", d.title)
        assertEquals(setOf(Channel.IMESSAGE, Channel.SMS), d.channels)
        assertEquals("iMessage;-;+14805550142", d.imessageGuid)
        assertEquals(7L, d.smsThreadId)
        assertEquals("running late", d.preview) // SMS was newer
        assertEquals(3, d.unread)
        assertEquals(now, d.lastActivity)
        assertEquals(setOf(Channel.SMS), convs.first { it.key == "5205550123" }.channels)
    }

    @Test fun groupChatsKeepTheirOwnKey() {
        val g = Chat("iMessage;+;chat1", "Park Crew", null, 43, listOf(Handle("+14805550142"), Handle("+16025550100")), Message("g", "rope drop!", false, now, "+14805550142", "iMessage;+;chat1"))
        val convs = ConversationMerge.merge(listOf(g), emptyList(), { null })
        assertEquals("bb:iMessage;+;chat1", convs.single().key)
        assertTrue(convs.single().isGroup)
        assertEquals("Park Crew", convs.single().title)
    }

    @Test fun channelPolicyPicksAndTogglesSensibly() {
        val both = Conversation("4805550142", "Dan", dan, "iMessage;-;+14805550142", 7, now, "", 0, false)
        assertEquals(listOf(Channel.IMESSAGE, Channel.SMS), ChannelPolicy.available(both, null, imessageReady = true, smsReady = true))
        assertEquals(Channel.IMESSAGE, ChannelPolicy.preferred(both, null, null, true, true))
        val savedSms = BuddyBookOps.pin(BuddyBook(), dan, "Dan", Channel.SMS, now).buddies.single()
        assertEquals(Channel.SMS, ChannelPolicy.preferred(both, savedSms, null, true, true))
        // iMessage signed off: SMS still works.
        assertEquals(listOf(Channel.SMS), ChannelPolicy.available(both, null, imessageReady = false, smsReady = true))
        // Email can't go over SMS.
        assertEquals(listOf(Channel.IMESSAGE), ChannelPolicy.available(null, "dan@example.com", true, true))
        assertNull(ChannelPolicy.preferred(null, null, "dan@example.com", false, true))
        // Saved buddy with no conversation yet and no BlueBubbles: SMS.
        assertEquals(Channel.SMS, ChannelPolicy.preferred(null, savedSms, dan, false, true))
    }

    @Test fun unifiedTranscriptInterleavesBothChannelsByTime() {
        val bb = listOf(Message("A", "imsg 1", false, now - 3000, dan, "g"), Message("C", "imsg 2", true, now - 1000, null, "g"))
        val sms = listOf(SmsMessage(11, 7, dan, "sms 1", now - 2000, 1))
        val pending = listOf(SmsMessage(-5, -1, dan, "on my way", now, 4))
        val merged = UnifiedTranscript.merge(bb, sms, pending, "4805550142")
        assertEquals(listOf("imsg 1", "sms 1", "imsg 2", "on my way"), merged.map { it.text })
        assertEquals(listOf(Channel.IMESSAGE, Channel.SMS, Channel.IMESSAGE, Channel.SMS), merged.map { UnifiedTranscript.channelOf(it) })
        assertEquals(Message.LocalState.SENDING, merged.last().localState)
        // Once the provider has the sent row, the optimistic copy disappears.
        val stored = sms + SmsMessage(12, 7, dan, "on my way", now + 800, 2)
        assertTrue(UnifiedTranscript.stillPending(pending, stored).isEmpty())
        assertEquals(1, UnifiedTranscript.merge(bb, stored, pending, "k").count { it.text == "on my way" })
    }

    // ---- 4. SMS multipart + ROLE_SMS ----------------------------------------------------------------

    @Test fun gsmSegmentsSplitAt160Then153() {
        assertEquals(0, SmsText.segments("").size)
        assertEquals(1, SmsText.segments("a".repeat(160)).size)
        val two = SmsText.segments("a".repeat(161))
        assertEquals(listOf(153, 8), two.map { it.length })
        assertEquals(3, SmsText.segments("b".repeat(307)).size)
        assertEquals("a".repeat(161), two.joinToString(""))
        assertEquals("1/160", SmsText.counter("a"))
        assertEquals("2 SMS · 145 left", SmsText.counter("a".repeat(161)))
    }

    @Test fun gsmExtensionCharactersCountDouble() {
        assertTrue(SmsText.isGsm7("Meet at {gate} ~ 5€"))
        assertEquals(1, SmsText.segments("[".repeat(80)).size)   // 160 septets
        assertEquals(2, SmsText.segments("[".repeat(81)).size)   // 162 septets
    }

    @Test fun unicodeUsesSeventyAndNeverSplitsEmoji() {
        assertFalse(SmsText.isGsm7("Dole Whip 🍍"))
        assertEquals(1, SmsText.segments("é漢".repeat(35)).size)
        val emoji = "🏰".repeat(40) // 80 UTF-16 units
        val parts = SmsText.segments(emoji)
        assertEquals(2, parts.size)
        parts.forEach { p -> assertFalse(Character.isHighSurrogate(p.last())); assertFalse(Character.isLowSurrogate(p.first())) }
        assertEquals(emoji, parts.joinToString(""))
    }

    @Test fun smsRoleStateDrivesBannerAndProviderWrites() {
        assertEquals(SmsRoleState.DEFAULT, SmsRole.resolve(hasTelephony = true, roleAvailable = true, roleHeld = true))
        assertEquals(SmsRoleState.NOT_DEFAULT, SmsRole.resolve(true, true, false))
        assertEquals(SmsRoleState.UNAVAILABLE, SmsRole.resolve(false, true, false))
        assertEquals(SmsRoleState.UNAVAILABLE, SmsRole.resolve(true, false, false))
        assertTrue(SmsRole.showBanner(SmsRoleState.NOT_DEFAULT))
        assertFalse(SmsRole.showBanner(SmsRoleState.DEFAULT)) // hidden once we're default
        assertFalse(SmsRole.showBanner(SmsRoleState.UNAVAILABLE))
        assertTrue(SmsRole.mustWriteProvider(SmsRoleState.DEFAULT))
        assertFalse(SmsRole.mustWriteProvider(SmsRoleState.NOT_DEFAULT))
    }

    @Test fun manifestDeclaresEverythingRoleSmsNeeds() {
        val f = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.isFile }
        val m = f.readText()
        listOf(
            "android.provider.Telephony.SMS_DELIVER", "android.permission.BROADCAST_SMS",
            "android.provider.Telephony.WAP_PUSH_DELIVER", "android.permission.BROADCAST_WAP_PUSH", "application/vnd.wap.mms-message",
            "android.intent.action.RESPOND_VIA_MESSAGE", "android.permission.SEND_RESPOND_VIA_MESSAGE",
            "android.intent.action.SENDTO", "android.intent.action.SEND", "android.intent.action.VIEW",
            "android:scheme=\"sms\"", "android:scheme=\"smsto\"", "android:scheme=\"mms\"", "android:scheme=\"mmsto\"",
            "android.permission.SEND_SMS", "android.permission.READ_SMS", "android.permission.RECEIVE_SMS",
            "@xml/backup_rules", "android:allowBackup=\"false\"",
        ).forEach { assertTrue("manifest missing $it", m.contains(it)) }
        val rules = File(f.parentFile, "res/xml/backup_rules.xml").readText()
        assertTrue(rules.contains("buddylist_secure.xml"))
    }

    // ---- 5. Away statuses are display-only -----------------------------------------------------------

    @Test fun awayStatusesAreNeverSentOrAutoReplied() {
        val statuses = ParkStatus.PRESETS + LocalData.DEFAULT_AWAY + AwayMessage("Custom", "Dole Whip break") + listOf<AwayMessage?>(null)
        for (s in statuses) {
            assertEquals("see you soon", AwayPolicy.outgoingText("see you soon  ", s))
            assertNull(AwayPolicy.autoReply("where are you?", s))
            assertFalse(AwayPolicy.outgoingText("hi", s).contains(s?.text?.takeIf { it.isNotBlank() } ?: "\u0000"))
        }
    }

    @Test fun parkStatusPresetsIncludeTheRequestedOnes() {
        val labels = ParkStatus.PRESETS.map { it.label }
        listOf("Available", "At Magic Kingdom", "At EPCOT", "In Line for Space Mountain").forEach { assertTrue(it, it in labels) }
        assertTrue(ParkStatus.isAvailable(null))
        assertEquals("At EPCOT", ParkStatus.shown(AwayMessage("At EPCOT", "At EPCOT")))
        assertEquals("Available", ParkStatus.shown(null))
    }

    @Test fun originalSoundFilesAreStillBundled() {
        val dir = listOf(File("src/main/res/raw"), File("app/src/main/res/raw")).first { it.isDirectory }
        listOf("door_open", "door_close", "im_receive", "im_send").forEach { n -> assertNotNull(n, dir.listFiles()!!.firstOrNull { it.nameWithoutExtension == n && it.length() > 1000 }) }
    }
}
