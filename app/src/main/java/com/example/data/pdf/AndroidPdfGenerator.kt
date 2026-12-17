package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.text.StaticLayout
import android.text.TextPaint
import com.example.model.NoteFormat
import com.example.model.PdfCreationLogic
import com.example.model.PhotoPdfPageDraft
import com.example.model.PrintablePdfBlock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pure Android SDK PDF generator (`android.graphics.pdf.PdfDocument`, A4 595x842 pt)
 * requiring zero external/GPL PDF dependencies:
 * - Photos -> PDF preserving explicit page order, EXIF rotation, bounded downsampling,
 *   and atomic temp-file output (zero partial PDF left on failure).
 * - Document / Markdown -> PDF exporting finalized printable typography & checkboxes.
 */
object AndroidPdfGenerator {
    const val PAGE_WIDTH_PT = 595
    const val PAGE_HEIGHT_PT = 842
    private const val MARGIN_PT = 40f
    private const val MAX_DECODE_DIM_PX = 1600

    suspend fun generatePdfFromPhotos(
        context: Context,
        pages: List<PhotoPdfPageDraft>,
        outputFile: File
    ): Result<File> = generatePdfFromPhotos(context, pages, outputFile) { AndroidSdkPdfDocumentSession() }

    internal suspend fun generatePdfFromPhotos(
        context: Context,
        pages: List<PhotoPdfPageDraft>,
        outputFile: File,
        documentFactory: () -> PdfDocumentSession
    ): Result<File> = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("PDFに含める写真が選択されていません。"))
        }
        val appContext = context.applicationContext
        val parentDir = outputFile.parentFile ?: appContext.cacheDir
        parentDir.mkdirs()
        val tempFile = File(parentDir, "${outputFile.name}.tmp")
        val pdfSession = documentFactory()
        val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        try {
            pages.forEachIndexed { idx, draft ->
                val uri = Uri.parse(draft.uriString)
                val bitmap = decodeOrientedBitmap(appContext, uri)
                    ?: throw IllegalArgumentException("写真「${draft.displayName}」を読み込めませんでした。")
                try {
                    val page = pdfSession.startPage(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, idx + 1)
                    try {
                        page.drawColor(Color.WHITE)
                        val availW = PAGE_WIDTH_PT - MARGIN_PT * 2f
                        val availH = PAGE_HEIGHT_PT - MARGIN_PT * 2f
                        val scale = minOf(
                            availW / bitmap.width.coerceAtLeast(1).toFloat(),
                            availH / bitmap.height.coerceAtLeast(1).toFloat()
                        )
                        val drawnW = bitmap.width * scale
                        val drawnH = bitmap.height * scale
                        val left = (PAGE_WIDTH_PT - drawnW) / 2f
                        val top = (PAGE_HEIGHT_PT - drawnH) / 2f
                        val destRect = RectF(left, top, left + drawnW, top + drawnH)
                        page.drawBitmapFitted(bitmap, destRect, drawPaint)
                    } finally {
                        pdfSession.finishPage(page)
                    }
                } finally {
                    bitmap.recycle()
                }
            }

            tempFile.outputStream().use { out -> pdfSession.writeTo(out) }
            if (outputFile.exists()) outputFile.delete()
            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }
            Result.success(outputFile)
        } catch (e: CancellationException) {
            runCatching { tempFile.delete() }
            runCatching { if (outputFile.exists()) outputFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            Result.failure(e)
        } finally {
            runCatching { pdfSession.close() }
        }
    }

    suspend fun generatePdfFromNote(
        title: String,
        format: NoteFormat,
        loadedBody: String,
        outputFile: File
    ): Result<File> = generatePdfFromNote(title, format, loadedBody, outputFile) { AndroidSdkPdfDocumentSession() }

    internal suspend fun generatePdfFromNote(
        title: String,
        format: NoteFormat,
        loadedBody: String,
        outputFile: File,
        documentFactory: () -> PdfDocumentSession
    ): Result<File> = withContext(Dispatchers.IO) {
        val parentDir = outputFile.parentFile
        parentDir?.mkdirs()
        val tempFile = File(parentDir, "${outputFile.name}.tmp")
        val pdfSession = documentFactory()

        try {
            val blocks = PdfCreationLogic.extractPrintableBlocksFromNote(title, format, loadedBody)
            var pageNumber = 1
            var currentPage = pdfSession.startPage(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, pageNumber)
            currentPage.drawColor(Color.WHITE)
            var cursorY = MARGIN_PT
            val bottomLimit = PAGE_HEIGHT_PT - MARGIN_PT
            val contentWidth = (PAGE_WIDTH_PT - MARGIN_PT * 2f).toInt()

            fun ensureSpaceOrNextPage(requiredHeight: Float) {
                if (cursorY + requiredHeight <= bottomLimit) return
                pdfSession.finishPage(currentPage)
                pageNumber++
                currentPage = pdfSession.startPage(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, pageNumber)
                currentPage.drawColor(Color.WHITE)
                cursorY = MARGIN_PT
            }

            fun drawWrappedText(
                text: String,
                paint: TextPaint,
                leftX: Float,
                widthPx: Int,
                lineSpacingMult: Float = 1.3f,
                drawQuoteBar: Boolean = false,
                drawCodeBg: Boolean = false
            ) {
                val rawFontHeight = paint.descent() - paint.ascent()
                val effectiveFontHeight = if (rawFontHeight > 0.5f) rawFontHeight else paint.textSize.coerceAtLeast(10f) * 1.18f
                val lineHeight = effectiveFontHeight * lineSpacingMult
                val baselineOffset = if (-paint.ascent() > 0.5f) -paint.ascent() else paint.textSize.coerceAtLeast(10f)

                if (text.isEmpty()) {
                    ensureSpaceOrNextPage(lineHeight)
                    cursorY += lineHeight
                    return
                }
                val layout = StaticLayout.Builder
                    .obtain(text, 0, text.length, paint, widthPx.coerceAtLeast(64))
                    .build()
                val quoteBarPaint = Paint().apply { color = Color.DKGRAY; strokeWidth = 2.5f }
                val codeBgPaint = Paint().apply { color = Color.rgb(242, 244, 247) }

                for (i in 0 until layout.lineCount) {
                    ensureSpaceOrNextPage(lineHeight)
                    if (drawCodeBg) {
                        currentPage.drawRect(
                            leftX - 6f,
                            cursorY,
                            leftX + widthPx + 6f,
                            cursorY + lineHeight,
                            codeBgPaint
                        )
                    }
                    if (drawQuoteBar) {
                        currentPage.drawLine(
                            leftX - 10f,
                            cursorY + 2f,
                            leftX - 10f,
                            cursorY + lineHeight - 2f,
                            quoteBarPaint
                        )
                    }
                    val lineSlice = text.substring(layout.getLineStart(i), layout.getLineEnd(i))
                        .trimEnd('\n')
                    currentPage.drawText(lineSlice, leftX, cursorY + baselineOffset, paint)
                    cursorY += lineHeight
                }
            }

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 18f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 14f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(32, 34, 38)
                textSize = 11f
                typeface = Typeface.SANS_SERIF
            }
            val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(75, 80, 88)
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
            }
            val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 35, 42)
                textSize = 10f
                typeface = Typeface.MONOSPACE
            }

            for (block in blocks) {
                when (block) {
                    is PrintablePdfBlock.Title -> {
                        drawWrappedText(block.text, titlePaint, MARGIN_PT, contentWidth)
                        cursorY += 8f
                    }
                    is PrintablePdfBlock.Heading -> {
                        cursorY += 6f
                        drawWrappedText(block.text, headingPaint, MARGIN_PT, contentWidth)
                        cursorY += 4f
                    }
                    is PrintablePdfBlock.Paragraph -> {
                        drawWrappedText(block.text, bodyPaint, MARGIN_PT, contentWidth)
                        cursorY += 5f
                    }
                    is PrintablePdfBlock.Bullet -> {
                        drawWrappedText("・ ${block.text}", bodyPaint, MARGIN_PT + 10f, contentWidth - 10)
                        cursorY += 3f
                    }
                    is PrintablePdfBlock.Numbered -> {
                        drawWrappedText("${block.number}. ${block.text}", bodyPaint, MARGIN_PT + 10f, contentWidth - 10)
                        cursorY += 3f
                    }
                    is PrintablePdfBlock.Checklist -> {
                        val mark = if (block.checked) "[✓]" else "[ ]"
                        drawWrappedText("$mark ${block.text}", bodyPaint, MARGIN_PT + 10f, contentWidth - 10)
                        cursorY += 3f
                    }
                    is PrintablePdfBlock.Quote -> {
                        drawWrappedText(block.text, quotePaint, MARGIN_PT + 14f, contentWidth - 14, drawQuoteBar = true)
                        cursorY += 5f
                    }
                    is PrintablePdfBlock.CodeBlock -> {
                        drawWrappedText(block.code, codePaint, MARGIN_PT + 8f, contentWidth - 16, drawCodeBg = true)
                        cursorY += 5f
                    }
                }
            }

            pdfSession.finishPage(currentPage)
            tempFile.outputStream().use { out -> pdfSession.writeTo(out) }
            if (outputFile.exists()) outputFile.delete()
            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }
            Result.success(outputFile)
        } catch (e: CancellationException) {
            runCatching { tempFile.delete() }
            runCatching { if (outputFile.exists()) outputFile.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { tempFile.delete() }
            Result.failure(e)
        } finally {
            runCatching { pdfSession.close() }
        }
    }

    private fun openUriInputStream(context: Context, uri: Uri): java.io.InputStream? {
        if (uri.scheme == android.content.ContentResolver.SCHEME_FILE) {
            val path = uri.path ?: return null
            val file = java.io.File(path)
            if (file.exists() && file.isFile) {
                return file.inputStream()
            }
        }
        return context.contentResolver.openInputStream(uri)
    }

    private fun decodeOrientedBitmap(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriInputStream(context, uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DECODE_DIM_PX, MAX_DECODE_DIM_PX)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openUriInputStream(context, uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = runCatching {
            openUriInputStream(context, uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = orientationMatrix(orientation) ?: return decoded
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqW: Int, reqH: Int): Int {
        var inSampleSize = 1
        while ((height / inSampleSize) > reqH && (width / inSampleSize) > reqW) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun orientationMatrix(orientation: Int): Matrix? {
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
            else -> return null
        }
        return m
    }
}
