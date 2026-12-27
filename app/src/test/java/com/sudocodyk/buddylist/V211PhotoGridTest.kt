package com.sudocodyk.buddylist

import com.sudocodyk.buddylist.domain.GalleryPhoto
import com.sudocodyk.buddylist.domain.PhotoPickerLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V211PhotoGridTest {

    private fun repoFile(rel: String): File {
        val candidates = listOf(File(rel), File("app/$rel"), File("../$rel"))
        return candidates.first { it.exists() }
    }

    private fun mainSources(): List<File> {
        val root = repoFile("src/main")
        return root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }.toList()
    }

    @Test
    fun noPickVisualMediaRemainsInMainSources() {
        val hits = mainSources().filter { it.readText().contains("PickVisualMedia") }
        assertTrue("PickVisualMedia still referenced in: ${hits.map { it.path }}", hits.isEmpty())
        val appRoot = repoFile("src/main/java/com/sudocodyk/buddylist/ui/AppRoot.kt").readText()
        assertTrue(appRoot.contains("PhotoPickerSheet"))
        assertTrue(appRoot.contains("GetContent()"))
        assertTrue(appRoot.contains("browseFiles.launch(\"image/*\")"))
    }

    @Test
    fun manifestDeclaresGalleryReadPermissions() {
        val manifest = repoFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.READ_MEDIA_IMAGES"))
        assertTrue(manifest.contains("android.permission.READ_EXTERNAL_STORAGE"))
        assertTrue(manifest.contains("android:maxSdkVersion=\"32\""))
    }

    @Test
    fun blueBubblesClientStreamsAttachmentsWithoutReadBytes() {
        val clientSrc = repoFile("src/main/java/com/sudocodyk/buddylist/data/BlueBubblesClient.kt").readText()
        val send = clientSrc.substringAfter("suspend fun sendAttachment").substringBefore("suspend fun downloadAttachment")
        assertTrue(send.contains("file.asRequestBody(mime.toMediaType())"))
        assertFalse(send.contains("readBytes()"))
    }

    @Test
    fun recentPhotosAreNewestFirstAndCappedAt120() {
        val photos = (1..150).map { i ->
            GalleryPhoto(
                id = i.toLong(),
                uri = "content://media/external/images/media/$i",
                name = "IMG_$i.jpg",
                sizeBytes = i * 1000L,
                dateAddedSec = i.toLong(),
            )
        }.shuffled()
        val recent = PhotoPickerLogic.recent(photos)
        assertEquals(120, recent.size)
        assertEquals(PhotoPickerLogic.MAX_RECENT, recent.size)
        assertEquals(150L, recent.first().id)
        assertEquals(31L, recent.last().id)
        assertTrue(recent.zipWithNext().all { (a, b) -> a.dateAddedSec >= b.dateAddedSec })
    }

    @Test
    fun emptyGalleryUsesEmptyStateCopy() {
        assertTrue(PhotoPickerLogic.isEmpty(emptyList()))
        assertFalse(PhotoPickerLogic.isEmpty(listOf(GalleryPhoto(1, "content://x", "a.jpg", 10, 1))))
        assertTrue(PhotoPickerLogic.emptyMessage().contains("Browse Files"))
        assertEquals(3, PhotoPickerLogic.COLUMNS)
        assertEquals(320, PhotoPickerLogic.THUMB_PX)
    }

    @Test
    fun permissionNameFollowsAndroidVersion() {
        assertEquals(PhotoPickerLogic.PERM_READ_EXTERNAL_STORAGE, PhotoPickerLogic.permissionForSdk(32))
        assertEquals(PhotoPickerLogic.PERM_READ_MEDIA_IMAGES, PhotoPickerLogic.permissionForSdk(33))
        assertEquals(PhotoPickerLogic.PERM_READ_MEDIA_IMAGES, PhotoPickerLogic.permissionForSdk(36))
        assertTrue(PhotoPickerLogic.hasGalleryAccess(36, readMediaImages = true, readExternalStorage = false, visualUserSelected = false))
        assertTrue(PhotoPickerLogic.hasGalleryAccess(34, readMediaImages = false, readExternalStorage = false, visualUserSelected = true))
        assertFalse(PhotoPickerLogic.hasGalleryAccess(33, readMediaImages = false, readExternalStorage = true, visualUserSelected = true))
        assertTrue(PhotoPickerLogic.hasGalleryAccess(32, readMediaImages = false, readExternalStorage = true, visualUserSelected = false))
    }

    @Test
    fun selectionLabelShowsNameAndSize() {
        assertEquals("castle.jpg · 12.4 MB", PhotoPickerLogic.selectionLabel("DCIM/castle.jpg", (12.4 * 1024 * 1024).toLong()))
        assertEquals("Photo", PhotoPickerLogic.selectionLabel("", 0))
    }

    @Test
    fun photoGridDownsamplesThumbnails() {
        val sheet = repoFile("src/main/java/com/sudocodyk/buddylist/ui/disney/PhotoPickerSheet.kt").readText()
        assertTrue(sheet.contains("LazyVerticalGrid"))
        assertTrue(sheet.contains("GridCells.Fixed(PhotoPickerLogic.COLUMNS)"))
        assertTrue(sheet.contains(".size(PhotoPickerLogic.THUMB_PX, PhotoPickerLogic.THUMB_PX)"))
        assertTrue(sheet.contains("Dispatchers.IO"))
        val loader = repoFile("src/main/java/com/sudocodyk/buddylist/platform/GalleryPhotoLoader.kt").readText()
        assertTrue(loader.contains("MediaStore.Images.Media.EXTERNAL_CONTENT_URI"))
        assertTrue(loader.contains("DATE_ADDED} DESC"))
    }

    @Test
    fun gradleVersionBumpedTo211Code8() {
        val gradle = repoFile("build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 8"))
        assertTrue(gradle.contains("versionName = \"2.1.1\""))
    }

    @Test
    fun photoGridUsesFlexibleHeightInsteadOfHardcoded340() {
        val sheet = repoFile("src/main/java/com/sudocodyk/buddylist/ui/disney/PhotoPickerSheet.kt").readText()
        assertFalse(sheet.contains(".height(340.dp)"))
        assertTrue(sheet.contains("weight(1f, fill = false)"))
        assertTrue(sheet.contains("heightIn(min = 140.dp, max = 320.dp)"))
        assertTrue(sheet.contains("fitScreen = true"))
        val panels = repoFile("src/main/java/com/sudocodyk/buddylist/ui/disney/DisneyPanels.kt").readText()
        assertTrue(panels.contains("fillMaxHeight(0.88f)"))
        assertTrue(panels.contains("systemBarsPadding()"))
    }

    @Test
    fun browseFilesStagesUriInsteadOfSendingImmediately() {
        val appRoot = repoFile("src/main/java/com/sudocodyk/buddylist/ui/AppRoot.kt").readText()
        val callback = appRoot.substringAfter("val browseFiles = rememberLauncherForActivityResult")
            .substringBefore("val soundPicker")
        assertTrue(callback.contains("stagedBrowseUri = u.toString()"))
        assertFalse(callback.contains("vm.sendImage"))
        val sheet = repoFile("src/main/java/com/sudocodyk/buddylist/ui/disney/PhotoPickerSheet.kt").readText()
        assertTrue(sheet.contains("stagedBrowseUri"))
        assertTrue(sheet.contains("describeUri"))
        assertTrue(sheet.contains("selectionLabel"))
    }

    @Test
    fun partialAccessOffersSelectMoreAndBlockedPermissionOffersSettings() {
        val sheet = repoFile("src/main/java/com/sudocodyk/buddylist/ui/disney/PhotoPickerSheet.kt").readText()
        assertTrue(sheet.contains("Select more…"))
        assertTrue(sheet.contains("Open Settings"))
        val appRoot = repoFile("src/main/java/com/sudocodyk/buddylist/ui/AppRoot.kt").readText()
        assertTrue(appRoot.contains("RequestMultiplePermissions"))
        assertTrue(appRoot.contains("permissionsToRequest"))
        assertTrue(appRoot.contains("Settings.ACTION_APPLICATION_DETAILS_SETTINGS"))
        assertTrue(appRoot.contains("package"))
        assertTrue(PhotoPickerLogic.isPartialAccess(36, readMediaImages = false, visualUserSelected = true))
        assertFalse(PhotoPickerLogic.isPartialAccess(36, readMediaImages = true, visualUserSelected = true))
        assertFalse(PhotoPickerLogic.isPartialAccess(33, readMediaImages = false, visualUserSelected = true))
        assertTrue(PhotoPickerLogic.permissionsToRequest(36).contentEquals(arrayOf(
            PhotoPickerLogic.PERM_READ_MEDIA_IMAGES,
            PhotoPickerLogic.PERM_READ_MEDIA_VISUAL_USER_SELECTED,
        )))
        assertTrue(PhotoPickerLogic.isPermanentlyDenied(deniedThisSession = true, granted = false, shouldShowRationale = false))
        assertFalse(PhotoPickerLogic.isPermanentlyDenied(deniedThisSession = true, granted = false, shouldShowRationale = true))
        assertFalse(PhotoPickerLogic.isPermanentlyDenied(deniedThisSession = false, granted = false, shouldShowRationale = false))
    }

    @Test
    fun galleryQueryHidesPendingAndEmptyRows() {
        assertEquals("is_pending = 0 AND _size > 0", PhotoPickerLogic.gallerySelection(29))
        assertEquals("is_pending = 0 AND _size > 0", PhotoPickerLogic.gallerySelection(36))
        assertEquals("_size > 0", PhotoPickerLogic.gallerySelection(28))
        assertFalse(PhotoPickerLogic.gallerySelection(28).contains("is_pending"))
        assertTrue(PhotoPickerLogic.isReadableGalleryRow(sizeBytes = 1200, pending = false))
        assertFalse(PhotoPickerLogic.isReadableGalleryRow(sizeBytes = 0, pending = false))
        assertFalse(PhotoPickerLogic.isReadableGalleryRow(sizeBytes = 1200, pending = true))
        val loader = repoFile("src/main/java/com/sudocodyk/buddylist/platform/GalleryPhotoLoader.kt").readText()
        assertTrue(loader.contains("IS_PENDING"))
        assertTrue(loader.contains("QUERY_ARG_SQL_SELECTION"))
        assertTrue(loader.contains("gallerySelection"))
        assertTrue(loader.contains("MediaStore.Images.Media.SIZE"))
    }

    @Test
    fun sendPhotoIgnoresDoubleTaps() {
        val sheet = repoFile("src/main/java/com/sudocodyk/buddylist/ui/disney/PhotoPickerSheet.kt").readText()
        assertTrue(sheet.contains("var sending by remember { mutableStateOf(false) }"))
        assertTrue(sheet.contains("if (!sending && uri != null)"))
        assertTrue(sheet.contains("sending = true"))
    }
}
