package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.data.BbError
import com.sudocodyk.buddylist.data.BlueBubblesClient
import com.sudocodyk.buddylist.data.Message
import com.sudocodyk.buddylist.data.OutboxItem
import com.sudocodyk.buddylist.data.OutboxPolicy
import com.sudocodyk.buddylist.data.OutboxStore
import com.sudocodyk.buddylist.data.OutboxTransport
import com.sudocodyk.buddylist.platform.OutgoingImagePrep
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

class V212PreDisneyAuditTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    @Test
    fun transientErrorClassifiesBlueBubblesUnreachableAndThrottledAsAutoRetryable() {
        // Every BlueBubblesClient.exec() network error wraps into BbError.Unreachable with user-friendly text
        assertTrue(OutboxPolicy.isTransientError(BbError.Unreachable("Couldn't find the server (mac.example.com). Check the address.")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Unreachable("The server at mac.example.com refused the connection.")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Unreachable("The server at mac.example.com didn't respond in time.")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Unreachable("Connection to the server was lost: unexpected end of stream")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Throttled()))
        assertTrue(OutboxPolicy.isTransientError(BbError.Server(502, "The server is temporarily unavailable (502).")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Server(503, "Service Unavailable")))
        assertTrue(OutboxPolicy.isTransientError(BbError.Server(504, "Gateway Timeout")))
        assertTrue(OutboxPolicy.isTransientError(IOException("broken pipe")))

        // Non-transient errors must stay manual-retry only
        assertFalse(OutboxPolicy.isTransientError(BbError.BadPassword()))
        assertFalse(OutboxPolicy.isTransientError(BbError.BadUrl("bad")))
        assertFalse(OutboxPolicy.isTransientError(BbError.Insecure()))
        assertFalse(OutboxPolicy.isTransientError(BbError.Tls("cert mismatch")))
        assertFalse(OutboxPolicy.isTransientError(BbError.NotBlueBubbles()))
        assertFalse(OutboxPolicy.isTransientError(BbError.Server(500, "Apple rejected", appleError = 22)))
        assertFalse(OutboxPolicy.isTransientError(BbError.Server(400, "Bad Request")))
    }

    @Test
    fun outboxBackoffPreventsFlickerStormAndPersistsLastAttemptAt() {
        val stateFile = File(tempDir.root, OutboxStore.FILE_NAME)
        val outboxFiles = File(tempDir.root, "outbox")
        val store = OutboxStore(stateFile, outboxFiles)

        val item = OutboxItem(
            tempGuid = "temp-ride-queue",
            conversationKey = "4805550142",
            chatGuid = "iMessage;-;+14805550142",
            transport = OutboxTransport.IMESSAGE,
            text = "In line for Cosmic Rewind!",
            createdAt = 1_000_000L,
        )
        store.upsert(item)
        assertTrue(OutboxPolicy.isReadyForRetry(store.find("temp-ride-queue")!!, nowMs = 1_000_000L))

        // First transient failure at t = 1_000_000L -> 5s backoff
        store.markAttempt("temp-ride-queue", "no signal", autoRetryable = true, attemptedAt = 1_000_000L)
        val reloaded = OutboxStore(stateFile, outboxFiles).find("temp-ride-queue")!!
        assertEquals(1, reloaded.attempts)
        assertEquals(1_000_000L, reloaded.lastAttemptAt)

        // 2s later: still cooling down (3s remaining)
        assertFalse(OutboxPolicy.isReadyForRetry(reloaded, nowMs = 1_002_000L))
        assertEquals(0, store.readyForAutoRetry(nowMs = 1_002_000L).size)
        assertEquals(3_000L, OutboxPolicy.nextRetryDelayMs(listOf(reloaded), nowMs = 1_002_000L))

        // 5s later: ready to retry
        assertTrue(OutboxPolicy.isReadyForRetry(reloaded, nowMs = 1_005_000L))
        assertEquals(1, store.readyForAutoRetry(nowMs = 1_005_000L).size)

        // Backoff grows monotonically and spans >10 minutes across MAX_AUTO_ATTEMPTS = 8
        assertEquals(8, OutboxPolicy.MAX_AUTO_ATTEMPTS)
        assertTrue(OutboxPolicy.backoffDelayMs(2) > OutboxPolicy.backoffDelayMs(1))
        assertTrue(OutboxPolicy.backoffDelayMs(5) > OutboxPolicy.backoffDelayMs(3))
        val totalSpanMs = (1 until OutboxPolicy.MAX_AUTO_ATTEMPTS).sumOf { OutboxPolicy.backoffDelayMs(it) }
        assertTrue("Expected total backoff span >= 10 minutes, was $totalSpanMs ms", totalSpanMs >= 600_000L)
    }

    @Test
    fun manualRetryResetsAttemptBudgetAndBackoff() {
        val store = OutboxStore(File(tempDir.root, OutboxStore.FILE_NAME), File(tempDir.root, "outbox"))
        store.upsert(
            OutboxItem(
                tempGuid = "temp-manual-1",
                conversationKey = "4805550142",
                chatGuid = "iMessage;-;+14805550142",
                transport = OutboxTransport.IMESSAGE,
                text = "Meet at Yacht Club lobby",
                attempts = OutboxPolicy.MAX_AUTO_ATTEMPTS,
                lastAttemptAt = 5_000_000L,
                lastError = "exhausted",
                autoRetryable = false,
            )
        )
        assertEquals(0, store.eligibleForAutoRetry().size)

        store.resetForManualRetry("temp-manual-1")
        val reset = store.find("temp-manual-1")!!
        assertEquals(0, reset.attempts)
        assertEquals(0L, reset.lastAttemptAt)
        assertTrue(reset.autoRetryable)
        assertTrue(OutboxPolicy.isReadyForRetry(reset, nowMs = 5_000_100L))
    }

    @Test
    fun alreadyDeliveredInChatPreventsDuplicateSendAfterDroppedHttpResponse() {
        val item = OutboxItem(
            tempGuid = "temp-dup-1",
            conversationKey = "4805550142",
            chatGuid = "iMessage;-;+14805550142",
            transport = OutboxTransport.IMESSAGE,
            text = "On our way to Epcot!",
            createdAt = 2_000_000L,
            attempts = 1,
        )

        // Exact tempGuid confirmed echo -> already delivered
        val byTemp = Message(
            guid = "p:0/server-1",
            text = "On our way to Epcot!",
            isFromMe = true,
            dateCreated = 2_003_000L,
            tempGuid = "temp-dup-1",
            localState = Message.LocalState.CONFIRMED,
            error = 0,
        )
        assertTrue(OutboxPolicy.alreadyDeliveredInChat(item, listOf(byTemp)))

        // Confirmed server copy without tempGuid (e.g. after app restart) within 120s window -> already delivered
        val byContent = Message(
            guid = "p:0/server-2",
            text = "On our way to Epcot!",
            isFromMe = true,
            dateCreated = 2_010_000L,
            tempGuid = null,
            localState = Message.LocalState.CONFIRMED,
            error = 0,
        )
        assertTrue(OutboxPolicy.alreadyDeliveredInChat(item, listOf(byContent)))

        // Failed server copy (error != 0) or incoming message must NOT count as delivered
        assertFalse(OutboxPolicy.alreadyDeliveredInChat(item, listOf(byContent.copy(error = 22))))
        assertFalse(OutboxPolicy.alreadyDeliveredInChat(item, listOf(byContent.copy(isFromMe = false))))
        // Message from > 2 minutes away must NOT suppress retry
        assertFalse(OutboxPolicy.alreadyDeliveredInChat(item, listOf(byContent.copy(dateCreated = 2_500_000L))))
        // Fresh 0-attempt send must NOT be suppressed by an earlier identical text
        assertFalse(OutboxPolicy.alreadyDeliveredInChat(item.copy(attempts = 0), listOf(byContent)))
    }

    @Test
    fun cleanupStaleTempDirsRemovesOldTempFoldersButKeepsFreshAndOutbox() {
        val filesDir = tempDir.newFolder("files")
        val cacheDir = tempDir.newFolder("cache")
        val now = 10_000_000_000L
        val maxAge = 24L * 60 * 60 * 1000

        val oldShared = File(filesDir, "shared_incoming/old_share").apply {
            mkdirs()
            File(this, "photo.jpg").writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(now - maxAge - 10_000L)
        }
        val freshShared = File(filesDir, "shared_incoming/fresh_share").apply {
            mkdirs()
            File(this, "photo.jpg").writeBytes(byteArrayOf(4, 5, 6))
            setLastModified(now - 60_000L)
        }
        val oldStage = File(cacheDir, "outgoing_stage/old_stage").apply {
            mkdirs()
            File(this, "raw.jpg").writeBytes(byteArrayOf(7, 8))
            setLastModified(now - maxAge - 10_000L)
        }
        val activeOutbox = File(filesDir, "outbox/temp-active").apply {
            mkdirs()
            File(this, "queued.jpg").writeBytes(byteArrayOf(9, 10))
            setLastModified(now - maxAge * 5)
        }

        OutgoingImagePrep.cleanupStaleTempDirs(filesDir, cacheDir, nowMs = now, maxAgeMs = maxAge)

        assertFalse("Old shared_incoming dir should be pruned", oldShared.exists())
        assertFalse("Old outgoing_stage dir should be pruned", oldStage.exists())
        assertTrue("Fresh shared_incoming dir must be kept", freshShared.exists())
        assertTrue("Active outbox dir must never be touched", activeOutbox.exists())
    }

    @Test
    fun realtimeHttpClientHasWebSocketPingIntervalConfigured() {
        val url = BlueBubblesClient.normalizeUrl("https://mac.example.com")!!
        val client = BlueBubblesClient(url, "secret", trustSelfSigned = false)
        assertEquals(25_000, client.realtimeHttp.pingIntervalMillis)
        assertNull(OutboxPolicy.nextRetryDelayMs(emptyList()))
        assertNotNull(client.http)
    }

    @Test
    fun repeatedHereSentLaterIsNotDroppedButServerEchoInAsymmetricWindowIsDetected() {
        // Cody texts "here" and it is delivered at 2:00:00.
        val firstDeliveredAt = 2_000_000L
        // He sends "here" again 75s later (2:01:15) and that send fails transiently.
        val second = OutboxItem(
            tempGuid = "temp-here-2",
            conversationKey = "4805550142",
            chatGuid = "iMessage;-;+14805550142",
            transport = OutboxTransport.IMESSAGE,
            text = "here",
            createdAt = firstDeliveredAt + 75_000L,
            attempts = 1,
        )
        val earlierHere = Message(
            guid = "p:0/server-here-1",
            text = "here",
            isFromMe = true,
            dateCreated = firstDeliveredAt,
            tempGuid = null,
            localState = Message.LocalState.CONFIRMED,
            error = 0,
        )
        assertFalse(
            "An earlier delivered \"here\" 75s before this send must not suppress the second send",
            OutboxPolicy.alreadyDeliveredInChat(second, listOf(earlierHere)),
        )
        // Just outside the 5s lookback is still a different earlier message.
        assertFalse(OutboxPolicy.alreadyDeliveredInChat(second, listOf(earlierHere.copy(dateCreated = second.createdAt - 5_001L))))

        // Server echo of THIS send, timestamped up to 5s before local createdAt, is detected.
        val echoSlightlyEarly = earlierHere.copy(guid = "p:0/server-here-2", dateCreated = second.createdAt - 5_000L)
        assertTrue(OutboxPolicy.alreadyDeliveredInChat(second, listOf(echoSlightlyEarly)))
        val echoAtSend = earlierHere.copy(guid = "p:0/server-here-3", dateCreated = second.createdAt)
        assertTrue(OutboxPolicy.alreadyDeliveredInChat(second, listOf(echoAtSend)))
        val echoAtWindowEnd = earlierHere.copy(guid = "p:0/server-here-4", dateCreated = second.createdAt + 120_000L)
        assertTrue(OutboxPolicy.alreadyDeliveredInChat(second, listOf(echoAtWindowEnd)))
        val echoPastWindow = earlierHere.copy(guid = "p:0/server-here-5", dateCreated = second.createdAt + 120_001L)
        assertFalse(OutboxPolicy.alreadyDeliveredInChat(second, listOf(echoPastWindow)))
    }

    @Test
    fun transientSendFailureSchedulesFiveSecondOutboxRetry() {
        val store = OutboxStore(File(tempDir.root, OutboxStore.FILE_NAME), File(tempDir.root, "outbox"))
        store.upsert(
            OutboxItem(
                tempGuid = "temp-5g-timeout",
                conversationKey = "4805550142",
                chatGuid = "iMessage;-;+14805550142",
                transport = OutboxTransport.IMESSAGE,
                text = "here",
                createdAt = 3_000_000L,
            )
        )
        store.markAttempt("temp-5g-timeout", "timeout", autoRetryable = true, attemptedAt = 3_000_000L)
        val failed = store.find("temp-5g-timeout")!!
        assertEquals(5_000L, OutboxPolicy.nextRetryDelayMs(listOf(failed), nowMs = 3_000_000L))

        // Permanent failure must not schedule an automatic retry.
        store.markAttempt("temp-5g-timeout", "bad password", autoRetryable = false, attemptedAt = 3_000_000L)
        val permanent = store.find("temp-5g-timeout")!!
        assertNull(OutboxPolicy.nextRetryDelayMs(listOf(permanent), nowMs = 3_000_000L))

        val vm = source("java/com/sudocodyk/buddylist/app/BuddyViewModel.kt")
        assertTrue(vm.contains("private fun scheduleOutboxRetry(delayMs: Long)"))
        val sendCatch = vm.substringAfter("fun send(").substringBefore("private fun adoptNewChat")
        assertTrue(
            "send() must arm the retry timer after a transient markAttempt",
            sendCatch.contains("if (transient) scheduleRetryAfterTransientFailure(temp)"),
        )
        val imageCatch = vm.substringAfter("private fun sendPreparedImageInternal(").substringBefore("fun sendSharedImageTo")
        assertTrue(
            "sendPreparedImageInternal() must arm the retry timer after a transient markAttempt",
            imageCatch.contains("if (transient) scheduleRetryAfterTransientFailure(temp)"),
        )
        assertTrue(vm.contains("scheduleRetryAfterTransientFailure"))
        assertTrue(vm.contains("OutboxPolicy.nextRetryDelayMs(listOf(item))"))
    }

    private fun source(rel: String): String =
        listOf(File("src/main/$rel"), File("app/src/main/$rel")).first { it.isFile }.readText()
}
