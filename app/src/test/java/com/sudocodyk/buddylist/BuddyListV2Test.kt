package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.Attachment
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.domain.MediaPolicy
import com.sudocodyk.buddylist.domain.MessageDeduplicator
import com.sudocodyk.buddylist.domain.ServerUrlPolicy
import com.sudocodyk.buddylist.domain.SmsMessage
import com.sudocodyk.buddylist.domain.Transcript
import com.sudocodyk.buddylist.domain.TranscriptLine
import com.sudocodyk.buddylist.domain.UnifiedTranscript
import com.sudocodyk.buddylist.platform.Sounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuddyListV2Test {

    // ---- Bug 1: Sent-message deduplication (display-only) ------------------------------------

    @Test
    fun mergeReconcilesOptimisticSendingBubbleWithServerEchoByTempGuid() {
        val t = 1_766_000_000_000L
        val optimistic = Message(
            guid = "temp-abc-123",
            text = "On my way to Epcot!",
            isFromMe = true,
            dateCreated = t,
            tempGuid = "temp-abc-123",
            localState = Message.LocalState.SENDING,
        )
        val echo = Message(
            guid = "p:0/SERVER-GUID-1",
            text = "On my way to Epcot!",
            isFromMe = true,
            dateCreated = t + 800,
            tempGuid = "temp-abc-123",
            localState = Message.LocalState.CONFIRMED,
        )
        val merged = MessageDeduplicator.mergeSingle(listOf(optimistic), echo)
        assertEquals(1, merged.size)
        assertEquals("p:0/SERVER-GUID-1", merged.single().guid)
        assertEquals(Message.LocalState.CONFIRMED, merged.single().localState)
    }

    @Test
    fun mergeReconcilesAlreadyConfirmedTempBubbleWhenEchoLacksTempGuid() {
        // Exact Bug 1 root cause: sendText returned null -> temp bubble marked CONFIRMED -> Socket.IO echo arrived with real GUID.
        val t = 1_766_000_000_000L
        val optimisticConfirmed = Message(
            guid = "temp-xyz-999",
            text = "Meet at Spaceship Earth",
            isFromMe = true,
            dateCreated = t,
            tempGuid = "temp-xyz-999",
            localState = Message.LocalState.CONFIRMED,
        )
        val serverEcho = Message(
            guid = "p:0/SERVER-GUID-2",
            text = "Meet at Spaceship Earth ",
            isFromMe = true,
            dateCreated = t + 1_500,
            tempGuid = null,
            dateDelivered = t + 2_000,
            localState = Message.LocalState.CONFIRMED,
        )
        val merged = MessageDeduplicator.mergeSingle(listOf(optimisticConfirmed), serverEcho)
        assertEquals(1, merged.size)
        assertEquals("p:0/SERVER-GUID-2", merged.single().guid)
        assertEquals(t + 2_000, merged.single().dateDelivered)
    }

    @Test
    fun mergeReconcilesAttachmentOnlyOutgoingEcho() {
        val t = 1_766_000_000_000L
        val optimistic = Message(
            guid = "temp-att-1",
            text = null,
            isFromMe = true,
            dateCreated = t,
            attachments = listOf(Attachment("temp-att-1", "image/jpeg", "epcot.jpg", 12345)),
            localState = Message.LocalState.SENDING,
        )
        val echo = Message(
            guid = "p:0/SERVER-ATT-1",
            text = "￼",
            isFromMe = true,
            dateCreated = t + 2_000,
            attachments = listOf(Attachment("att-guid-1", "image/jpeg", "epcot.jpg", 12345)),
            localState = Message.LocalState.CONFIRMED,
        )
        val merged = MessageDeduplicator.mergeSingle(listOf(optimistic), echo)
        assertEquals(1, merged.size)
        assertEquals("p:0/SERVER-ATT-1", merged.single().guid)
    }

    @Test
    fun deduplicateDisplayPreservesIntentionalBackToBackConfirmedMessages() {
        val t = 1_766_000_000_000L
        val first = Message("p:0/REAL-1", "ok", true, t, localState = Message.LocalState.CONFIRMED)
        val second = Message("p:0/REAL-2", "ok", true, t + 3_000, localState = Message.LocalState.CONFIRMED)
        val out = MessageDeduplicator.deduplicateDisplay(listOf(first, second))
        assertEquals(2, out.size)
    }

    @Test
    fun unifiedTranscriptDeduplicatesOptimisticBlueBubblesAndSmsPending() {
        val t = 1_766_000_000_000L
        val bb = listOf(
            Message("temp-1", "See you soon", true, t, tempGuid = "temp-1", localState = Message.LocalState.CONFIRMED),
            Message("p:0/REAL-99", "See you soon", true, t + 500, localState = Message.LocalState.CONFIRMED),
        )
        val smsStored = listOf(SmsMessage(10L, 1L, "+14805550142", "Here!", t + 5_000, type = 2))
        val smsPending = listOf(SmsMessage(-1L, 1L, "+14805550142", "Here!", t + 4_500, type = 4))
        val merged = UnifiedTranscript.merge(bb, smsStored, smsPending, "4805550142")
        assertEquals(2, merged.size)
        assertEquals(listOf("See you soon", "Here!"), merged.map { it.cleanText })
    }

    // ---- Bug 2 & 3: EXIF / HEIC / MOV-HEVC MediaPolicy ---------------------------------------

    @Test
    fun mediaPolicyDetectsHeicAndNormalizesFilenameToJpg() {
        assertTrue(MediaPolicy.isHeicOrHeif("image/heic", "IMG_1024.HEIC"))
        assertTrue(MediaPolicy.isHeicOrHeif("image/heif", "photo.heif"))
        assertTrue(MediaPolicy.isHeicOrHeif(null, "IMG_2026.heic"))
        assertFalse(MediaPolicy.isHeicOrHeif("image/jpeg", "photo.jpg"))
        assertEquals("IMG_1024.jpg", MediaPolicy.normalizedImageFileName("IMG_1024.HEIC"))
        assertEquals("photo.jpg", MediaPolicy.normalizedImageFileName("photo.jpg"))
    }

    @Test
    fun mediaPolicyHandlesAllExifOrientations() {
        assertEquals(0, MediaPolicy.exifRotationDegrees(MediaPolicy.EXIF_NORMAL))
        assertFalse(MediaPolicy.exifFlipHorizontal(MediaPolicy.EXIF_NORMAL))
        assertFalse(MediaPolicy.needsImageNormalization("image/jpeg", "a.jpg", MediaPolicy.EXIF_NORMAL))

        assertEquals(90, MediaPolicy.exifRotationDegrees(MediaPolicy.EXIF_ROTATE_90))
        assertFalse(MediaPolicy.exifFlipHorizontal(MediaPolicy.EXIF_ROTATE_90))
        assertTrue(MediaPolicy.needsImageNormalization("image/jpeg", "a.jpg", MediaPolicy.EXIF_ROTATE_90))

        assertEquals(180, MediaPolicy.exifRotationDegrees(MediaPolicy.EXIF_ROTATE_180))
        assertEquals(270, MediaPolicy.exifRotationDegrees(MediaPolicy.EXIF_ROTATE_270))

        assertEquals(0, MediaPolicy.exifRotationDegrees(MediaPolicy.EXIF_FLIP_HORIZONTAL))
        assertTrue(MediaPolicy.exifFlipHorizontal(MediaPolicy.EXIF_FLIP_HORIZONTAL))

        assertEquals(90, MediaPolicy.exifRotationDegrees(MediaPolicy.EXIF_TRANSPOSE))
        assertTrue(MediaPolicy.exifFlipHorizontal(MediaPolicy.EXIF_TRANSPOSE))
    }

    @Test
    fun mediaPolicyPlansMovAndHevcVideoPlaybackCorrectly() {
        assertTrue(MediaPolicy.isVideo("video/quicktime", "IMG_001.MOV"))
        assertEquals("IMG_001.mp4", MediaPolicy.normalizedVideoFileName("IMG_001.MOV"))

        // HEVC without hardware decode -> transcode to H.264 MP4
        assertEquals(
            MediaPolicy.VideoPlan.TRANSCODE_TO_H264_MP4,
            MediaPolicy.planVideo("video/quicktime", "clip.MOV", "video/hevc", deviceSupportsHevc = false),
        )
        // MOV with H.264 -> fast remux to MP4
        assertEquals(
            MediaPolicy.VideoPlan.REMUX_TO_MP4,
            MediaPolicy.planVideo("video/quicktime", "clip.MOV", "video/avc", deviceSupportsHevc = true),
        )
        // Standard H.264 MP4 -> play direct
        assertEquals(
            MediaPolicy.VideoPlan.PLAY_DIRECT,
            MediaPolicy.planVideo("video/mp4", "clip.mp4", "video/avc", deviceSupportsHevc = true),
        )
    }

    // ---- Tapbacks, Dan's Chime, Pre-EPCOT Encryption Check -----------------------------------

    @Test
    fun transcriptAttachesFloatingTapbacksToTargetBubble() {
        val t = 1_766_000_000_000L
        val msg = Message("M1", "See you at Epcot!", false, t, handleAddress = "+14805550142")
        val heart = Message("R1", null, true, t + 1_000, associatedMessageGuid = "p:0/M1", associatedMessageType = "2000")
        val lines = Transcript.build(listOf(msg, heart), "Cody") { "Dan" }
        val im = lines.filterIsInstance<TranscriptLine.Im>().single()
        assertEquals(1, im.tapbacks.size)
        assertEquals("❤️", im.tapbacks.single().symbol)
        assertTrue(im.tapbacks.single().fromMe)
        val notice = lines.filterIsInstance<TranscriptLine.Notice>().single()
        assertTrue(notice.isTapbackNotice)
    }

    @Test
    fun danGetsSpecialDisneyChimeOthersKeepDoorSound() {
        assertTrue(Sounds.isSpecialChimeBuddy("Dan"))
        assertTrue(Sounds.isSpecialChimeBuddy("dan"))
        assertFalse(Sounds.isSpecialChimeBuddy("Mom"))
        assertFalse(Sounds.isSpecialChimeBuddy("Daniel"))
    }

    @Test
    fun preEpcotEncryptionWarningFlagsOffLanPlainHttpOnly() {
        assertNotNull(ServerUrlPolicy.offLanHttpWarning("http://my-server.example.com:1234"))
        assertNotNull(ServerUrlPolicy.offLanHttpWarning("http://abc.ngrok-free.app"))
        assertNull(ServerUrlPolicy.offLanHttpWarning("https://abc.ngrok-free.app"))
        assertNull(ServerUrlPolicy.offLanHttpWarning("http://192.168.1.25:1234"))
        assertNull(ServerUrlPolicy.offLanHttpWarning("http://codys-mac.tail12345.ts.net:1234"))
        assertNull(ServerUrlPolicy.offLanHttpWarning("http://100.101.102.103:1234"))
        assertTrue(ServerUrlPolicy.isTailscaleHost("codys-mac.tail12345.ts.net"))
        assertTrue(ServerUrlPolicy.isTailscaleHost("100.88.12.4"))
        assertEquals("Encrypted via Tailscale", ServerUrlPolicy.transportLabel("http://codys-mac.tail12345.ts.net:1234"))
        assertEquals("Encrypted via HTTPS", ServerUrlPolicy.transportLabel("https://bb.example.com"))
    }
}
