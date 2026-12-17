package com.example.data.gws

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.model.DriveDomainLogic
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LocalPickedFile(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long?,
    val uploadId: String = java.util.UUID.randomUUID().toString()
)

object DriveMediaCache {
    private const val PREVIEW_DIR_NAME = "drive_preview"
    private const val CAMERA_DIR_NAME = "camera_captures"
    private const val MAX_CACHE_FILES = 40

    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    fun createCameraCaptureFileAndUri(context: Context): Pair<File, Uri> {
        val dir = File(context.cacheDir, CAMERA_DIR_NAME).apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "IMG_${stamp}.jpg")
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        return file to uri
    }

    fun getPreviewCacheFile(context: Context, fileId: String, mimeType: String, fileName: String): File {
        val dir = File(context.cacheDir, PREVIEW_DIR_NAME).apply { mkdirs() }
        trimOldCacheFilesIfNeeded(dir)
        val safeId = fileId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(80)
        val ext = resolveExtension(mimeType, fileName)
        return File(dir, "${safeId}$ext")
    }

    fun getShareableUriForCacheFile(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, authority(context), file)

    fun inspectPickedUri(
        context: Context,
        uri: Uri,
        fallbackPrefix: String = "file"
    ): LocalPickedFile {
        val resolver = context.contentResolver
        var displayName: String? = null
        var sizeBytes: Long? = null

        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                            displayName = cursor.getString(nameIdx)
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
        }

        val detectedMime = resolver.getType(uri)
            ?.takeIf { it.isNotBlank() }
            ?: guessMimeFromFileName(displayName)
            ?: "application/octet-stream"

        val fallbackExt = resolveExtension(detectedMime, displayName.orEmpty())
        val safeName = DriveDomainLogic.sanitizeDisplayFileName(displayName, fallbackPrefix, fallbackExt)
        return LocalPickedFile(
            uri = uri,
            displayName = safeName,
            mimeType = detectedMime,
            sizeBytes = sizeBytes
        )
    }

    fun readBytesFromUri(context: Context, uri: Uri): ByteArray {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("選択したファイルを読み込めませんでした。")
        return stream.use { it.readBytes() }
    }

    private fun resolveExtension(mimeType: String, fileName: String): String {
        val lowerName = fileName.lowercase(Locale.US)
        val dot = lowerName.lastIndexOf('.')
        if (dot > 0 && dot < lowerName.length - 1) {
            val ext = lowerName.substring(dot)
            if (ext.length in 2..6 && ext.all { it == '.' || it.isLetterOrDigit() }) {
                return ext
            }
        }
        return when (mimeType.lowercase(Locale.US)) {
            "application/pdf" -> ".pdf"
            "image/jpeg", "image/jpg" -> ".jpg"
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/gif" -> ".gif"
            "image/heic" -> ".heic"
            "image/heif" -> ".heif"
            "text/markdown", "text/x-markdown" -> ".md"
            "text/plain" -> ".txt"
            else -> ".bin"
        }
    }

    private fun guessMimeFromFileName(name: String?): String? {
        val lower = name?.lowercase(Locale.US) ?: return null
        return when {
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".heic") -> "image/heic"
            lower.endsWith(".heif") -> "image/heif"
            lower.endsWith(".md") -> "text/markdown"
            lower.endsWith(".txt") -> "text/plain"
            else -> null
        }
    }

    private fun trimOldCacheFilesIfNeeded(dir: File) {
        val files = dir.listFiles() ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHE_FILES)
            .forEach { runCatching { it.delete() } }
    }
}
