package com.sudocodyk.buddylist.domain

/**
 * Pure rules for Buddy List's in-app photo grid.
 * Keeps MediaStore ordering, the 120-photo cap, empty-state copy, and the permission name
 * testable on the JVM without launching Android's system Photo Picker.
 */
data class GalleryPhoto(
    val id: Long,
    val uri: String,
    val name: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
)

object PhotoPickerLogic {
    const val MAX_RECENT = 120
    const val THUMB_PX = 320
    const val COLUMNS = 3

    const val PERM_READ_MEDIA_IMAGES = "android.permission.READ_MEDIA_IMAGES"
    const val PERM_READ_EXTERNAL_STORAGE = "android.permission.READ_EXTERNAL_STORAGE"
    const val PERM_READ_MEDIA_VISUAL_USER_SELECTED = "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"

    fun permissionForSdk(sdkInt: Int): String =
        if (sdkInt >= 33) PERM_READ_MEDIA_IMAGES else PERM_READ_EXTERNAL_STORAGE

    /** Newest first, capped so the grid never materializes the whole gallery. */
    fun recent(photos: List<GalleryPhoto>, limit: Int = MAX_RECENT): List<GalleryPhoto> =
        photos.sortedWith(compareByDescending<GalleryPhoto> { it.dateAddedSec }.thenByDescending { it.id })
            .take(limit.coerceAtLeast(0))

    fun isEmpty(photos: List<GalleryPhoto>): Boolean = photos.isEmpty()

    fun emptyMessage(): String = "No photos found. Use Browse Files… to pick one."

    fun loadingMessage(): String = "Loading photos…"

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "${kb.toInt()} KB"
        val mb = kb / 1024.0
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    fun selectionLabel(name: String, sizeBytes: Long): String {
        val clean = name.substringAfterLast('/').ifBlank { "Photo" }
        val size = formatSize(sizeBytes)
        return if (size.isEmpty()) clean else "$clean · $size"
    }

    /**
     * Full gallery access, or Android 14+ partial access to photos the user selected.
     */
    fun hasGalleryAccess(
        sdkInt: Int,
        readMediaImages: Boolean,
        readExternalStorage: Boolean,
        visualUserSelected: Boolean,
    ): Boolean = when {
        sdkInt >= 34 -> readMediaImages || visualUserSelected
        sdkInt >= 33 -> readMediaImages
        else -> readExternalStorage
    }

    /** Permissions to request for gallery access, including Android 14+ partial photo access. */
    fun permissionsToRequest(sdkInt: Int): Array<String> = when {
        sdkInt >= 34 -> arrayOf(PERM_READ_MEDIA_IMAGES, PERM_READ_MEDIA_VISUAL_USER_SELECTED)
        sdkInt >= 33 -> arrayOf(PERM_READ_MEDIA_IMAGES)
        else -> arrayOf(PERM_READ_EXTERNAL_STORAGE)
    }

    /**
     * Android 14+ partial-only access: the user picked specific photos, but did not grant
     * full READ_MEDIA_IMAGES. The grid can show those photos, and "Select more…" can add more.
     */
    fun isPartialAccess(
        sdkInt: Int,
        readMediaImages: Boolean,
        visualUserSelected: Boolean,
    ): Boolean = sdkInt >= 34 && !readMediaImages && visualUserSelected

    /**
     * After the user has already denied once, a false rationale means Android will not show
     * the system dialog again ("Don't ask again" / permanently denied).
     */
    fun isPermanentlyDenied(deniedThisSession: Boolean, granted: Boolean, shouldShowRationale: Boolean): Boolean =
        deniedThisSession && !granted && !shouldShowRationale

    /**
     * MediaStore selection that hides in-flight camera writes and empty rows.
     * IS_PENDING exists from API 29. SIZE > 0 is applied on every API.
     */
    fun gallerySelection(
        sdkInt: Int,
        sizeColumn: String = "_size",
        pendingColumn: String = "is_pending",
    ): String = if (sdkInt >= 29) {
        "$pendingColumn = 0 AND $sizeColumn > 0"
    } else {
        "$sizeColumn > 0"
    }

    fun isReadableGalleryRow(sizeBytes: Long, pending: Boolean): Boolean = sizeBytes > 0L && !pending
}
