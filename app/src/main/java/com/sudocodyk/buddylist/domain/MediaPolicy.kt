package com.sudocodyk.buddylist.domain

/**
 * Pure media-handling rules for Buddy List v2 attachments:
 * - HEIC/HEIF images -> JPEG conversion + EXIF orientation normalization (never rotated/stretched).
 * - MOV/HEVC videos -> native playback when hardware decoder supports it, or H.264 MP4 transcode + poster frame.
 */
object MediaPolicy {
    // ExifInterface.ORIENTATION_* standard constants (kept pure-JVM so domain tests need no Android runtime)
    const val EXIF_NORMAL = 1
    const val EXIF_FLIP_HORIZONTAL = 2
    const val EXIF_ROTATE_180 = 3
    const val EXIF_FLIP_VERTICAL = 4
    const val EXIF_TRANSPOSE = 5
    const val EXIF_ROTATE_90 = 6
    const val EXIF_TRANSVERSE = 7
    const val EXIF_ROTATE_270 = 8

    private val HEIC_EXTS = setOf("heic", "heif", "hif")
    private val VIDEO_EXTS = setOf("mov", "mp4", "m4v", "3gp", "mkv", "webm", "hevc")
    private val MOV_EXTS = setOf("mov", "qt")

    fun extensionOf(fileName: String?): String =
        fileName?.substringAfterLast('.', "")?.lowercase()?.trim().orEmpty()

    fun isHeicOrHeif(mimeType: String?, fileName: String?): Boolean {
        val m = mimeType?.lowercase()?.trim().orEmpty()
        if (m == "image/heic" || m == "image/heif" || m == "image/heic-sequence" || m == "image/heif-sequence") return true
        return extensionOf(fileName) in HEIC_EXTS
    }

    fun isVideo(mimeType: String?, fileName: String?): Boolean {
        val m = mimeType?.lowercase()?.trim().orEmpty()
        if (m.startsWith("video/")) return true
        return extensionOf(fileName) in VIDEO_EXTS
    }

    fun isQuickTimeMov(mimeType: String?, fileName: String?): Boolean {
        val m = mimeType?.lowercase()?.trim().orEmpty()
        if (m == "video/quicktime" || m == "video/x-quicktime") return true
        return extensionOf(fileName) in MOV_EXTS
    }

    fun isHevcCodec(codecMime: String?): Boolean {
        val c = codecMime?.lowercase()?.trim().orEmpty()
        return c == "video/hevc" || c == "video/h265" || c.contains("hevc") || c.contains("hvc1") || c.contains("hev1")
    }

    enum class VideoPlan {
        PLAY_DIRECT,
        REMUX_TO_MP4,
        TRANSCODE_TO_H264_MP4,
    }

    /**
     * Decides whether a video attachment can play directly, should be remuxed from MOV to MP4,
     * or should be transcoded to H.264 MP4 on-device.
     */
    fun planVideo(
        mimeType: String?,
        fileName: String?,
        videoCodecMime: String?,
        deviceSupportsHevc: Boolean,
    ): VideoPlan {
        val hevc = isHevcCodec(videoCodecMime)
        val mov = isQuickTimeMov(mimeType, fileName)
        return when {
            hevc && !deviceSupportsHevc -> VideoPlan.TRANSCODE_TO_H264_MP4
            mov && !hevc -> VideoPlan.REMUX_TO_MP4
            mov && hevc -> if (deviceSupportsHevc) VideoPlan.REMUX_TO_MP4 else VideoPlan.TRANSCODE_TO_H264_MP4
            else -> VideoPlan.PLAY_DIRECT
        }
    }

    /** Clockwise rotation in degrees required to display an image with the given EXIF orientation upright. */
    fun exifRotationDegrees(orientation: Int): Int = when (orientation) {
        EXIF_ROTATE_90, EXIF_TRANSPOSE -> 90
        EXIF_ROTATE_180, EXIF_FLIP_VERTICAL -> 180
        EXIF_ROTATE_270, EXIF_TRANSVERSE -> 270
        else -> 0
    }

    /** Whether a horizontal mirror flip is needed in addition to [exifRotationDegrees]. */
    fun exifFlipHorizontal(orientation: Int): Boolean = when (orientation) {
        EXIF_FLIP_HORIZONTAL, EXIF_FLIP_VERTICAL, EXIF_TRANSPOSE, EXIF_TRANSVERSE -> true
        else -> false
    }

