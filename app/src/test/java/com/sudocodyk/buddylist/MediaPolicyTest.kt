package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.domain.MediaPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaPolicyTest {

    private val mb = 1024L * 1024L

    private fun sourceFile(rel: String): File =
        listOf(File("src/main/$rel"), File("app/src/main/$rel")).first { it.isFile }

    // ---- H1: FileProvider paths cover normalized photos and converted videos ------------------

    @Test
    fun fileProviderPathsCoverNormalizedPhotoAndVideoCacheDirs() {
        val xml = sourceFile("res/xml/file_paths.xml").readText()
        val cachePaths = Regex("""<cache-path\s+[^>]*>""").findAll(xml).map { it.value }.toList()
        fun declares(dir: String) = cachePaths.any { tag ->
            Regex("""path\s*=\s*"$dir/?"""").containsMatchIn(tag)
        }
        assertTrue("file_paths.xml must expose cacheDir/media_norm/", declares("media_norm"))
        assertTrue("file_paths.xml must expose cacheDir/media_video_mp4/", declares("media_video_mp4"))
        // Existing paths stay available.
        assertTrue(declares("attachments"))
        assertTrue(declares("mms"))
    }

    @Test
    fun helperWritesNormalizedMediaIntoTheDeclaredCacheDirs() {
        val helper = sourceFile("java/com/sudocodyk/buddylist/platform/MediaAttachmentHelper.kt").readText()
        assertTrue(helper.contains("""File(cacheDir, "media_norm")"""))
        assertTrue(helper.contains("""File(cacheDir, "media_video_mp4")"""))
    }

    // ---- M2: auto poster download policy -------------------------------------------------------

    @Test
    fun autoPosterFetchesWhenVideoAlreadyOnPhone() {
        assertTrue(MediaPolicy.shouldAutoFetchVideoPoster(alreadyLocal = true, sizeBytes = 100 * mb, networkUnmetered = false))
        assertTrue(MediaPolicy.shouldAutoFetchVideoPoster(alreadyLocal = true, sizeBytes = 0, networkUnmetered = false))
    }

    @Test
    fun autoPosterFetchesSmallVideosOnCellular() {
        assertTrue(MediaPolicy.shouldAutoFetchVideoPoster(false, 5 * mb, networkUnmetered = false))
        assertTrue(MediaPolicy.shouldAutoFetchVideoPoster(false, 12 * mb, networkUnmetered = false))
    }

    @Test
    fun autoPosterSkipsLargeUncachedVideosOnCellular() {
        assertFalse(MediaPolicy.shouldAutoFetchVideoPoster(false, 12 * mb + 1, networkUnmetered = false))
        assertFalse(MediaPolicy.shouldAutoFetchVideoPoster(false, 100 * mb, networkUnmetered = false))
    }

    @Test
    fun autoPosterSkipsUnknownSizeOnCellularButFetchesOnWifi() {
        assertFalse(MediaPolicy.shouldAutoFetchVideoPoster(false, 0, networkUnmetered = false))
        assertTrue(MediaPolicy.shouldAutoFetchVideoPoster(false, 0, networkUnmetered = true))
    }

    @Test
    fun autoPosterFetchesLargeVideosOnUnmeteredWifi() {
        assertTrue(MediaPolicy.shouldAutoFetchVideoPoster(false, 100 * mb, networkUnmetered = true))
    }

    @Test
    fun videoSizeLabelsAreReadable() {
        assertEquals("", MediaPolicy.formatBytes(0))
        assertEquals("512 KB", MediaPolicy.formatBytes(512 * 1024L))
        assertEquals("12.4 MB", MediaPolicy.formatBytes((12.4 * mb).toLong()))
        assertEquals("1.5 GB", MediaPolicy.formatBytes((1.5 * 1024 * mb).toLong()))
    }

    // ---- Low: LRU cache cap ----------------------------------------------------------------------

    @Test
    fun lruEvictsNothingWhenUnderCap() {
        val entries = listOf(
            MediaPolicy.CacheEntry("a", 10, 1),
            MediaPolicy.CacheEntry("b", 10, 2),
        )
        assertTrue(MediaPolicy.lruEvictions(entries, maxBytes = 20).isEmpty())
    }

    @Test
    fun lruEvictsOldestFirstUntilUnderCap() {
        val entries = listOf(
            MediaPolicy.CacheEntry("new", 40, 30),
            MediaPolicy.CacheEntry("oldest", 40, 10),
            MediaPolicy.CacheEntry("middle", 40, 20),
        )
        assertEquals(listOf("oldest"), MediaPolicy.lruEvictions(entries, maxBytes = 80))
        assertEquals(listOf("oldest", "middle"), MediaPolicy.lruEvictions(entries, maxBytes = 40))
    }

    @Test
    fun lruNeverEvictsProtectedFile() {
        val entries = listOf(
            MediaPolicy.CacheEntry("justWritten", 90, 1),
            MediaPolicy.CacheEntry("other", 30, 5),
        )
        assertEquals(listOf("other"), MediaPolicy.lruEvictions(entries, maxBytes = 100, protect = setOf("justWritten")))
    }

    @Test
    fun defaultCacheCapIs150Mb() {
        assertEquals(150 * mb, MediaPolicy.MEDIA_CACHE_MAX_BYTES)
        assertEquals(12 * mb, MediaPolicy.AUTO_POSTER_MAX_CELLULAR_BYTES)
    }
}
