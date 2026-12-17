package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.BlueBubblesClient
import com.sudocodyk.buddylist.domain.AddressKey
import com.sudocodyk.buddylist.domain.BuddyLogic
import com.sudocodyk.buddylist.domain.MmsPdu
import com.sudocodyk.buddylist.domain.MmsPersist
import com.sudocodyk.buddylist.domain.MmsRecipients
import com.sudocodyk.buddylist.domain.MmsRetry
import com.sudocodyk.buddylist.domain.PendingMms
import com.sudocodyk.buddylist.domain.ServerUrlPolicy
import com.sudocodyk.buddylist.domain.SmsDelivery
import com.sudocodyk.buddylist.domain.SmsPaging
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Tests for the Product Tester (M1, M2, L1, L2, L3) fixes on the unified Disney Edition AIM. */
class ReviewFixesTest {

    // ---- M1: cleartext guard ------------------------------------------------------------------

    @Test fun localIpv4HostsMayUseHttp() {
        listOf(
            "localhost", "127.0.0.1", "127.1.2.3", "10.0.2.2", "10.0.0.1", "10.255.255.255",
            "192.168.0.1", "192.168.1.20", "172.16.0.1", "172.31.255.254", "169.254.10.10",
            "100.64.0.1", "100.100.5.5", "100.127.255.255",
        ).forEach { h ->
            assertTrue("$h should be local", ServerUrlPolicy.isLocalHost(h))
            assertNull("$h http", ServerUrlPolicy.cleartextError("http", h))
        }
    }

    @Test fun publicIpv4HostsMayNotUseHttp() {
        listOf(
            "8.8.8.8", "1.1.1.1", "172.15.0.1", "172.32.0.1", "192.167.1.1", "192.169.0.1",
            "100.63.255.255", "100.128.0.0", "169.253.0.1", "203.0.113.9",
        ).forEach { h ->
            assertFalse("$h should be public", ServerUrlPolicy.isLocalHost(h))
            assertEquals("$h http", ServerUrlPolicy.HTTPS_REQUIRED, ServerUrlPolicy.cleartextError("http", h))
            assertNull("$h https is fine", ServerUrlPolicy.cleartextError("https", h))
        }
    }

    @Test fun ipv6Hosts() {
        listOf("::1", "[::1]", "fd7a:115c:a1e0::1", "fc00::1", "fd00::abcd", "fe80::1", "fe80::1%wlan0", "::ffff:192.168.1.2").forEach {
            assertTrue("$it should be local", ServerUrlPolicy.isLocalHost(it))
        }
        listOf("2001:db8::1", "2606:4700::1111", "::", "::ffff:8.8.8.8", "fec0::1").forEach {
            assertFalse("$it should be public", ServerUrlPolicy.isLocalHost(it))
            assertEquals(ServerUrlPolicy.HTTPS_REQUIRED, ServerUrlPolicy.cleartextError("http", it))
        }
    }

    @Test fun localAndPublicNames() {
        listOf("mac.local", "Mac.local.", "server.lan", "nas.home.arpa", "codys-mac", "macbook", "cody-mac.tailnet-1234.ts.net").forEach {
            assertTrue("$it should be local", ServerUrlPolicy.isLocalHost(it))
        }
        listOf(
            "example.com", "bluebubbles.example.org", "abc123.ngrok.io", "x.ngrok-free.app", "random.trycloudflare.com",
            "share.zrok.io", "evil.local.example.com", "localhost.example.com", "192.168.1.1.example.com", "",
        ).forEach {
            assertFalse("'$it' should be public", ServerUrlPolicy.isLocalHost(it))
        }
        assertFalse(ServerUrlPolicy.isLocalHost(null))
        assertEquals("wss fine", null, ServerUrlPolicy.cleartextError("wss", "example.com"))
        assertEquals(ServerUrlPolicy.HTTPS_REQUIRED, ServerUrlPolicy.cleartextError("ws", "example.com"))
        assertNotEquals(null, ServerUrlPolicy.cleartextError("ftp", "192.168.1.1"))
    }