    fun needsImageNormalization(mimeType: String?, fileName: String?, exifOrientation: Int): Boolean =
        isHeicOrHeif(mimeType, fileName) || exifRotationDegrees(exifOrientation) != 0 || exifFlipHorizontal(exifOrientation)

    fun normalizedImageFileName(originalName: String): String {
        val clean = originalName.substringAfterLast('/').ifBlank { "photo.jpg" }
        val base = clean.substringBeforeLast('.', clean)
        return if (isHeicOrHeif(null, clean)) "$base.jpg" else clean
    }

    fun normalizedVideoFileName(originalName: String): String {
        val clean = originalName.substringAfterLast('/').ifBlank { "video.mp4" }
        val base = clean.substringBeforeLast('.', clean)
        return "$base.mp4"
    }

    // ---- Auto poster downloads (M2) -------------------------------------------------------------

    /** Largest uncached video we will auto-download over a metered/cellular network just for a poster frame. */
    const val AUTO_POSTER_MAX_CELLULAR_BYTES = 12L * 1024 * 1024

    /**
     * Whether an inline video bubble may fetch the video automatically to extract a poster frame.
     * Allowed when the video is already on this phone, when it is small (<= 12 MB), or when the
     * active network is unmetered (Wi-Fi). Otherwise a large video on cellular waits for a tap.
     * An unknown size (0) on a metered network is treated as large.
     */
    fun shouldAutoFetchVideoPoster(alreadyLocal: Boolean, sizeBytes: Long, networkUnmetered: Boolean): Boolean {
        if (alreadyLocal) return true
        if (networkUnmetered) return true
        return sizeBytes in 1..AUTO_POSTER_MAX_CELLULAR_BYTES
    }

    /** Human size label for a video card, e.g. "842 KB", "12.4 MB", "1.2 GB"; empty when unknown. */
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val kb = 1024.0
        return when {
            bytes < kb -> "$bytes B"
            bytes < kb * kb -> String.format(java.util.Locale.US, "%.0f KB", bytes / kb)
            bytes < kb * kb * kb -> String.format(java.util.Locale.US, "%.1f MB", bytes / (kb * kb))
            else -> String.format(java.util.Locale.US, "%.1f GB", bytes / (kb * kb * kb))
        }
    }

    // ---- Video remux sample buffer (L-c) -----------------------------------------------------------

    /** Floor for the remux sample buffer: large enough for 4K iPhone HEVC/H.264 keyframes. */
    const val REMUX_MIN_BUFFER_BYTES = 2 * 1024 * 1024

    /** Upper bound when growing the buffer for an oversized sample (guards against OOM). */
    const val REMUX_MAX_BUFFER_BYTES = 64 * 1024 * 1024

    /**
     * Initial remux buffer size: at least 2 MB, or the largest declared KEY_MAX_INPUT_SIZE
     * (when present and bigger). The old 256 KB default failed on 4K keyframes.
     */
    fun remuxBufferSize(declaredMaxInputSizes: List<Int>): Int {
        val declared = declaredMaxInputSizes.filter { it > 0 }.maxOrNull() ?: 0
        return maxOf(REMUX_MIN_BUFFER_BYTES, declared)
    }

    /** Next buffer size after a sample did not fit: double it, capped; null when already at the cap. */
    fun grownRemuxBufferSize(current: Int): Int? {
        if (current >= REMUX_MAX_BUFFER_BYTES) return null
        val doubled: Long = if (current <= 0) REMUX_MIN_BUFFER_BYTES.toLong() else current.toLong() * 2
        return minOf(doubled, REMUX_MAX_BUFFER_BYTES.toLong()).toInt()
    }

    // ---- Normalized-media cache cap (LRU) ---------------------------------------------------------

    const val MEDIA_CACHE_MAX_BYTES = 150L * 1024 * 1024

    data class CacheEntry(val name: String, val sizeBytes: Long, val lastModified: Long)

    /**
     * Picks least-recently-modified entries to delete so the cache fits within [maxBytes].
     * Entries named in [protect] (e.g. the file just written / about to be opened) are never evicted.
     */
    fun lruEvictions(entries: List<CacheEntry>, maxBytes: Long = MEDIA_CACHE_MAX_BYTES, protect: Set<String> = emptySet()): List<String> {
        var total = entries.sumOf { it.sizeBytes }
        if (total <= maxBytes) return emptyList()
        val out = ArrayList<String>()
        for (e in entries.filter { it.name !in protect }.sortedWith(compareBy({ it.lastModified }, { it.name }))) {
            if (total <= maxBytes) break
            out += e.name
            total -= e.sizeBytes
        }
        return out
    }
}
