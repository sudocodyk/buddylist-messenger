package com.sudocodyk.buddylist.ui.disney

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Scale
import com.sudocodyk.buddylist.domain.GalleryPhoto
import com.sudocodyk.buddylist.domain.PhotoPickerLogic
import com.sudocodyk.buddylist.platform.GalleryPhotoLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class StagedBrowsePhoto(
    val uri: String,
    val name: String,
    val sizeBytes: Long,
)

/**
 * In-app 3-column photo grid. Replaces Android's system "Photos & videos" picker,
 * which crashes on the Titan 2 Elite. Thumbnails are decoded at 320×320 so 50 MP
 * Sidekick Camera shots stay smooth and never load full-size bitmaps into the grid.
 *
 * The sheet is capped to the visible screen (DzSheet fitScreen) and the grid uses
 * weight so the title bar and Send Photo button stay on the Titan 2 Elite's 4.03" display.
 * A photo chosen with Browse Files… is staged here and sent only after Send Photo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoPickerSheet(
    imageLoader: ImageLoader,
    permissionGranted: Boolean,
    partialAccess: Boolean,
    permissionBlocked: Boolean,
    reloadToken: Int,
    stagedBrowseUri: Uri?,
    onAllowPhotos: () -> Unit,
    onSelectMore: () -> Unit,
    onOpenSettings: () -> Unit,
    onBrowseFiles: () -> Unit,
    onSend: (Uri) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(permissionGranted) }
    var photos by remember { mutableStateOf<List<GalleryPhoto>>(emptyList()) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var staged by remember { mutableStateOf<StagedBrowsePhoto?>(null) }
    var sending by remember { mutableStateOf(false) }

    LaunchedEffect(permissionGranted, reloadToken) {
        if (!permissionGranted) {
            loading = false
            photos = emptyList()
            selectedId = null
            return@LaunchedEffect
        }
        loading = true
        loadError = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching { GalleryPhotoLoader.loadRecent(context) }
        }
        photos = loaded.getOrElse {
            loadError = "Couldn't load photos. Use Browse Files… instead."
            emptyList()
        }
        if (selectedId != null && photos.none { it.id == selectedId }) selectedId = null
        loading = false
    }

    LaunchedEffect(stagedBrowseUri) {
        val uri = stagedBrowseUri ?: return@LaunchedEffect
        val meta = withContext(Dispatchers.IO) {
            runCatching { GalleryPhotoLoader.describeUri(context, uri) }.getOrDefault("Photo" to 0L)
        }
        staged = StagedBrowsePhoto(uri = uri.toString(), name = meta.first, sizeBytes = meta.second)
        selectedId = null
    }

    val selected = photos.firstOrNull { it.id == selectedId }
    val previewUri = staged?.uri ?: selected?.uri
    val previewName = staged?.name ?: selected?.name
    val previewSize = staged?.sizeBytes ?: selected?.sizeBytes ?: 0L
    val canSend = previewUri != null && !sending

    DzSheet("Send Photo", onClose, fitScreen = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = if (permissionGranted) "Recent photos" else "Choose a photo",
                    style = Dz.bodyBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (permissionGranted && partialAccess) {
                        DzButton("Select more…", onSelectMore)
                    }
                    DzButton("Browse Files…", onBrowseFiles)
                }
            }

            when {
                !permissionGranted -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 120.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Dz.SurfaceAlt)
                            .border(1.dp, Dz.Hairline, RoundedCornerShape(10.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(18.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BasicText(
                            if (permissionBlocked) {
                                "Photo access is turned off. Open Settings to allow photos, or browse files without gallery access."
                            } else {
                                "Allow Photos to see your recent pictures here, or browse files without gallery access."
                            },
                            style = Dz.body,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(14.dp))
                        if (permissionBlocked) {
                            DzButton("Open Settings", onOpenSettings, primary = true)
                        } else {
                            DzButton("Allow Photos", onAllowPhotos, primary = true)
                        }
                        Spacer(Modifier.height(8.dp))
                        DzButton("Browse Files…", onBrowseFiles)
                    }
                }
                loading -> {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(PhotoPickerLogic.loadingMessage(), style = Dz.body)
                    }
                }
                loadError != null || PhotoPickerLogic.isEmpty(photos) -> {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 120.dp)
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            loadError ?: PhotoPickerLogic.emptyMessage(),
                            style = Dz.body.copy(textAlign = TextAlign.Center),
                        )
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(PhotoPickerLogic.COLUMNS),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 140.dp, max = 320.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(2.dp),
                    ) {
                        items(photos, key = { it.id }) { photo ->
                            PhotoThumb(
                                photo = photo,
                                selected = staged == null && photo.id == selectedId,
                                imageLoader = imageLoader,
                                onClick = {
                                    staged = null
                                    selectedId = if (selectedId == photo.id) null else photo.id
                                },
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Dz.SurfaceAlt)
                    .border(1.dp, Dz.Hairline, RoundedCornerShape(10.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (previewUri != null && previewName != null) {
                    AsyncImage(
                        model = thumbRequest(context, previewUri),
                        contentDescription = previewName,
                        imageLoader = imageLoader,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Dz.Hairline),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicText(
                        text = PhotoPickerLogic.selectionLabel(previewName, previewSize),
                        style = Dz.small.copy(color = Dz.Ink),
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    BasicText(
                        text = "Tap a photo, then Send Photo",
                        style = Dz.small,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                DzButton(
                    "Send Photo",
                    onClick = {
                        val uri = previewUri
                        if (!sending && uri != null) {
                            sending = true
                            onSend(Uri.parse(uri))
                        }
                    },
                    primary = true,
                    enabled = canSend,
                )
            }
        }
    }
}

@Composable
private fun PhotoThumb(
    photo: GalleryPhoto,
    selected: Boolean,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(Dz.SurfaceAlt)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) Dz.Gold else Dz.Hairline,
                shape = shape,
            )
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = thumbRequest(context, photo.uri),
            contentDescription = photo.name,
            imageLoader = imageLoader,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Dz.IMessageBlue)
                    .border(1.5.dp, Dz.Gold, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("✓", style = Dz.small.copy(color = Color.White, fontWeight = FontWeight.Bold))
            }
        }
    }
}

private fun thumbRequest(context: android.content.Context, uri: String): ImageRequest =
    ImageRequest.Builder(context)
        .data(Uri.parse(uri))
        .size(PhotoPickerLogic.THUMB_PX, PhotoPickerLogic.THUMB_PX)
        .scale(Scale.FILL)
        .crossfade(false)
        .build()