    @Test fun noSchemeDefaultsToHttpOnlyForLocalServers() {
        assertEquals("http", BlueBubblesClient.normalizeUrl("192.168.1.20:1234")!!.scheme)
        assertEquals("http", BlueBubblesClient.normalizeUrl("10.0.2.2:1234")!!.scheme)
        assertEquals("http", BlueBubblesClient.normalizeUrl("mac.local:1234")!!.scheme)
        assertEquals("http", BlueBubblesClient.normalizeUrl("codys-mac:1234/api/v1")!!.scheme)
        assertEquals("http", BlueBubblesClient.normalizeUrl("100.90.1.2:1234")!!.scheme)
        assertEquals("https", BlueBubblesClient.normalizeUrl("abc.ngrok-free.app")!!.scheme)
        assertEquals("https", BlueBubblesClient.normalizeUrl("8.8.8.8:1234")!!.scheme)
        assertEquals("https", BlueBubblesClient.normalizeUrl("my.example.com")!!.scheme)
    }

    @Test fun clientValidationRejectsPublicHttpAndAcceptsLocalHttp() {
        assertEquals(ServerUrlPolicy.HTTPS_REQUIRED, BlueBubblesClient.validate("http://abc.ngrok-free.app"))
        assertEquals(ServerUrlPolicy.HTTPS_REQUIRED, BlueBubblesClient.validate("http://example.com:8080"))
        assertEquals(ServerUrlPolicy.HTTPS_REQUIRED, BlueBubblesClient.validate("HTTP://203.0.113.5"))
        assertNull(BlueBubblesClient.validate("http://192.168.1.20:1234"))
        assertNull(BlueBubblesClient.validate("http://[fd7a:115c:a1e0::1]:1234"))
        assertNull(BlueBubblesClient.validate("https://abc.ngrok-free.app"))
        assertNull(BlueBubblesClient.validate("abc.ngrok-free.app"))
        // A client for a public http server is never built, so the password can't be sent.
        try {
            BlueBubblesClient(BlueBubblesClient.normalizeUrl("http://example.com")!!, "secret", false)
            fail("public http client should be refused")
        } catch (e: com.sudocodyk.buddylist.data.BbError.Insecure) {
            assertEquals(ServerUrlPolicy.HTTPS_REQUIRED, e.message)
        }
        BlueBubblesClient(BlueBubblesClient.normalizeUrl("http://192.168.1.20:1234")!!, "secret", false)
    }

    // ---- L3: international number matching ----------------------------------------------------

    @Test fun usNumbersStillMatchAcrossFormats() {
        val k = "4805550142"
        listOf("+1 (480) 555-0142", "14805550142", "4805550142", "1-480-555-0142", "tel:480-555-0142", "smsto:4805550142", "001 480 555 0142", "011 1 480 555 0142")
            .forEach { assertEquals(it, k, AddressKey.of(it)) ; assertEquals("BuddyLogic " + it, k, BuddyLogic.normalizeAddress(it)) }
        assertTrue(AddressKey.same("+14805550142", "(480) 555-0142"))
    }

    @Test fun internationalNumbersKeepTheirCountryCode() {
        assertEquals("+447700900123", AddressKey.of("+44 7700 900123"))
        assertEquals("+617700900123", AddressKey.of("+61 7700 900123"))
        assertEquals("+447700900123", AddressKey.of("0044 7700 900123"))
        assertEquals("+447700900123", AddressKey.of("011 44 7700 900123"))
        assertEquals("+447700900123", AddressKey.of("447700900123"))
        listOf("+44 7700 900123", "0044 7700 900123", "011 44 7700 900123").forEach {
            assertEquals("BuddyLogic " + it, "+447700900123", BuddyLogic.normalizeAddress(it))
        }
    }

    @Test fun differentCountriesSharingLastTenDigitsDoNotMerge() {
        val uk = AddressKey.of("+44 7700 900123")
        val au = AddressKey.of("+61 7700 900123")
        val us = AddressKey.of("+1 770 090 0123")
        val usBare = AddressKey.of("7700900123")
        assertNotEquals(uk, au)
        assertNotEquals(uk, us)
        assertNotEquals(au, us)
        assertEquals(us, usBare)
        assertFalse(AddressKey.same("+44 7700 900123", "+1 770 090 0123"))
        assertFalse(AddressKey.same("+44 7700 900123", "7700900123"))
        assertNotEquals(BuddyLogic.normalizeAddress("+44 7700 900123"), BuddyLogic.normalizeAddress("+1 770 090 0123"))
        // Same international number written differently still matches.
        assertTrue(AddressKey.same("+44 7700 900123", "0044 7700 900123"))
        // Emails and short codes unchanged.
        assertEquals("dan@example.com", AddressKey.of("Dan@Example.COM"))
        assertEquals("72975", AddressKey.of("72975"))
    }

