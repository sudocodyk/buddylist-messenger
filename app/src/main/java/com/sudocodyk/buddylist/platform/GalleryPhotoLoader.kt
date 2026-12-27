package com.sudocodyk.buddylist.platform

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import com.sudocodyk.buddylist.domain.GalleryPhoto
import com.sudocodyk.buddylist.domain.PhotoPickerLogic

/** Reads the most recent gallery images from MediaStore. Call from a background dispatcher. */
object GalleryPhotoLoader {

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasAccess(context: Context): Boolean {
        return PhotoPickerLogic.hasGalleryAccess(
            sdkInt = Build.VERSION.SDK_INT,
            readMediaImages = Build.VERSION.SDK_INT >= 33 && granted(context, Manifest.permission.READ_MEDIA_IMAGES),
            readExternalStorage = granted(context, Manifest.permission.READ_EXTERNAL_STORAGE),
            visualUserSelected = Build.VERSION.SDK_INT >= 34 &&
                granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED),
        )
    }

    fun isPartialAccess(context: Context): Boolean =
        PhotoPickerLogic.isPartialAccess(
            sdkInt = Build.VERSION.SDK_INT,
            readMediaImages = Build.VERSION.SDK_INT >= 33 && granted(context, Manifest.permission.READ_MEDIA_IMAGES),
            visualUserSelected = Build.VERSION.SDK_INT >= 34 &&
                granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED),
        )

    fun loadRecent(context: Context, limit: Int = PhotoPickerLogic.MAX_RECENT): List<GalleryPhoto> {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED,
        )
        val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        val selection = PhotoPickerLogic.gallerySelection(
            sdkInt = Build.VERSION.SDK_INT,
            sizeColumn = MediaStore.Images.Media.SIZE,
            pendingColumn = MediaStore.MediaColumns.IS_PENDING,
        )
        val cursor = if (Build.VERSION.SDK_INT >= 26) {
            val args = Bundle().apply {
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sort)
                putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
            }
            context.contentResolver.query(collection, projection, args, null)
        } else {
            context.contentResolver.query(collection, projection, selection, null, sort)
        }
        val found = ArrayList<GalleryPhoto>()
        cursor?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = c.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeCol = c.getColumnIndex(MediaStore.Images.Media.SIZE)
            val dateCol = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
            while (c.moveToNext() && found.size < limit) {
                val id = c.getLong(idCol)
                val uri = ContentUris.withAppendedId(collection, id)
                val name = if (nameCol >= 0) c.getString(nameCol).orEmpty() else ""
                val size = if (sizeCol >= 0) c.getLong(sizeCol) else 0L
                val date = if (dateCol >= 0) c.getLong(dateCol) else 0L
                if (!PhotoPickerLogic.isReadableGalleryRow(sizeBytes = size, pending = false)) continue
                found += GalleryPhoto(
                    id = id,
                    uri = uri.toString(),
                    name = name.ifBlank { "Photo" },
                    sizeBytes = size,
                    dateAddedSec = date,
                )
            }
        }
        return PhotoPickerLogic.recent(found, limit)
    }

    /** Display name and byte size for a file picked through Browse Files… (SAF / GetContent). */
    fun describeUri(context: Context, uri: Uri): Pair<String, Long> {
        var name = ""
        var size = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val nameCol = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeCol = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameCol >= 0) name = c.getString(nameCol).orEmpty()
                    if (sizeCol >= 0 && !c.isNull(sizeCol)) size = c.getLong(sizeCol)
                }
            }
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':').orEmpty()
        }
        return name.ifBlank { "Photo" } to size
    }
}
