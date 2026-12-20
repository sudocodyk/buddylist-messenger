package com.sudocodyk.buddylist.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.sudocodyk.buddylist.domain.MediaPolicy
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

data class PreparedVideo(
    val videoFile: File,
    val posterFile: File?,
    val mimeType: String,
)

/**
 * On-device attachment normalization for Buddy List v2:
 * - Converts HEIC/HEIF photos to upright JPEG and honors EXIF orientation so images never render rotated or stretched.
 * - Generates crisp JPEG poster frames for videos and remuxes/transcodes MOV/HEVC to H.264 MP4 when needed.
 */
object MediaAttachmentHelper {

    fun deviceSupportsHevcHardwareDecode(): Boolean = try {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        list.codecInfos.any { info ->
            !info.isEncoder &&
                info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true) }
        }
    } catch (_: Throwable) {
        false
    }

    /**
     * Normalizes an image file (HEIC -> JPEG conversion + EXIF orientation uprighting).
     * Returns the normalized JPEG file (cached by source name/size/mtime) or [sourceFile] if already clean.
     */
    fun prepareImageForDisplay(
        sourceFile: File,
        mimeType: String?,
        cacheDir: File,
    ): File {
        if (!sourceFile.exists() || sourceFile.length() == 0L) return sourceFile
        val orientation = readExifOrientation(sourceFile)
        if (!MediaPolicy.needsImageNormalization(mimeType, sourceFile.name, orientation)) {
            return sourceFile
        }
        val outDir = File(cacheDir, "media_norm").apply { mkdirs() }
        val key = (sourceFile.absolutePath + ":" + sourceFile.length() + ":" + sourceFile.lastModified()).hashCode().toUInt().toString(16)
        val outFile = File(outDir, key + "-" + MediaPolicy.normalizedImageFileName(sourceFile.name))
        if (outFile.exists() && outFile.length() > 0L) {
            outFile.setLastModified(System.currentTimeMillis())
            return outFile
        }

        val decoded = decodeBitmap(sourceFile) ?: return sourceFile
        // On API 28+, ImageDecoder automatically applies EXIF orientation; BitmapFactory does not.
        val needsManualRotate = Build.VERSION.SDK_INT < Build.VERSION_CODES.P
        val upright = if (needsManualRotate) applyExifTransform(decoded, orientation) else decoded
        try {
            FileOutputStream(outFile).use { fos ->
                upright.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            if (outFile.exists() && outFile.length() > 0L) {
                pruneMediaCaches(cacheDir, protect = outFile)
                return outFile
            }
            return sourceFile
        } catch (_: Throwable) {
            outFile.delete()
            return sourceFile
        } finally {
            if (upright !== decoded) upright.recycle()
            decoded.recycle()
        }
    }

    private fun readExifOrientation(file: File): Int = try {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (_: Throwable) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun decodeBitmap(file: File): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = ImageDecoder.createSource(file)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxSide = maxOf(info.size.width, info.size.height)
                if (maxSide > 2048) {
                    val scale = 2048f / maxSide
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            var sample = 1
            while (maxOf(opts.outWidth, opts.outHeight) / sample > 2048) sample *= 2
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (_: Throwable) {
        null
    }

    private fun applyExifTransform(bitmap: Bitmap, orientation: Int): Bitmap {
        val deg = MediaPolicy.exifRotationDegrees(orientation)
        val flipH = MediaPolicy.exifFlipHorizontal(orientation)
        if (deg == 0 && !flipH) return bitmap
        val matrix = Matrix()
        if (flipH) matrix.postScale(-1f, 1f)
        if (deg != 0) matrix.postRotate(deg.toFloat())
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /**
     * Generates a JPEG poster frame thumbnail for [videoFile], honoring video rotation metadata.
     */
    fun generateVideoPoster(videoFile: File, cacheDir: File): File? {
        if (!videoFile.exists() || videoFile.length() == 0L) return null
        val posterDir = File(cacheDir, "video_posters").apply { mkdirs() }
        val key = (videoFile.absolutePath + ":" + videoFile.length() + ":" + videoFile.lastModified()).hashCode().toUInt().toString(16)
        val posterFile = File(posterDir, key + ".jpg")
        if (posterFile.exists() && posterFile.length() > 0L) return posterFile

        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
                ?: return null
            try {
                FileOutputStream(posterFile).use { fos ->
                    frame.compress(Bitmap.CompressFormat.JPEG, 86, fos)
                }
                if (posterFile.exists() && posterFile.length() > 0L) posterFile else null
            } finally {
                frame.recycle()
            }
        } catch (_: Throwable) {
            posterFile.delete()
            null
        } finally {
            try { retriever.release() } catch (_: Throwable) {}
        }
    }

    /**
     * Prepares a video attachment for reliable Android playback:
     * - Extracts poster frame thumbnail.
     * - Inspects video track codec and remuxes MOV -> MP4 or transcodes HEVC -> H.264 MP4 when needed.
     */
    fun prepareVideoForPlayback(
        sourceFile: File,
        mimeType: String?,
        cacheDir: File,
    ): PreparedVideo {
        val poster = generateVideoPoster(sourceFile, cacheDir)
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return PreparedVideo(sourceFile, poster, mimeType ?: "video/mp4")
        }
        val videoCodec = detectVideoCodecMime(sourceFile)
        val plan = MediaPolicy.planVideo(
            mimeType = mimeType,
            fileName = sourceFile.name,
            videoCodecMime = videoCodec,
            deviceSupportsHevc = deviceSupportsHevcHardwareDecode(),
        )
        if (plan == MediaPolicy.VideoPlan.PLAY_DIRECT) {
            return PreparedVideo(sourceFile, poster, mimeType ?: "video/mp4")
        }
        val outDir = File(cacheDir, "media_video_mp4").apply { mkdirs() }
        val key = (sourceFile.absolutePath + ":" + sourceFile.length() + ":" + sourceFile.lastModified()).hashCode().toUInt().toString(16)
        val mp4File = File(outDir, key + "-" + MediaPolicy.normalizedVideoFileName(sourceFile.name))
        if (mp4File.exists() && mp4File.length() > 0L) {
            mp4File.setLastModified(System.currentTimeMillis())
            val outPoster = poster ?: generateVideoPoster(mp4File, cacheDir)
            return PreparedVideo(mp4File, outPoster, "video/mp4")
        }

        val ok = when (plan) {
            MediaPolicy.VideoPlan.REMUX_TO_MP4 -> remuxToMp4(sourceFile, mp4File)
            // No remux fallback here: this plan only applies on devices without an HEVC decoder,
            // where a remuxed HEVC MP4 would be just as unplayable (and a timed-out transcode
            // should hand back the original file cleanly).
            MediaPolicy.VideoPlan.TRANSCODE_TO_H264_MP4 ->
                transcodeVideoToH264Mp4(sourceFile, mp4File)
            MediaPolicy.VideoPlan.PLAY_DIRECT -> false
        }
        return if (ok && mp4File.exists() && mp4File.length() > 0L) {
            pruneMediaCaches(cacheDir, protect = mp4File)
            PreparedVideo(mp4File, poster ?: generateVideoPoster(mp4File, cacheDir), "video/mp4")
        } else {
            mp4File.delete()
            PreparedVideo(sourceFile, poster, mimeType ?: "video/mp4")
        }
    }

    private fun detectVideoCodecMime(file: File): String? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) return mime
            }
            null
        } catch (_: Throwable) {
            null
        } finally {
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    /** Fast lossless remux from QuickTime MOV container into standard MP4 container, preserving rotation. */
    private fun remuxToMp4(input: File, output: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var succeeded = false
        return         try {
            extractor.setDataSource(input.absolutePath)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = HashMap<Int, Int>()
            val declaredSizes = ArrayList<Int>()
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    trackMap[i] = muxer.addTrack(fmt)
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        runCatching { fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrNull()?.let { declaredSizes += it }
                    }
                    if (mime.startsWith("video/") && fmt.containsKey(MediaFormat.KEY_ROTATION)) {
                        muxer.setOrientationHint(fmt.getInteger(MediaFormat.KEY_ROTATION))
                    }
                }
            }
            if (trackMap.isEmpty()) return false
            muxer.start()
            // At least 2 MB so big 4K keyframes fit even when KEY_MAX_INPUT_SIZE is absent or small.
            var buf = ByteBuffer.allocate(MediaPolicy.remuxBufferSize(declaredSizes))
            val info = MediaCodec.BufferInfo()
            while (true) {
                val srcTrack = extractor.sampleTrackIndex
                if (srcTrack < 0) break
                val dstTrack = trackMap[srcTrack]
                if (dstTrack == null) {
                    extractor.advance()
                    continue
                }
                info.offset = 0
                // Read the sample, growing the buffer if it does not fit (sample stays unread on failure).
                var size = -1
                while (true) {
                    buf.clear()
                    // API 28+: ask the sample size first so an oversized keyframe never gets truncated.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val needed = runCatching { extractor.sampleSize }.getOrDefault(-1L)
                        while (needed > buf.capacity()) {
                            val grown = MediaPolicy.grownRemuxBufferSize(buf.capacity()) ?: return false
                            buf = ByteBuffer.allocate(grown)
                        }
                    }
                    val tooSmall = try {
                        size = extractor.readSampleData(buf, 0)
                        size > buf.capacity()
                    } catch (_: IllegalArgumentException) {
                        true
                    }
                    if (!tooSmall) break
                    val grown = MediaPolicy.grownRemuxBufferSize(buf.capacity()) ?: return false
                    buf = ByteBuffer.allocate(grown)
                }
                info.size = size
                if (info.size < 0) break
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(dstTrack, buf, info)
                extractor.advance()
            }
            muxer.stop()
            succeeded = true
            true
        } catch (_: Throwable) {
            false
        } finally {
            try { muxer?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
            if (!succeeded) deletePartial(output)
        }
    }

    /** Removes a partial/failed MP4 output right away so it never lingers in the cache. */
    private fun deletePartial(output: File) {
        try { if (output.exists()) output.delete() } catch (_: Throwable) {}
    }

    /** Cache directories for normalized media, capped together at [MediaPolicy.MEDIA_CACHE_MAX_BYTES]. */
    private val MEDIA_CACHE_DIRS = listOf("media_norm", "media_video_mp4")

    /**
     * LRU-prunes the normalized photo and video caches so together they stay within 150 MB.
     * [protect] is the file just produced (about to be opened) and is never deleted.
     */
    @Synchronized
    fun pruneMediaCaches(cacheDir: File, protect: File? = null, maxBytes: Long = MediaPolicy.MEDIA_CACHE_MAX_BYTES) {
        try {
            val files = MEDIA_CACHE_DIRS.flatMap { File(cacheDir, it).listFiles()?.toList().orEmpty() }
                .filter { it.isFile }
            val entries = files.map { MediaPolicy.CacheEntry(it.absolutePath, it.length(), it.lastModified()) }
            val evict = MediaPolicy.lruEvictions(entries, maxBytes, protect?.let { setOf(it.absolutePath) }.orEmpty())
            evict.forEach { File(it).delete() }
        } catch (_: Throwable) {
            // Cache pruning is best-effort.
        }
    }

    /**
     * On-device MediaCodec HEVC -> H.264 MP4 transcode.
     * Used when a device lacks hardware HEVC playback support.
     *
     * Hardened:
     * - Bounded by a wall-clock limit and a no-progress stall limit, so it can never spin forever.
     * - Passes the source audio track through into the MP4 so videos keep their sound.
     * - Copies decoder frames into the encoder honoring each plane's row stride and pixel stride
     *   (via Image planes), instead of a raw buffer copy.
     */
    private fun transcodeVideoToH264Mp4(input: File, output: File): Boolean {
        val extractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var succeeded = false
        return         try {
            extractor.setDataSource(input.absolutePath)
            var videoTrack = -1
            var videoFormat: MediaFormat? = null
            var audioTrack = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (videoTrack < 0 && mime.startsWith("video/")) {
                    videoTrack = i
                    videoFormat = fmt
                } else if (audioTrack < 0 && mime.startsWith("audio/")) {
                    audioTrack = i
                    audioFormat = fmt
                }
            }
            if (videoTrack < 0 || videoFormat == null) return failTranscode()
            extractor.selectTrack(videoTrack)

            val width = videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            val height = videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) videoFormat.getInteger(MediaFormat.KEY_ROTATION) else 0
            val fps = if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                runCatching { videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30)
            } else 30
            val durationUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) {
                runCatching { videoFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            } else 0L

            val outFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 4).coerceIn(1_500_000, 8_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(1, 120))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val srcMime = videoFormat.getString(MediaFormat.KEY_MIME)!!
            decoder = MediaCodec.createDecoderByType(srcMime)
            // Ask the decoder for a flexible YUV layout so getOutputImage() gives us plane strides.
            runCatching {
                videoFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            }
            decoder.configure(videoFormat, null, null, 0)
            decoder.start()

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)

            var muxVideoTrack = -1
            var muxAudioTrack = -1
            var audioPassthrough = false
            var muxerStarted = false
            var inputDone = false
            var decodeDone = false
            var encoderEosQueued = false
            var encodeDone = false
            var pendingDecIdx = -1
            var pendingDecInfo: MediaCodec.BufferInfo? = null
            var framesWritten = 0
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            val startedAt = android.os.SystemClock.elapsedRealtime()
            // Generous wall clock: 3x the clip duration (min 60 s), never more than 15 min.
            val wallLimitMs = (durationUs / 1000L * 3).coerceIn(60_000L, 15 * 60_000L)
            val stallLimitMs = 30_000L
            var lastProgressAt = startedAt

            while (!encodeDone) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - startedAt > wallLimitMs || now - lastProgressAt > stallLimitMs) {
                    return failTranscode()
                }
                var progressed = false

                // 1. Feed compressed samples to the decoder.
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                        progressed = true
                    }
                }

                // 2. Pull decoded frames (held until the encoder has an input buffer, so no frame is dropped).
                if (!decodeDone && pendingDecIdx < 0) {
                    val decIdx = decoder.dequeueOutputBuffer(decInfo, 5_000)
                    if (decIdx >= 0) {
                        pendingDecIdx = decIdx
                        pendingDecInfo = MediaCodec.BufferInfo().apply {
                            set(decInfo.offset, decInfo.size, decInfo.presentationTimeUs, decInfo.flags)
                        }
                        progressed = true
                    }
                }

                // 3. Hand the held frame (or EOS) to the encoder.
                if (pendingDecIdx >= 0) {
                    val info = pendingDecInfo!!
                    val isEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    val encInIdx = encoder.dequeueInputBuffer(5_000)
                    if (encInIdx >= 0) {
                        var queued = 0
                        if (info.size > 0) {
                            queued = copyDecodedFrameToEncoder(decoder, pendingDecIdx, info, encoder, encInIdx, width, height)
                        }
                        val flags = if (isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                        encoder.queueInputBuffer(encInIdx, 0, queued, info.presentationTimeUs, flags)
                        if (isEos) {
                            encoderEosQueued = true
                            decodeDone = true
                        }
                        decoder.releaseOutputBuffer(pendingDecIdx, false)
                        pendingDecIdx = -1
                        pendingDecInfo = null
                        progressed = true
                    }
                } else if (decodeDone && !encoderEosQueued) {
                    // Decoder finished without an EOS-flagged output buffer: signal EOS ourselves.
                    val encInIdx = encoder.dequeueInputBuffer(5_000)
                    if (encInIdx >= 0) {
                        encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        encoderEosQueued = true
                        progressed = true
                    }
                }

                // 4. Drain encoded output.
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 5_000)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            // Add the audio track (passthrough) before the muxer starts.
                            if (audioTrack >= 0 && audioFormat != null) {
                                muxAudioTrack = try {
                                    muxer.addTrack(audioFormat).also { audioPassthrough = true }
                                } catch (_: Throwable) {
                                    -1 // Unsupported audio codec for MP4: keep the video, drop audio.
                                }
                            }
                            muxer.start()
                            muxerStarted = true
                        }
                        progressed = true
                    }
                    encOutIdx >= 0 -> {
                        val encoded = encoder.getOutputBuffer(encOutIdx)
                        if (encoded != null && encInfo.size > 0 && muxerStarted && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            encoded.position(encInfo.offset)
                            encoded.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxVideoTrack, encoded, encInfo)
                            framesWritten++
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encodeDone = true
                        progressed = true
                    }
                }
                if (progressed) lastProgressAt = android.os.SystemClock.elapsedRealtime()
            }

            // 5. Copy the original audio samples through unchanged.
            if (muxerStarted && audioPassthrough && muxAudioTrack >= 0) {
                copyAudioTrack(audioExtractor, input, audioTrack, muxer, muxAudioTrack)
            }

            if (muxerStarted) muxer.stop()
            succeeded = muxerStarted && framesWritten > 0
            if (succeeded) true else failTranscode()
        } catch (_: Throwable) {
            failTranscode()
        } finally {
            try { decoder?.stop(); decoder?.release() } catch (_: Throwable) {}
            try { encoder?.stop(); encoder?.release() } catch (_: Throwable) {}
            try { muxer?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
            try { audioExtractor.release() } catch (_: Throwable) {}
            // Timeout, stall, or any failure: drop the partial MP4 immediately.
            if (!succeeded) deletePartial(output)
        }
    }

    private fun failTranscode(): Boolean = false

    /** Copies the source audio track's compressed samples into [muxer] unchanged. */
    private fun copyAudioTrack(audioExtractor: MediaExtractor, input: File, audioTrack: Int, muxer: MediaMuxer, muxAudioTrack: Int) {
        try {
            audioExtractor.setDataSource(input.absolutePath)
            val fmt = audioExtractor.getTrackFormat(audioTrack)
            audioExtractor.selectTrack(audioTrack)
            val maxBuf = if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                maxOf(runCatching { fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0), 64 * 1024)
            } else 256 * 1024
            val buf = ByteBuffer.allocate(maxBuf)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = audioExtractor.readSampleData(buf, 0)
                if (size < 0) break
                info.set(0, size, audioExtractor.sampleTime, audioExtractor.sampleFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                muxer.writeSampleData(muxAudioTrack, buf, info)
                if (!audioExtractor.advance()) break
            }
        } catch (_: Throwable) {
            // Audio passthrough is best-effort; the video track is already written.
        }
    }

    /**
     * Copies a decoded YUV420 frame into the encoder's input, respecting row stride and pixel stride
     * on both sides. Returns the number of bytes queued.
     */
    private fun copyDecodedFrameToEncoder(
        decoder: MediaCodec,
        decIdx: Int,
        info: MediaCodec.BufferInfo,
        encoder: MediaCodec,
        encInIdx: Int,
        width: Int,
        height: Int,
    ): Int {
        val srcImage = try { decoder.getOutputImage(decIdx) } catch (_: Throwable) { null }
        val dstImage = try { encoder.getInputImage(encInIdx) } catch (_: Throwable) { null }
        if (srcImage != null && dstImage != null) {
            try {
                val w = minOf(width, srcImage.width, dstImage.width)
                val h = minOf(height, srcImage.height, dstImage.height)
                for (plane in 0 until 3) {
                    val sub = if (plane == 0) 1 else 2
                    copyPlane(
                        srcImage.planes[plane], dstImage.planes[plane],
                        (w + sub - 1) / sub, (h + sub - 1) / sub,
                    )
                }
                return w * h * 3 / 2
            } catch (_: Throwable) {
                // fall through to raw copy
            }
        }
        // Fallback: raw buffer copy (codec produced no Image).
        val outBuf = decoder.getOutputBuffer(decIdx) ?: return 0
        val encInBuf = encoder.getInputBuffer(encInIdx) ?: return 0
        encInBuf.clear()
        outBuf.position(info.offset)
        outBuf.limit(info.offset + info.size)
        val copyBytes = minOf(info.size, encInBuf.remaining())
        encInBuf.put(outBuf.slice().apply { limit(copyBytes) })
        return copyBytes
    }

    /** Copies one YUV plane sample-by-sample, honoring row stride and pixel stride of both planes. */
    private fun copyPlane(src: Image.Plane, dst: Image.Plane, planeWidth: Int, planeHeight: Int) {
        val sb = src.buffer.duplicate()
        val db = dst.buffer.duplicate()
        val sRow = src.rowStride
        val dRow = dst.rowStride
        val sPix = src.pixelStride
        val dPix = dst.pixelStride
        val sBase = sb.position()
        val dBase = db.position()
        if (sPix == 1 && dPix == 1) {
            val row = ByteArray(planeWidth)
            for (y in 0 until planeHeight) {
                val sp = sBase + y * sRow
                val dp = dBase + y * dRow
                if (sp + planeWidth > sb.limit() || dp + planeWidth > db.limit()) break
                sb.position(sp); sb.get(row, 0, planeWidth)
                db.position(dp); db.put(row, 0, planeWidth)
            }
            return
        }
        for (y in 0 until planeHeight) {
            for (x in 0 until planeWidth) {
                val sp = sBase + y * sRow + x * sPix
                val dp = dBase + y * dRow + x * dPix
                if (sp >= sb.limit() || dp >= db.limit()) break
                db.put(dp, sb.get(sp))
            }
        }
    }
}