    // ---- M2: MMS PDU parsing & persistence ----------------------------------------------------

    private fun fromHeader(w: MmsPdu.Writer, addr: String) {
        val body = MmsPdu.Writer().apply { u8(0x80); textString(addr) }.toByteArray()
        w.header(MmsPdu.H_FROM); w.valueLength(body.size); w.bytes(body)
    }

    private fun notification(expiryRelative: Boolean = true): ByteArray {
        val w = MmsPdu.Writer()
        w.header(MmsPdu.H_MESSAGE_TYPE); w.u8(MmsPdu.TYPE_NOTIFICATION_IND)
        w.header(MmsPdu.H_TRANSACTION_ID); w.textString("T12345")
        w.header(MmsPdu.H_MMS_VERSION); w.u8(0x92)
        fromHeader(w, "+14805550142/TYPE=PLMN")
        w.header(MmsPdu.H_SUBJECT); w.encodedStringUtf8("Beach day ☀")
        w.header(MmsPdu.H_MESSAGE_CLASS); w.u8(0x80)
        w.header(MmsPdu.H_MESSAGE_SIZE); w.longInteger(43210)
        // Expiry: value-length, token (relative 0x81 / absolute 0x80), long-integer
        val exp = MmsPdu.Writer().apply { longInteger(if (expiryRelative) 172800 else 1_766_500_000) }.toByteArray()
        w.header(MmsPdu.H_EXPIRY); w.valueLength(exp.size + 1); w.u8(if (expiryRelative) 0x81 else 0x80); w.bytes(exp)
        w.header(MmsPdu.H_CONTENT_LOCATION); w.textString("http://mmsc.example.net/mms/abc123")
        return w.toByteArray()
    }

    @Test fun parsesMNotificationInd() {
        val pdu = notification()
        assertEquals(MmsPdu.TYPE_NOTIFICATION_IND, MmsPdu.messageType(pdu))
        val n = MmsPdu.parseNotification(pdu)
        assertEquals("T12345", n.transactionId)
        assertEquals("http://mmsc.example.net/mms/abc123", n.contentLocation)
        assertEquals("+14805550142", n.from)
        assertEquals("Beach day ☀", n.subject)
        assertEquals("personal", n.messageClass)
        assertEquals(43210L, n.messageSize)
        assertEquals(172800L, n.expirySeconds)
        assertTrue(n.expiryRelative)
        assertEquals(0x12, n.version)
        val abs = MmsPdu.parseNotification(notification(expiryRelative = false))
        assertFalse(abs.expiryRelative)
        assertEquals(1_766_500_000L, abs.expirySeconds)
    }

    @Test fun rejectsNonNotificationPdus() {
        val w = MmsPdu.Writer()
        w.header(MmsPdu.H_MESSAGE_TYPE); w.u8(MmsPdu.TYPE_DELIVERY_IND)
        w.header(MmsPdu.H_TRANSACTION_ID); w.textString("x")
        assertEquals(MmsPdu.TYPE_DELIVERY_IND, MmsPdu.messageType(w.toByteArray()))
        try { MmsPdu.parseNotification(w.toByteArray()); fail("should reject") } catch (_: MmsPdu.PduException) {}
        assertEquals(-1, MmsPdu.messageType(byteArrayOf()))
    }

    private class TestPart(val contentType: ByteArray, val headers: ByteArray = ByteArray(0), val data: ByteArray)

