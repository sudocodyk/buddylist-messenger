package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.BbError
import com.sudocodyk.buddylist.data.OutboxItem
import com.sudocodyk.buddylist.data.OutboxPolicy
import com.sudocodyk.buddylist.data.OutboxStore
import com.sudocodyk.buddylist.data.OutboxTransport
import com.sudocodyk.buddylist.domain.ImagePrepMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException

class V210ReliabilityAndPhotoTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    // ---- 1. OutboxStore persistence, reload, auto-retry, picture retry & drafts ----

    @Test
    fun outboxPersistsTextAndPictureItemsAcrossRestart() {
        val stateFile = File(tempDir.root, OutboxStore.FILE_NAME)
        val outboxFiles = File(tempDir.root, "outbox").apply { mkdirs() }
        val picFile = File(outboxFiles, "tmp-pic-1/epcot.jpg").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }

        val store1 = OutboxStore(stateFile, outboxFiles)
        store1.upsert(
            OutboxItem(
                tempGuid = "tmp-text-1",
                conversationKey = "4805550142",
                chatGuid = "iMessage;-;+14805550142",
                transport = OutboxTransport.IMESSAGE,
                text = "Walking out of Guardians now!",
                createdAt = 10_000L,
                attempts = 1,
                lastError = "timeout",
                autoRetryable = true,
            )
        )
        store1.upsert(
            OutboxItem(
                tempGuid = "tmp-pic-1",
                conversationKey = "4805550142",
                chatGuid = "iMessage;-;+14805550142",
                transport = OutboxTransport.IMESSAGE,
                attachmentPath = picFile.absolutePath,
                attachmentName = "epcot.jpg",
                attachmentMime = "image/jpeg",
                createdAt = 20_000L,
                attempts = 1,
                lastError = "no signal",
                autoRetryable = true,
            )
        )

        // Simulate app restart with a fresh OutboxStore instance pointing at the same file
        val store2 = OutboxStore(stateFile, outboxFiles)
        val loaded = store2.loadItems()
        assertEquals(2, loaded.size)

        val textItem = store2.find("tmp-text-1")
        assertNotNull(textItem)
        assertEquals("Walking out of Guardians now!", textItem!!.text)
        assertFalse(textItem.isAttachment)
        assertTrue(textItem.canAutoRetry())

        val picItem = store2.find("tmp-pic-1")
        assertNotNull(picItem)
        assertTrue(picItem!!.isAttachment)
        assertEquals(picFile.absolutePath, picItem.attachmentPath)
        assertEquals("epcot.jpg", picItem.attachmentName)
        assertEquals("image/jpeg", picItem.attachmentMime)
        assertTrue(File(picItem.attachmentPath!!).exists())
    }

    @Test
    fun outboxRespectsMaxAttemptsAndAutoRetryFlagAndDeduplicatesByTempGuid() {
        val store = OutboxStore(File(tempDir.root, OutboxStore.FILE_NAME), File(tempDir.root, "outbox"))
        val item = OutboxItem(
            tempGuid = "tmp-retry-1",
            conversationKey = "4805550142",
            chatGuid = "iMessage;-;+14805550142",
            transport = OutboxTransport.IMESSAGE,
            text = "Still in line",
        )
        store.upsert(item)
        // Re-upserting with the same tempGuid must replace, not duplicate
        store.upsert(item.copy(text = "Still in line"))
        assertEquals(1, store.loadItems().size)

        repeat(OutboxPolicy.MAX_AUTO_ATTEMPTS - 1) {
            store.markAttempt("tmp-retry-1", "socket timeout", autoRetryable = true)
            assertEquals(1, store.eligibleForAutoRetry().size)
        }
        // 5th attempt reaches MAX_AUTO_ATTEMPTS -> no longer eligible for automatic retry
        store.markAttempt("tmp-retry-1", "socket timeout", autoRetryable = true)
        assertEquals(0, store.eligibleForAutoRetry().size)
        // Still stored for manual tap-to-retry until confirmed or dismissed
        assertNotNull(store.find("tmp-retry-1"))

        // Non-retryable error (e.g. Apple Code 22) is immediately excluded from auto-retry
        store.upsert(item.copy(tempGuid = "tmp-apple-err", attempts = 0, autoRetryable = true))
        store.markAttempt("tmp-apple-err", "code 22", autoRetryable = false)
        assertEquals(0, store.eligibleForAutoRetry().size)
    }

    @Test
    fun outboxRemoveDeletesOwnedAttachmentFile() {
        val outboxFiles = File(tempDir.root, "outbox").apply { mkdirs() }
        val picFile = File(outboxFiles, "tmp-pic-del/photo.jpg").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(9, 8, 7))
        }
        val store = OutboxStore(File(tempDir.root, OutboxStore.FILE_NAME), outboxFiles)
        store.upsert(
            OutboxItem(
                tempGuid = "tmp-pic-del",
                conversationKey = "4805550142",
                chatGuid = "iMessage;-;+14805550142",
                transport = OutboxTransport.IMESSAGE,
                attachmentPath = picFile.absolutePath,
                attachmentName = "photo.jpg",
                attachmentMime = "image/jpeg",
            )
        )
        assertTrue(picFile.exists())

        store.remove("tmp-pic-del", deleteAttachmentFile = true)
        assertNull(store.find("tmp-pic-del"))
        assertFalse(picFile.exists())
    }

    @Test
    fun draftsPersistAcrossRestartAndClearOnSend() {
        val stateFile = File(tempDir.root, OutboxStore.FILE_NAME)
        val store1 = OutboxStore(stateFile, File(tempDir.root, "outbox"))
        store1.setDraft("4805550142", "Meet at Yacht Club lobby?")
        store1.setDraft("bb:group1", "Happy NYE!")

        val store2 = OutboxStore(stateFile, File(tempDir.root, "outbox"))
        assertEquals("Meet at Yacht Club lobby?", store2.loadDrafts()["4805550142"])
        assertEquals("Happy NYE!", store2.loadDrafts()["bb:group1"])

        store2.clearDraft("4805550142")
        val store3 = OutboxStore(stateFile, File(tempDir.root, "outbox"))
        assertNull(store3.loadDrafts()["4805550142"])
        assertEquals("Happy NYE!", store3.loadDrafts()["bb:group1"])
    }

    @Test
    fun outboxPolicyDistinguishesTransientVsPermanentErrors() {
        assertTrue(OutboxPolicy.isTransientError(SocketTimeoutException("timeout")))
        assertTrue(OutboxPolicy.isTransientError(IOException("Unable to resolve host")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Server(502, "Bad Gateway")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Server(503, "Service Unavailable")))
        assertFalse(OutboxPolicy.isTransientError(BbError.BadPassword()))
        assertFalse(OutboxPolicy.isTransientError(BbError.Server(500, "Apple error", appleError = 33)))
        assertFalse(OutboxPolicy.isTransientError(BbError.Server(400, "Bad Request")))
    }

    // ---- 2. OutgoingImagePrep math ----

    @Test
    fun imagePrepComputesPowerOfTwoSampleSizeFor50MpPhoto() {
        // 50.3 MP sensor: ~8192 x 6144 -> longest 8192, maxEdge 2048 -> sampleSize = 4
        assertEquals(4, ImagePrepMath.computeSampleSize(8192, 6144, 2048))
        // 12 MP sensor: 4032 x 3024 -> sampleSize = 1 (4032 / 2 = 2016 < 2048)
        assertEquals(1, ImagePrepMath.computeSampleSize(4032, 3024, 2048))
        // 4200 x 3150 -> 4200 / 2 = 2100 >= 2048 -> sampleSize = 2
        assertEquals(2, ImagePrepMath.computeSampleSize(4200, 3150, 2048))
        // Already small -> sampleSize = 1
        assertEquals(1, ImagePrepMath.computeSampleSize(1200, 900, 2048))
    }

    @Test
    fun imagePrepTargetDimensionsPreserveAspectRatioAndCapAt2048() {
        val (w1, h1) = ImagePrepMath.targetDimensions(8192, 6144, 2048)
        assertEquals(2048, w1)
        assertEquals(1536, h1)

        // Portrait photo
        val (w2, h2) = ImagePrepMath.targetDimensions(3024, 4032, 2048)
        assertEquals(1536, w2)
        assertEquals(2048, h2)

        // Already <= 2048 stays unchanged
        val (w3, h3) = ImagePrepMath.targetDimensions(1600, 1200, 2048)
        assertEquals(1600, w3)
        assertEquals(1200, h3)
    }

    @Test
    fun imagePrepPassThroughRulesOnlyPassSmallNormalJpegs() {
        // Small normal-orientation JPEG passes through
        assertTrue(ImagePrepMath.shouldPassThrough("image/jpeg", 1600, 1200, 600_000L, exifOrientationNormal = true))
        // Rotated EXIF must NOT pass through (needs rotation bake-in)
        assertFalse(ImagePrepMath.shouldPassThrough("image/jpeg", 1600, 1200, 600_000L, exifOrientationNormal = false))
        // Oversized dimensions must NOT pass through
        assertFalse(ImagePrepMath.shouldPassThrough("image/jpeg", 4032, 3024, 600_000L, exifOrientationNormal = true))
        // Large file > 1.5 MB must NOT pass through
        assertFalse(ImagePrepMath.shouldPassThrough("image/jpeg", 1600, 1200, 2_000_000L, exifOrientationNormal = true))
        // HEIC / PNG must NOT pass through (normalized to JPEG)
        assertFalse(ImagePrepMath.shouldPassThrough("image/heic", 1600, 1200, 600_000L, exifOrientationNormal = true))
        assertFalse(ImagePrepMath.shouldPassThrough("image/png", 1600, 1200, 600_000L, exifOrientationNormal = true))
    }

    @Test
    fun jpegOutputNameNormalizesExtensionAndPathSeparators() {
        assertEquals("IMG_1234.jpg", ImagePrepMath.jpegOutputName("IMG_1234.HEIC"))
        assertEquals("a_b_photo.jpg", ImagePrepMath.jpegOutputName("a/b\\photo.png"))
        assertEquals("picture.jpg", ImagePrepMath.jpegOutputName(""))
    }

    // ---- 3. Manifest, streaming upload & version checks ----

    private fun repoFile(rel: String): File {
        val candidates = listOf(File(rel), File("app/$rel"), File("../$rel"))
        return candidates.first { it.exists() }
    }

    @Test
    fun manifestDeclaresRemoteMessagingServiceBootReceiverAndImageShareIntent() {
        val manifest = repoFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE"))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_REMOTE_MESSAGING"))
        assertTrue(manifest.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
        assertTrue(manifest.contains("BlueBubblesKeepAliveService"))
        assertTrue(manifest.contains("android:foregroundServiceType=\"remoteMessaging\""))
        assertTrue(manifest.contains("BootReceiver"))
        assertTrue(manifest.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(manifest.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertTrue(manifest.contains("android:mimeType=\"image/*\""))
    }

    @Test
    fun blueBubblesClientStreamsAttachmentsFromDiskInsteadOfReadBytes() {
        val clientSrc = repoFile("src/main/java/com/sudocodyk/buddylist/data/BlueBubblesClient.kt").readText()
        assertTrue(clientSrc.contains("file.asRequestBody(mime.toMediaType())"))
        assertFalse(clientSrc.contains("file.readBytes().toRequestBody"))
    }

    @Test
    fun gradleVersionBumpedTo210Code7() {
        val gradle = repoFile("build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 7"))
        assertTrue(gradle.contains("versionName = \"2.1.0\""))
    }
}
