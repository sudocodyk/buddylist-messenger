package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.domain.MediaPolicy
import com.sudocodyk.buddylist.domain.MessageDeduplicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V201PolishTest {

    private val t = 1_766_000_000_000L
    private val mb = 1024 * 1024

    private fun source(rel: String): String =
        listOf(File("src/main/$rel"), File("app/src/main/$rel")).first { it.isFile }.readText()

    // ---- Flicker: intentional identical sends ---------------------------------------------------

    @Test
    fun secondIdenticalSendStaysVisibleWhileSending() {
        val first = Message("p:0/REAL-1", "ok", true, t, tempGuid = "temp-1", localState = Message.LocalState.CONFIRMED)
        val secondPending = Message("temp-2", "ok", true, t + 4_000, tempGuid = "temp-2", localState = Message.LocalState.SENDING)
        // Stored list as built by send(): confirmed first + appended optimistic second.
        val stored = listOf(first) + secondPending
        val shown = MessageDeduplicator.deduplicateDisplay(stored)
        assertEquals(listOf("p:0/REAL-1", "temp-2"), shown.map { it.guid })
    }

    @Test
    fun secondIdenticalSendEchoPairsWithItsOwnBubbleOnly() {
        val first = Message("p:0/REAL-1", "ok", true, t, tempGuid = "temp-1", localState = Message.LocalState.CONFIRMED)
        val secondPending = Message("temp-2", "ok", true, t + 4_000, tempGuid = "temp-2", localState = Message.LocalState.SENDING)
        val secondEcho = Message("p:0/REAL-2", "ok", true, t + 4_600, localState = Message.LocalState.CONFIRMED)
        val merged = MessageDeduplicator.mergeSingle(listOf(first, secondPending), secondEcho)
        assertEquals(listOf("p:0/REAL-1", "p:0/REAL-2"), merged.map { it.guid })
    }

    @Test
    fun secondIdenticalSendEchoWithTempGuidPairsOneToOne() {
        val first = Message("p:0/REAL-1", "ok", true, t, tempGuid = "temp-1", localState = Message.LocalState.CONFIRMED)
        val secondPending = Message("temp-2", "ok", true, t + 4_000, tempGuid = "temp-2", localState = Message.LocalState.SENDING)
        val secondEcho = Message("p:0/REAL-2", "ok", true, t + 4_600, tempGuid = "temp-2", localState = Message.LocalState.CONFIRMED)
        val merged = MessageDeduplicator.mergeSingle(listOf(first, secondPending), secondEcho)
        assertEquals(2, merged.size)
        assertEquals("temp-2", merged[1].tempGuid)
    }

    @Test
    fun thirdIdenticalSendKeepsBothEarlierConfirmedCopies() {
        val a = Message("p:0/REAL-1", "lol", true, t, localState = Message.LocalState.CONFIRMED)
        val b = Message("p:0/REAL-2", "lol", true, t + 2_000, localState = Message.LocalState.CONFIRMED)
        val c = Message("temp-3", "lol", true, t + 5_000, tempGuid = "temp-3", localState = Message.LocalState.SENDING)
        assertEquals(3, MessageDeduplicator.deduplicateDisplay(listOf(a, b, c)).size)
    }

    @Test
    fun inFlightEchoWithoutTempGuidStillReconcilesOneToOne() {
        val pending = Message("temp-9", "On my way", true, t, tempGuid = "temp-9", localState = Message.LocalState.SENDING)
        val echo = Message("p:0/REAL-9", "On my way", true, t + 900, localState = Message.LocalState.CONFIRMED)
        val merged = MessageDeduplicator.mergeSingle(listOf(pending), echo)
        assertEquals(1, merged.size)
        assertEquals("p:0/REAL-9", merged.single().guid)
    }

    @Test
    fun staleTempBubbleStillCollapsesWithServerEchoOnDisplay() {
        val stale = Message("temp-1", "See you soon", true, t, tempGuid = "temp-1", localState = Message.LocalState.CONFIRMED)
        val real = Message("p:0/REAL-99", "See you soon", true, t + 500, localState = Message.LocalState.CONFIRMED)
        assertEquals(1, MessageDeduplicator.deduplicateDisplay(listOf(stale, real)).size)
    }

    // ---- L-c: remux buffer -----------------------------------------------------------------------

    @Test
    fun remuxBufferIsAtLeastTwoMegabytes() {
        assertEquals(2 * mb, MediaPolicy.remuxBufferSize(emptyList()))
        assertEquals(2 * mb, MediaPolicy.remuxBufferSize(listOf(256 * 1024)))
        assertEquals(6 * mb, MediaPolicy.remuxBufferSize(listOf(256 * 1024, 6 * mb)))
    }

    @Test
    fun remuxBufferGrowsByDoublingUpToCap() {
        assertEquals(4 * mb, MediaPolicy.grownRemuxBufferSize(2 * mb))
        assertEquals(MediaPolicy.REMUX_MAX_BUFFER_BYTES, MediaPolicy.grownRemuxBufferSize(40 * mb))
        assertNull(MediaPolicy.grownRemuxBufferSize(MediaPolicy.REMUX_MAX_BUFFER_BYTES))
    }

    @Test
    fun remuxUsesDynamicBufferAndCleansPartialOutput() {
        val helper = source("java/com/sudocodyk/buddylist/platform/MediaAttachmentHelper.kt")
        val remux = helper.substring(helper.indexOf("private fun remuxToMp4"), helper.indexOf("private fun deletePartial"))
        assertTrue(remux.contains("MediaPolicy.remuxBufferSize("))
        assertTrue(remux.contains("MediaPolicy.grownRemuxBufferSize("))
        assertFalse(remux.contains("256 * 1024"))
        assertTrue(remux.contains("if (!succeeded) deletePartial(output)"))
    }

    // ---- L-a: partial MP4 deletion + no unplayable remux fallback ---------------------------------

    @Test
    fun transcodeDeletesPartialOutputOnTimeoutOrFailure() {
        val helper = source("java/com/sudocodyk/buddylist/platform/MediaAttachmentHelper.kt")
        val start = helper.indexOf("private fun transcodeVideoToH264Mp4")
        val end = helper.indexOf("private fun failTranscode")
        val transcode = helper.substring(start, end)
        assertTrue(transcode.contains("finally"))
        assertTrue(transcode.contains("if (!succeeded) deletePartial(output)"))
        // Every early failure return goes through the path that leaves succeeded == false.
        assertFalse(transcode.contains("return false"))
    }

    @Test
    fun failedTranscodeDoesNotFallBackToUnplayableHevcRemux() {
        val helper = source("java/com/sudocodyk/buddylist/platform/MediaAttachmentHelper.kt")
        assertFalse(helper.contains("transcodeVideoToH264Mp4(sourceFile, mp4File) || remuxToMp4"))
        assertTrue(helper.contains("MediaPolicy.VideoPlan.TRANSCODE_TO_H264_MP4 ->\n                transcodeVideoToH264Mp4(sourceFile, mp4File)"))
    }

    // ---- L-b: retry deferred posters on Wi-Fi ----------------------------------------------------

    @Test
    fun deferredPosterBecomesAllowedOnceNetworkIsUnmetered() {
        val big = 100L * mb
        // Large, uncached, cellular: deferred.
        assertFalse(MediaPolicy.shouldAutoFetchVideoPoster(alreadyLocal = false, sizeBytes = big, networkUnmetered = false))
        // Same video after switching to Wi-Fi: allowed, so the retry loads it.
        assertTrue(MediaPolicy.shouldAutoFetchVideoPoster(alreadyLocal = false, sizeBytes = big, networkUnmetered = true))
    }

    @Test
    fun chatWindowRetriesPosterWhenUnmeteredStateChanges() {
        val chat = source("java/com/sudocodyk/buddylist/ui/disney/ChatWindow.kt")
        assertTrue(chat.contains("LaunchedEffect(a.guid, isUnmetered)"))
        val vm = source("java/com/sudocodyk/buddylist/app/BuddyViewModel.kt")
        assertTrue(vm.contains("val unmeteredNetwork: StateFlow<Boolean>"))
        assertTrue(vm.contains("registerDefaultNetworkCallback"))
        val root = source("java/com/sudocodyk/buddylist/ui/AppRoot.kt")
        assertTrue(root.contains("vm.unmeteredNetwork.collectAsState()"))
    }

    @Test
    fun versionIsBumpedTo201() {
        val gradle = listOf(File("build.gradle.kts"), File("app/build.gradle.kts")).first { it.isFile && it.readText().contains("versionCode") }.readText()
        assertTrue(gradle.contains("versionCode = 6"))
        assertTrue(gradle.contains("versionName = \"2.0.3\""))
    }
}
