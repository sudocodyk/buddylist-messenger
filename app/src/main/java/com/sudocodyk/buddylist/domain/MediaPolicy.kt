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
}
