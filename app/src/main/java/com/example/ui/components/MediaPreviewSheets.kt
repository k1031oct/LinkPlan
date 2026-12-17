package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.DriveDomainLogic
import com.example.model.NoteFormat
import com.example.viewmodel.MediaPreviewUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-screen in-app preview dialog for Images (pinch/button zoom + pan) and PDFs
 * (Android SDK PdfRenderer page navigation + zoom + external PDF viewer & Google Drive handoff).
 */
@Composable
fun MediaPreviewDialog(
    state: MediaPreviewUiState,
    onRetryDownload: () -> Unit,
    onOpenInDrive: (String) -> Unit,
    onOpenInExternalPdfViewer: (File) -> Unit,
    onDismiss: () -> Unit
) {
    val item = state.item
    val sizeLabel = DriveDomainLogic.formatFileSize(item.fileSizeBytes)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("media_preview_dialog"),
            shape = RectangleShape,
            color = Color(0xFF0E1014)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF171A21))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("media_preview_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "閉じる",
                            tint = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NoteFormatBadge(format = item.format)
                            if (sizeLabel != null) {
                                Text(
                                    text = sizeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }
                }

                // Main content area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        state.isLoading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = Color.White)
                                Text(
                                    text = "Googleドライブから読み込み中…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.85f)
                                )
                            }
                        }
                        state.errorMessage != null -> {
                            MediaFallbackPanel(
                                isPdf = item.format == NoteFormat.PDF,
                                message = state.errorMessage,
                                canRetry = !state.isBrokenOrMissing,
                                webViewLink = item.webViewLink,
                                onRetry = onRetryDownload,
                                onOpenInDrive = onOpenInDrive
                            )
                        }
                        item.format == NoteFormat.FILE || state.cachedFile == null -> {
                            MediaFallbackPanel(
                                isPdf = false,
                                message = "このファイル形式（${item.mimeType}）はGoogleドライブアプリまたはブラウザで開けます。",
                                canRetry = false,
                                webViewLink = item.webViewLink,
                                onRetry = onRetryDownload,
                                onOpenInDrive = onOpenInDrive
                            )
                        }
                        item.format == NoteFormat.IMAGE -> {
                            ZoomableImageViewer(
                                file = state.cachedFile,
                                contentDescription = item.title,
                                webViewLink = item.webViewLink,
                                onOpenInDrive = onOpenInDrive
                            )
                        }
                        item.format == NoteFormat.PDF -> {
                            PdfDocumentViewer(
                                file = state.cachedFile,
                                webViewLink = item.webViewLink,
                                onOpenExternal = { onOpenInExternalPdfViewer(state.cachedFile) },
                                onOpenInDrive = onOpenInDrive
                            )
                        }
                        else -> {
                            MediaFallbackPanel(
                                isPdf = false,
                                message = "この形式はアプリ内プレビューに対応していません。",
                                canRetry = false,
                                webViewLink = item.webViewLink,
                                onRetry = onRetryDownload,
                                onOpenInDrive = onOpenInDrive
                            )
                        }
                    }
                }

                // Bottom action bar (Open in Drive / External PDF Viewer)
                val showDriveBtn = !item.webViewLink.isNullOrBlank()
                val showExternalPdfBtn = item.format == NoteFormat.PDF && state.cachedFile != null
                if (showDriveBtn || showExternalPdfBtn) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF171A21))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showExternalPdfBtn && state.cachedFile != null) {
                            Button(
                                onClick = { onOpenInExternalPdfViewer(state.cachedFile) },
                                shape = RectangleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF282D38),
                                    contentColor = Color.White
                                ),
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("pdf_open_external_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PictureAsPdf,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "外部PDFアプリ",
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (showDriveBtn && !item.webViewLink.isNullOrBlank()) {
                            Button(
                                onClick = { onOpenInDrive(item.webViewLink) },
                                shape = RectangleShape,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("media_open_drive_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Googleドライブで開く",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImageViewer(
    file: File,
    contentDescription: String,
    webViewLink: String?,
    onOpenInDrive: (String) -> Unit
) {
    var bitmap by remember(file.absolutePath, file.lastModified()) { mutableStateOf<Bitmap?>(null) }
    var decodeFinished by remember(file.absolutePath, file.lastModified()) { mutableStateOf(false) }
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(file.absolutePath, file.lastModified()) {
        decodeFinished = false
        bitmap = withContext(Dispatchers.IO) {
            decodeSampledBitmap(file, maxDimension = 2048)
        }
        decodeFinished = true
    }

    if (!decodeFinished) {
        CircularProgressIndicator(color = Color.White)
        return
    }

    val decoded = bitmap
    if (decoded == null) {
        MediaFallbackPanel(
            isPdf = false,
            message = "この画像形式はこの端末で表示できません。Googleドライブから開いて確認してください。",
            canRetry = false,
            webViewLink = webViewLink,
            onRetry = {},
            onOpenInDrive = onOpenInDrive
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.1f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = nextScale
                        offset = if (nextScale > 1.01f) {
                            offset + pan
                        } else {
                            Offset.Zero
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = decoded.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        }

        // Sharp zoom control bar
        ZoomControlBar(
            scale = scale,
            onZoomOut = {
                val next = (scale - 0.5f).coerceAtLeast(1f)
                scale = next
                if (next <= 1.01f) offset = Offset.Zero
            },
            onReset = {
                scale = 1f
                offset = Offset.Zero
            },
            onZoomIn = { scale = (scale + 0.5f).coerceAtMost(5f) },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
        )
    }
}

@Composable
private fun PdfDocumentViewer(
    file: File,
    webViewLink: String?,
    onOpenExternal: () -> Unit,
    onOpenInDrive: (String) -> Unit
) {
    var rendererHolder by remember(file.absolutePath, file.lastModified()) {
        mutableStateOf<Pair<ParcelFileDescriptor, PdfRenderer>?>(null)
    }
    var openError by remember(file.absolutePath, file.lastModified()) { mutableStateOf<String?>(null) }
    var pageCount by remember(file.absolutePath, file.lastModified()) { mutableIntStateOf(0) }
    var currentPageIndex by remember(file.absolutePath, file.lastModified()) { mutableIntStateOf(0) }
    var renderedBitmap by remember(file.absolutePath, file.lastModified()) { mutableStateOf<Bitmap?>(null) }
    var isRenderingPage by remember { mutableStateOf(true) }
    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }

    DisposableEffect(file.absolutePath, file.lastModified()) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            rendererHolder = pfd to renderer
            pageCount = renderer.pageCount
            currentPageIndex = 0
            openError = if (renderer.pageCount <= 0) "このPDFには表示できるページがありません。" else null
        } catch (e: SecurityException) {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            openError = "パスワード保護されたPDFはアプリ内で開けません。外部PDFアプリまたはGoogleドライブで開いてください。"
        } catch (e: Exception) {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            openError = "PDFを読み込めませんでした。外部PDFアプリまたはGoogleドライブでお試しください。"
        }
        onDispose {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            rendererHolder = null
        }
    }

    LaunchedEffect(rendererHolder, currentPageIndex) {
        val activeRenderer = rendererHolder?.second ?: return@LaunchedEffect
        if (pageCount <= 0 || currentPageIndex !in 0 until pageCount) return@LaunchedEffect
        isRenderingPage = true
        scale = 1f
        offset = Offset.Zero
        renderedBitmap = withContext(Dispatchers.IO) {
            runCatching {
                activeRenderer.openPage(currentPageIndex).use { page ->
                    val maxWidth = 1440
                    val ratio = if (page.width > 0) (maxWidth.toFloat() / page.width).coerceIn(1f, 2.5f) else 1.5f
                    val targetW = (page.width * ratio).toInt().coerceIn(300, 1800)
                    val targetH = (page.height * ratio).toInt().coerceIn(300, 2600)
                    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.getOrNull()
        }
        isRenderingPage = false
    }

    if (openError != null) {
        MediaFallbackPanel(
            isPdf = true,
            message = openError!!,
            canRetry = false,
            webViewLink = webViewLink,
            onRetry = onOpenExternal,
            onOpenInDrive = onOpenInDrive
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        val pageBmp = renderedBitmap
        if (isRenderingPage && pageBmp == null) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else if (pageBmp != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(currentPageIndex) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.2f
                                }
                            }
                        )
                    }
                    .pointerInput(currentPageIndex) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            offset = if (nextScale > 1.01f) offset + pan else Offset.Zero
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = pageBmp.asImageBitmap(),
                    contentDescription = "PDF ${currentPageIndex + 1}ページ目",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            }
        }

        // Bottom overlay: Page navigation + Zoom controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ZoomControlBar(
                scale = scale,
                onZoomOut = {
                    val next = (scale - 0.5f).coerceAtLeast(1f)
                    scale = next
                    if (next <= 1.01f) offset = Offset.Zero
                },
                onReset = {
                    scale = 1f
                    offset = Offset.Zero
                },
                onZoomIn = { scale = (scale + 0.5f).coerceAtMost(4f) }
            )

            if (pageCount > 1) {
                Row(
                    modifier = Modifier
                        .background(Color(0xDD171A21))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = { if (currentPageIndex > 0) currentPageIndex-- },
                        enabled = currentPageIndex > 0,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pdf_prev_page_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "前のページ",
                            tint = if (currentPageIndex > 0) Color.White else Color.White.copy(alpha = 0.35f)
                        )
                    }
                    Text(
                        text = "${currentPageIndex + 1} / $pageCount",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = { if (currentPageIndex < pageCount - 1) currentPageIndex++ },
                        enabled = currentPageIndex < pageCount - 1,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pdf_next_page_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "次のページ",
                            tint = if (currentPageIndex < pageCount - 1) Color.White else Color.White.copy(alpha = 0.35f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomControlBar(
    scale: Float,
    onZoomOut: () -> Unit,
    onReset: () -> Unit,
    onZoomIn: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(Color(0xDD171A21))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onZoomOut, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.ZoomOut, contentDescription = "縮小", tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Text(
            text = "${(scale * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .pointerInput(Unit) { detectTapGestures(onTap = { onReset() }) }
        )
        IconButton(onClick = onZoomIn, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Filled.ZoomIn, contentDescription = "拡大", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun MediaFallbackPanel(
    isPdf: Boolean,
    message: String,
    canRetry: Boolean,
    webViewLink: String?,
    onRetry: () -> Unit,
    onOpenInDrive: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = if (isPdf) Icons.Filled.PictureAsPdf else Icons.Filled.BrokenImage,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.size(56.dp)
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.9f),
            textAlign = TextAlign.Center
        )
        if (canRetry) {
            Button(
                onClick = onRetry,
                shape = RectangleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("再読み込み")
            }
        } else if (!webViewLink.isNullOrBlank()) {
            Button(
                onClick = { onOpenInDrive(webViewLink) },
                shape = RectangleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Googleドライブで開く")
            }
        }
    }
}

private fun decodeSampledBitmap(file: File, maxDimension: Int): Bitmap? {
    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            return BitmapFactory.decodeFile(file.absolutePath)
        }
        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxDimension || boundsOpts.outHeight / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }.getOrNull()
}
