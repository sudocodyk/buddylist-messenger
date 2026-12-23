package com.sudocodyk.buddylist.domain

/**
 * Pure sizing & pass-through rules for outgoing photo preparation (tested directly on the JVM).
 * Keeps 50 MP phone photos fast and OOM-safe over park cell service while preserving quality.
 */
object ImagePrepMath {
    const val MAX_EDGE_PX = 2048
    const val PASSTHROUGH_MAX_BYTES = 1_500_000L
    const val JPEG_QUALITY = 88

    /**
     * Largest power-of-two BitmapFactory.Options.inSampleSize that keeps decoded dimensions
     * at or above [maxEdge] on the longest side whenever possible.
     */
    fun computeSampleSize(srcWidth: Int, srcHeight: Int, maxEdge: Int = MAX_EDGE_PX): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || maxEdge <= 0) return 1
        val longest = maxOf(srcWidth, srcHeight)
        var sample = 1
        while (longest / (sample * 2) >= maxEdge) {
            sample *= 2
        }
        return sample
    }

    /**
     * Final (width, height) after proportional downscale so max(width, height) <= [maxEdge].
     * Returns the original dimensions unchanged when already within bounds.
     */
    fun targetDimensions(srcWidth: Int, srcHeight: Int, maxEdge: Int = MAX_EDGE_PX): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0 || maxEdge <= 0) return srcWidth to srcHeight
        val longest = maxOf(srcWidth, srcHeight)
        if (longest <= maxEdge) return srcWidth to srcHeight
        val scale = maxEdge.toDouble() / longest.toDouble()
        val w = (srcWidth * scale).toInt().coerceAtLeast(1)
        val h = (srcHeight * scale).toInt().coerceAtLeast(1)
        return w to h
    }

    /**
     * True when the image is already a normal-orientation JPEG within [maxEdge] and
     * [maxPassThroughBytes], so it can be uploaded directly without recompression.
     */
    fun shouldPassThrough(
        mime: String?,
        width: Int,
        height: Int,
        fileBytes: Long,
        exifOrientationNormal: Boolean,
        maxEdge: Int = MAX_EDGE_PX,
        maxPassThroughBytes: Long = PASSTHROUGH_MAX_BYTES,
    ): Boolean {
        val isJpeg = mime.equals("image/jpeg", ignoreCase = true) || mime.equals("image/jpg", ignoreCase = true)
        if (!isJpeg || !exifOrientationNormal) return false
        if (width <= 0 || height <= 0) return false
        return maxOf(width, height) <= maxEdge && fileBytes in 1..maxPassThroughBytes
    }

    /** Normalizes a filename to a safe .jpg name after JPEG re-encoding. */
    fun jpegOutputName(originalName: String): String {
        val safe = originalName.replace('/', '_').replace('\\', '_').trim().ifBlank { "picture" }
        val stem = if (safe.contains('.')) safe.substringBeforeLast('.') else safe
        return "${stem.ifBlank { "picture" }}.jpg"
    }
}