    private fun retrieveConf(parts: List<TestPart>?, multipartType: String? = "application/vnd.wap.multipart.related", single: Pair<Int, ByteArray>? = null): ByteArray {
        val w = MmsPdu.Writer()
        w.header(MmsPdu.H_MESSAGE_TYPE); w.u8(MmsPdu.TYPE_RETRIEVE_CONF)
        w.header(MmsPdu.H_TRANSACTION_ID); w.textString("T12345")
        w.header(MmsPdu.H_MESSAGE_ID); w.textString("MSG-777")
        w.header(MmsPdu.H_MMS_VERSION); w.u8(0x92)
        w.header(MmsPdu.H_DATE); w.longInteger(1_766_400_000)
        fromHeader(w, "+14805550142/TYPE=PLMN")
        w.header(MmsPdu.H_TO); w.textString("+16025550100/TYPE=PLMN")
        w.header(MmsPdu.H_TO); w.textString("+15205550123/TYPE=PLMN")
        w.header(MmsPdu.H_SUBJECT); w.textString("Group pic")
        w.header(MmsPdu.H_RETRIEVE_STATUS); w.u8(MmsPdu.RETRIEVE_STATUS_OK)
        w.header(MmsPdu.H_CONTENT_TYPE)
        if (single != null) {
            w.u8(0x80 or single.first)
        } else if (multipartType == "application/vnd.wap.multipart.related") {
            w.u8(0x80 or 51) // well-known application/vnd.wap.multipart.related
        } else {
            w.textString(multipartType!!)
        }
        if (parts != null) {
            w.uintvar(parts.size.toLong())
            parts.forEach { p ->
                val hdrLen = p.contentType.size + p.headers.size
                w.uintvar(hdrLen.toLong()); w.uintvar(p.data.size.toLong())
                w.bytes(p.contentType); w.bytes(p.headers); w.bytes(p.data)
            }
        } else if (single != null) {
            w.bytes(single.second)
        }
        return w.toByteArray()
    }

