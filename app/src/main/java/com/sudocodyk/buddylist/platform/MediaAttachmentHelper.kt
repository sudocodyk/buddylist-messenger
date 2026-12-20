package com.sudocodyk.buddylist.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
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
        if (outFile.exists() && outFile.length() > 0L) return outFile

        val decoded = decodeBitmap(sourceFile) ?: return sourceFile
        // On API 28+, ImageDecoder automatically applies EXIF orientation; BitmapFactory does not.
        val needsManualRotate = Build.VERSION.SDK_INT < Build.VERSION_CODES.P
        val upright = if (needsManualRotate) applyExifTransform(decoded, orientation) else decoded
        try {
            FileOutputStream(outFile).use { fos ->
                upright.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            return if (outFile.exists() && outFile.length() > 0L) outFile else sourceFile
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
            val outPoster = poster ?: generateVideoPoster(mp4File, cacheDir)
            return PreparedVideo(mp4File, outPoster, "video/mp4")
        }

        val ok = when (plan) {
            MediaPolicy.VideoPlan.REMUX_TO_MP4 -> remuxToMp4(sourceFile, mp4File)
            MediaPolicy.VideoPlan.TRANSCODE_TO_H264_MP4 ->
                transcodeVideoToH264Mp4(sourceFile, mp4File) || remuxToMp4(sourceFile, mp4File)
            MediaPolicy.VideoPlan.PLAY_DIRECT -> false
        }
        return if (ok && mp4File.exists() && mp4File.length() > 0L) {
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
        return try {
            extractor.setDataSource(input.absolutePath)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = HashMap<Int, Int>()
            var maxBuf = 256 * 1024
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    trackMap[i] = muxer.addTrack(fmt)
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        maxBuf = maxOf(maxBuf, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                    }
                    if (mime.startsWith("video/") && fmt.containsKey(MediaFormat.KEY_ROTATION)) {
                        muxer.setOrientationHint(fmt.getInteger(MediaFormat.KEY_ROTATION))
                    }
                }
            }
            if (trackMap.isEmpty()) return false
            muxer.start()
            val buf = ByteBuffer.allocate(maxBuf)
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
                info.size = extractor.readSampleData(buf, 0)
                if (info.size < 0) break
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(dstTrack, buf, info)
                extractor.advance()
            }
            muxer.stop()
            true
        } catch (_: Throwable) {
            false
        } finally {
            try { muxer?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    /**
     * On-device MediaCodec HEVC -> H.264 MP4 transcode.
     * Used when a device lacks hardware HEVC playback support.
     */
    private fun transcodeVideoToH264Mp4(input: File, output: File): Boolean {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(input.absolutePath)
            var videoTrack = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    videoTrack = i
                    videoFormat = fmt
                    break
                }
            }
            if (videoTrack < 0 || videoFormat == null) return false
            extractor.selectTrack(videoTrack)

            val width = videoFormat.getInteger(MediaFormat.KEY_WIDTH)
            val height = videoFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) videoFormat.getInteger(MediaFormat.KEY_ROTATION) else 0
            val fps = if (videoFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) videoFormat.getInteger(MediaFormat.KEY_FRAME_RATE) else 30

            val outFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 4).coerceIn(1_500_000, 8_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            decoder = MediaCodec.createDecoderByType(videoFormat.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(videoFormat, null, null, 0)
            decoder.start()

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotation != 0) muxer.setOrientationHint(rotation)

            var muxVideoTrack = -1
            var muxerStarted = false
            var inputDone = false
            var decodeDone = false
            var encodeDone = false
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()

            while (!encodeDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000)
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
                    }
                }
                if (!decodeDone) {
                    val decIdx = decoder.dequeueOutputBuffer(decInfo, 10_000)
                    if (decIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(decIdx)
                        val encInIdx = encoder.dequeueInputBuffer(10_000)
                        if (encInIdx >= 0) {
                            val encInBuf = encoder.getInputBuffer(encInIdx)!!
                            encInBuf.clear()
                            if (outBuf != null && decInfo.size > 0) {
                                outBuf.position(decInfo.offset)
                                outBuf.limit(decInfo.offset + decInfo.size)
                                val copyBytes = minOf(decInfo.size, encInBuf.remaining())
                                val slice = outBuf.slice().apply { limit(copyBytes) }
                                encInBuf.put(slice)
                                encoder.queueInputBuffer(encInIdx, 0, copyBytes, decInfo.presentationTimeUs, decInfo.flags)
                            } else {
                                encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs, decInfo.flags)
                            }
                        }
                        decoder.releaseOutputBuffer(decIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) decodeDone = true
                    }
                }
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 10_000)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            muxVideoTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    encOutIdx >= 0 -> {
                        val encoded = encoder.getOutputBuffer(encOutIdx)
                        if (encoded != null && encInfo.size > 0 && muxerStarted && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            encoded.position(encInfo.offset)
                            encoded.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxVideoTrack, encoded, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encodeDone = true
                    }
                }
            }
            if (muxerStarted) muxer.stop()
            muxerStarted
        } catch (_: Throwable) {
            false
        } finally {
            try { decoder?.stop(); decoder?.release() } catch (_: Throwable) {}
            try { encoder?.stop(); encoder?.release() } catch (_: Throwable) {}
            try { muxer?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }
}
