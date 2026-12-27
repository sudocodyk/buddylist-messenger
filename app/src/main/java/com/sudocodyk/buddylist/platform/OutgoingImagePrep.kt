package com.sudocodyk.buddylist.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import com.sudocodyk.buddylist.domain.ImagePrepMath
import java.io.File

/**
 * OOM-safe outgoing image preparation:
 * - Reads bounds first (inJustDecodeBounds) + power-of-two inSampleSize
 * - Applies EXIF orientation so portrait photos never arrive sideways
 * - Scales longest edge to <= 2048 px and encodes JPEG (~88% quality)
 * - Passes small normal-orientation JPEGs (<= 2048 px, <= 1.5 MB) and GIFs through untouched
 * - Writes output to an app-owned outbox directory so retries survive cache clears & process death
 */
object OutgoingImagePrep {

    data class PreparedImage(
        val file: File,
        val name: String,
        val mime: String,
    )

    data class CopiedUri(
        val file: File,
        val name: String,
        val mime: String,
    )

    /** Copies a content:// URI immediately into app-owned storage while temporary read grant is active. */
    fun copyUriToFile(context: Context, uri: Uri, destDir: File): CopiedUri {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)?.takeIf { it.isNotBlank() } ?: "image/jpeg"
        var name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            }
        }.getOrNull() ?: "picture"
        name = name.replace('/', '_').replace('\\', '_').trim().ifBlank { "picture" }
        if (!name.contains('.')) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
            name += ".$ext"
        }
        destDir.mkdirs()
        val rawFile = File(destDir, name)
        resolver.openInputStream(uri)?.use { input ->
            rawFile.outputStream().use { out -> input.copyTo(out) }
        } ?: throw IllegalStateException("Couldn't read the selected image.")
        return CopiedUri(rawFile, name, mime)
    }

    /** Prepares an image directly from a content:// URI into [outboxDir]/[tempGuid]/. */
    fun prepare(context: Context, uri: Uri, outboxDir: File, tempGuid: String): PreparedImage {
        val stagingDir = File(context.cacheDir, "outgoing_stage/$tempGuid")
        try {
            val copied = copyUriToFile(context, uri, stagingDir)
            return prepareFile(copied.file, copied.name, copied.mime, outboxDir, tempGuid)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    /** Prepares an already-copied local image file into [outboxDir]/[tempGuid]/. */
    fun prepareFile(
        rawFile: File,
        originalName: String,
        originalMime: String,
        outboxDir: File,
        tempGuid: String,
    ): PreparedImage {
        val targetDir = File(outboxDir, tempGuid).apply { mkdirs() }
        val safeName = originalName.replace('/', '_').replace('\\', '_').trim().ifBlank { "picture.jpg" }

        // Keep animated GIFs intact instead of flattening them to a static JPEG.
        if (originalMime.equals("image/gif", ignoreCase = true) || safeName.endsWith(".gif", ignoreCase = true)) {
            val dest = File(targetDir, safeName)
            rawFile.copyTo(dest, overwrite = true)
            return PreparedImage(dest, safeName, "image/gif")
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(rawFile.absolutePath, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight

        if (srcW <= 0 || srcH <= 0) {
            // Non-decodable format: preserve original bytes safely.
            val dest = File(targetDir, safeName)
            rawFile.copyTo(dest, overwrite = true)
            return PreparedImage(dest, safeName, originalMime)
        }

        val orientation = runCatching {
            ExifInterface(rawFile.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val exifNormal = orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED

        if (ImagePrepMath.shouldPassThrough(originalMime, srcW, srcH, rawFile.length(), exifNormal)) {
            val dest = File(targetDir, safeName)
            rawFile.copyTo(dest, overwrite = true)
            return PreparedImage(dest, safeName, "image/jpeg")
        }

        val sample = ImagePrepMath.computeSampleSize(srcW, srcH)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(rawFile.absolutePath, decodeOpts)
        if (decoded == null) {
            val dest = File(targetDir, safeName)
            rawFile.copyTo(dest, overwrite = true)
            return PreparedImage(dest, safeName, originalMime)
        }

        var oriented: Bitmap = decoded
        var finalBitmap: Bitmap? = null
        val outName = ImagePrepMath.jpegOutputName(safeName)
        val outFile = File(targetDir, outName)
        try {
            oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()

            val (targetW, targetH) = ImagePrepMath.targetDimensions(oriented.width, oriented.height)
            finalBitmap = if (oriented.width > targetW || oriented.height > targetH) {
                Bitmap.createScaledBitmap(oriented, targetW, targetH, true).also {
                    if (it !== oriented) oriented.recycle()
                }
            } else {
                oriented
            }
            outFile.outputStream().use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, ImagePrepMath.JPEG_QUALITY, out)
            }
        } finally {
            val f = finalBitmap
            if (f != null && !f.isRecycled) f.recycle()
            if (!oriented.isRecycled) oriented.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
        return PreparedImage(outFile, outName, "image/jpeg")
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }

    /**
     * Best-effort startup cleanup for abandoned temporary photo staging/share directories so
     * multi-day trips don't accumulate orphaned 50 MP copies. Never touches active outbox items.
     */
    fun cleanupStaleTempDirs(
        filesDir: File,
        cacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = 24L * 60 * 60 * 1000,
    ) {
        val dirs = listOf(File(filesDir, "shared_incoming"), File(cacheDir, "outgoing_stage"))
        for (root in dirs) {
            if (!root.isDirectory) continue
            root.listFiles()?.forEach { child ->
                val age = nowMs - child.lastModified()
                if (age >= maxAgeMs) runCatching { child.deleteRecursively() }
            }
        }
    }
}