    private fun ctWithParams(type: Int, vararg params: Pair<Int, String>): ByteArray {
        val body = MmsPdu.Writer()
        body.u8(0x80 or type)
        params.forEach { (k, v) -> body.u8(0x80 or k); body.textString(v) }
        val b = body.toByteArray()
        return MmsPdu.Writer().apply { valueLength(b.size); bytes(b) }.toByteArray()
    }

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4, 5, 0xFF.toByte(), 0xD9.toByte())
    private val smil = "<smil><body><img src=\"photo.jpg\"/></body></smil>".toByteArray()

    @Test fun parsesRetrieveConfWithTextAndImage() {
        // SMIL part, text part (text/plain with charset UTF-8 and name), JPEG part with Content-Location + Content-ID.
        val textCt = ctWithParams(3, 0x01 to "", 0x05 to "text.txt").let {
            // charset param written as short-integer 106 instead of empty text
            val b = MmsPdu.Writer()
            val body = MmsPdu.Writer().apply { u8(0x83); u8(0x81); u8(0x80 or 106); u8(0x85); textString("text.txt") }.toByteArray()
            b.valueLength(body.size); b.bytes(body); b.toByteArray()
        }
        val imgHeaders = MmsPdu.Writer().apply { header(0x0E); textString("photo.jpg"); header(0x40); quotedString("<img1>") }.toByteArray()
        val pdu = retrieveConf(
            listOf(
                TestPart(MmsPdu.Writer().apply { textString("application/smil") }.toByteArray(), data = smil),
                TestPart(textCt, data = "Look at this castle! 🏰".toByteArray()),
                TestPart(MmsPdu.Writer().apply { u8(0x80 or 30) }.toByteArray(), imgHeaders, jpeg),
            )
        )
        assertEquals(MmsPdu.TYPE_RETRIEVE_CONF, MmsPdu.messageType(pdu))
        val c = MmsPdu.parseRetrieveConf(pdu)
        assertEquals("T12345", c.transactionId)
        assertEquals("MSG-777", c.messageId)
        assertEquals("+14805550142", c.from)
        assertEquals(listOf("+16025550100", "+15205550123"), c.to)
        assertEquals("Group pic", c.subject)
        assertEquals(1_766_400_000L, c.dateSeconds)
        assertEquals("application/vnd.wap.multipart.related", c.contentType)
        assertTrue(c.ok)
        assertEquals(3, c.parts.size)
        assertTrue(c.parts[0].isSmil)
        assertEquals("text/plain", c.parts[1].contentType)
        assertEquals(106, c.parts[1].charset)
        assertEquals("text.txt", c.parts[1].name)
        assertEquals("Look at this castle! 🏰", c.text)
        assertEquals(1, c.mediaParts.size)
        val img = c.mediaParts[0]
        assertEquals("image/jpeg", img.contentType)
        assertTrue(img.isImage)
        assertEquals("photo.jpg", img.contentLocation)
        assertEquals("<img1>", img.contentId)
        assertEquals("photo.jpg", img.fileName)
        assertArrayEquals(jpeg, img.data)
        assertEquals(1, c.textParts.size)
    }

    @Test fun parsesSinglePartAndTextOnlyRetrieveConf() {
        val single = MmsPdu.parseRetrieveConf(retrieveConf(null, single = 3 to "Just text".toByteArray()))
        assertEquals("text/plain", single.contentType)
        assertEquals("Just text", single.text)
        assertTrue(single.mediaParts.isEmpty())

        val textOnly = MmsPdu.parseRetrieveConf(
            retrieveConf(listOf(TestPart(MmsPdu.Writer().apply { u8(0x83) }.toByteArray(), data = "hi".toByteArray())), multipartType = "application/vnd.wap.multipart.mixed")
        )
        assertEquals("application/vnd.wap.multipart.mixed", textOnly.contentType)
        assertEquals("hi", textOnly.text)
    }

    @Test fun truncatedRetrieveConfIsRejectedNotCrashed() {
        val full = retrieveConf(listOf(TestPart(MmsPdu.Writer().apply { u8(0x80 or 30) }.toByteArray(), data = jpeg)))
        try {
            val c = MmsPdu.parseRetrieveConf(full.copyOf(full.size - 6))
            assertTrue(c.parts.all { it.data.size < jpeg.size })
        } catch (_: MmsPdu.PduException) {
        }
        try { MmsPdu.parseRetrieveConf(notification()); fail("notification is not a retrieve conf") } catch (_: MmsPdu.PduException) {}
    }

    @Test fun notifyRespPdu() {
        val b = MmsPdu.notifyResp("T12345")
        assertEquals(MmsPdu.TYPE_NOTIFYRESP_IND, MmsPdu.messageType(b))
        val s = String(b, Charsets.ISO_8859_1)
        assertTrue(s.contains("T12345"))
        assertEquals(MmsPdu.STATUS_RETRIEVED.toByte(), b.last())
    }

    @Test fun persistPlanStoresTextAndMediaParts() {
        val imgHeaders = MmsPdu.Writer().apply { header(0x0E); textString("photo.jpg") }.toByteArray()
        val conf = MmsPdu.parseRetrieveConf(
            retrieveConf(
                listOf(
                    TestPart(MmsPdu.Writer().apply { textString("application/smil") }.toByteArray(), data = smil),
                    TestPart(MmsPdu.Writer().apply { u8(0x83) }.toByteArray(), data = "Group pic text".toByteArray()),
                    TestPart(MmsPdu.Writer().apply { u8(0x80 or 30) }.toByteArray(), imgHeaders, jpeg),
                )
            )
        )
        val n = MmsPdu.parseNotification(notification())
        val now = 1_766_400_600_000L
        val plan = MmsPersist.plan(conf, n, subId = 2, selfNumbers = listOf("+15205550123"), nowMillis = now)

        assertEquals(MmsPersist.MSG_BOX_INBOX, plan.pdu["msg_box"])
        assertEquals(132, plan.pdu["m_type"])
        assertEquals(now / 1000, plan.pdu["date"])
        assertEquals(1_766_400_000L, plan.pdu["date_sent"])
        assertEquals("MSG-777", plan.pdu["m_id"])
        assertEquals("T12345", plan.pdu["tr_id"])
        assertEquals(n.contentLocation, plan.pdu["ct_l"])
        assertEquals("Group pic", plan.pdu["sub"])
        assertEquals(0, plan.pdu["text_only"])
        assertEquals(2, plan.pdu["sub_id"])
        assertEquals(0, plan.pdu["read"])

        // From + 2 To
        assertEquals(3, plan.addrs.size)
        assertEquals(MmsPdu.ADDR_FROM, plan.addrs[0]["type"])
        assertEquals("+14805550142", plan.addrs[0]["address"])
        assertEquals(listOf(MmsPdu.ADDR_TO, MmsPdu.ADDR_TO), plan.addrs.drop(1).map { it["type"] })

        assertEquals(3, plan.parts.size)
        assertEquals(-1, plan.parts[0].values["seq"])
        assertEquals("Group pic text", plan.parts[1].values["text"])
        assertNull(plan.parts[1].data)
        assertEquals("image/jpeg", plan.parts[2].values["ct"])
        assertArrayEquals(jpeg, plan.parts[2].data)
        assertEquals("photo.jpg", plan.parts[2].values["fn"])

        // Group: sender + other recipient, not this phone.
        assertEquals(listOf("+14805550142", "+16025550100"), plan.participants)
        assertTrue(plan.isGroup)
        assertEquals("Group pic text", plan.text)
        assertEquals("Group pic text", plan.snippet)
    }

    @Test fun persistPlanForOneToOneAndPictureOnlySnippet() {
        val conf = MmsPdu.parseRetrieveConf(
            retrieveConf(listOf(TestPart(MmsPdu.Writer().apply { u8(0x80 or 30) }.toByteArray(), data = jpeg)))
        ).copy(to = listOf("+15205550123"), subject = null)
        val plan = MmsPersist.plan(conf, null, subId = -1, selfNumbers = emptyList(), nowMillis = 1_000_000)
        assertEquals(listOf("+14805550142"), plan.participants)
        assertFalse(plan.isGroup)
        assertEquals("[Picture]", plan.snippet)
        assertFalse(plan.pdu.containsKey("sub_id"))
        assertEquals(1, plan.parts.size)
        assertArrayEquals(jpeg, plan.parts[0].data)
    }

    @Test fun recipientsAndSnippets() {
        assertEquals(listOf("+14805550142"), MmsRecipients.participants("+14805550142", listOf("4805550999"), emptyList(), listOf("(480) 555-0999")))
        assertEquals("[Video]", MmsRecipients.snippet("", null, listOf("video/mp4")))
        assertEquals("[Pictures]", MmsRecipients.snippet(null, null, listOf("image/jpeg", "image/png")))
        assertEquals("Subject", MmsRecipients.snippet(" ", "Subject", listOf("image/jpeg")))
    }

    @Test fun mmsRetryBackoffTiming() {
        assertEquals(0L, MmsRetry.delayAfter(0))
        assertEquals(30_000L, MmsRetry.delayAfter(1))
        assertEquals(120_000L, MmsRetry.delayAfter(2))
        assertEquals(600_000L, MmsRetry.delayAfter(3))
        assertEquals(1_800_000L, MmsRetry.delayAfter(4))
        assertEquals(3_600_000L, MmsRetry.delayAfter(5))
        val t0 = 1_766_400_000_000L
        val n = MmsPdu.parseNotification(notification())
        val fresh = PendingMms.from(n, 1, t0)
        assertTrue(MmsRetry.shouldRetry(fresh, t0))
        val once = fresh.copy(attempts = 1, lastAttemptAt = t0)
        assertFalse(MmsRetry.shouldRetry(once, t0 + 29_999))
        assertTrue(MmsRetry.shouldRetry(once, t0 + 30_000))
        val twice = fresh.copy(attempts = 2, lastAttemptAt = t0)
        assertFalse(MmsRetry.shouldRetry(twice, t0 + 119_000))
        assertTrue(MmsRetry.shouldRetry(twice, t0 + 120_000))
        val maxed = fresh.copy(attempts = PendingMms.MAX_ATTEMPTS, lastAttemptAt = t0)
        assertFalse(MmsRetry.shouldRetry(maxed, t0 + 10 * 3_600_000L))
        assertTrue(MmsRetry.shouldRetry(maxed, t0 + 10 * 3_600_000L, force = true))
        // Relative expiry 172800 s = 2 days: nothing is retried after that.
        assertEquals(t0 + 172_800_000L, fresh.expiresAt)
        assertFalse(MmsRetry.shouldRetry(once, t0 + 172_800_001L, force = true))
        assertTrue(MmsRetry.expired(fresh, t0 + 172_800_001L))
        assertFalse(MmsRetry.expired(fresh, t0 + 1000))
    }

    // ---- L1: sent / delivered tracking & stale outbox -----------------------------------------

    @Test fun multipartSentOnlyWhenEveryPartSucceeded() {
        assertNull(SmsDelivery.multipartType(setOf(0), failed = false, partCount = 3))
        assertNull(SmsDelivery.multipartType(setOf(0, 2), failed = false, partCount = 3))
        assertEquals(SmsDelivery.TYPE_SENT, SmsDelivery.multipartType(setOf(2, 0, 1), failed = false, partCount = 3))
        assertEquals(SmsDelivery.TYPE_FAILED, SmsDelivery.multipartType(setOf(0, 1), failed = true, partCount = 3))
        assertEquals(SmsDelivery.TYPE_SENT, SmsDelivery.multipartType(setOf(0), failed = false, partCount = 1))
    }

    @Test fun deliveryReportStatusMapping() {
        assertEquals(SmsDelivery.STATUS_COMPLETE, SmsDelivery.fromReport(0x00, false))
        assertEquals(SmsDelivery.STATUS_COMPLETE, SmsDelivery.fromReport(0x1F, false))
        assertEquals(SmsDelivery.STATUS_PENDING, SmsDelivery.fromReport(0x20, false))
        assertEquals(SmsDelivery.STATUS_FAILED, SmsDelivery.fromReport(0x40, false))
        assertEquals(SmsDelivery.STATUS_FAILED, SmsDelivery.fromReport(0x46, false))
        assertEquals(SmsDelivery.STATUS_COMPLETE, SmsDelivery.fromReport(0, true))
        assertEquals(SmsDelivery.STATUS_PENDING, SmsDelivery.fromReport(2 shl 24, true))
        assertEquals(SmsDelivery.STATUS_FAILED, SmsDelivery.fromReport(3 shl 24, true))
    }

    @Test fun staleOutboxAfterFiveMinutes() {
        val now = 1_766_400_000_000L
        val min = 60_000L
        assertEquals(5 * min, SmsDelivery.STALE_OUTBOX_MS)
        assertFalse(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_OUTBOX, now - 4 * min, now))
        assertFalse(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_OUTBOX, now - 5 * min + 1, now))
        assertTrue(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_OUTBOX, now - 5 * min, now))
        assertTrue(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_QUEUED, now - 60 * min, now))
        // Sent / failed / inbox rows are never touched.
        assertFalse(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_SENT, now - 60 * min, now))
        assertFalse(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_FAILED, now - 60 * min, now))
        assertFalse(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_INBOX, now - 60 * min, now))
        assertFalse(SmsDelivery.isStaleOutbox(SmsDelivery.TYPE_OUTBOX, 0, now))
    }

    // ---- L2: paging past 300 ------------------------------------------------------------------

    @Test fun threadPagingGoesPast300() {
        assertEquals(300, SmsPaging.FIRST_PAGE)
        var limit = SmsPaging.FIRST_PAGE
        limit = SmsPaging.nextLimit(limit); assertEquals(600, limit)
        limit = SmsPaging.nextLimit(limit); assertEquals(900, limit)

        // 1000 SMS + 50 MMS interleaved by date.
        data class Row(val id: String, val date: Long)
        val sms = (0 until 1000).map { Row("s$it", (2000 - it * 2).toLong()) }.sortedByDescending { it.date }
        val mms = (0 until 50).map { Row("m$it", (2001 - it * 40).toLong()) }.sortedByDescending { it.date }
        val total = sms.size + mms.size

        val (p1, more1) = SmsPaging.newest(sms.take(300), mms.take(300), total, 300) { it.date }
        assertEquals(300, p1.size)
        assertTrue(more1)
        assertEquals(p1.sortedByDescending { it.date }, p1)

        val (p2, more2) = SmsPaging.newest(sms.take(600), mms.take(600), total, SmsPaging.nextLimit(300)) { it.date }
        assertEquals(600, p2.size)
        assertTrue(more2)
        assertTrue(p2.containsAll(p1))

        val (all, moreAll) = SmsPaging.newest(sms, mms, total, 1200) { it.date }
        assertEquals(1050, all.size)
        assertFalse(moreAll)
        assertEquals(50, all.count { it.id.startsWith("m") })

        val (exact, moreExact) = SmsPaging.newest(sms.take(300), emptyList(), 300, 300) { it.date }
        assertEquals(300, exact.size)
        assertFalse(moreExact)
    }
}
