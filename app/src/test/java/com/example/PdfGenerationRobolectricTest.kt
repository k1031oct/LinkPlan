package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.pdf.AndroidPdfGenerator
import com.example.data.pdf.PdfDocumentSession
import com.example.data.pdf.PdfPageSession
import com.example.model.NoteFormat
import com.example.model.PdfCreationLogic
import com.example.model.PhotoPdfPageDraft
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.OutputStream

private data class RecordedBitmapDraw(
    val width: Int,
    val height: Int,
    val destWidthPt: Int,
    val destHeightPt: Int
)

private class RecordedPdfPage(
    val widthPt: Int,
    val heightPt: Int,
    val pageNumber: Int
) : PdfPageSession {
    var finished = false
    val bitmaps = mutableListOf<RecordedBitmapDraw>()
    val drawnTexts = mutableListOf<String>()

    override fun drawColor(color: Int) = Unit

    override fun drawBitmapFitted(bitmap: Bitmap, destRect: RectF, paint: Paint) {
        bitmaps += RecordedBitmapDraw(
            width = bitmap.width,
            height = bitmap.height,
            destWidthPt = destRect.width().toInt(),
            destHeightPt = destRect.height().toInt()
        )
    }

    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) = Unit
    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) = Unit

    override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
        drawnTexts += text
    }
}

private class RecordingPdfDocumentSession : PdfDocumentSession {
    val pages = mutableListOf<RecordedPdfPage>()
    var writtenBytes = 0
    var closed = false

    override fun startPage(widthPt: Int, heightPt: Int, pageNumber: Int): PdfPageSession {
        val page = RecordedPdfPage(widthPt, heightPt, pageNumber)
        pages += page
        return page
    }

    override fun finishPage(page: PdfPageSession) {
        (page as RecordedPdfPage).finished = true
    }

    override fun writeTo(out: OutputStream) {
        val payload = "%PDF-1.4\n% Recorded pages=${pages.size}\n%%EOF\n".toByteArray()
        out.write(payload)
        writtenBytes = payload.size
    }

    override fun close() {
        closed = true
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PdfGenerationRobolectricTest {

    private fun createTestPngFile(dir: File, name: String, width: Int, height: Int, color: Int): File {
        dir.mkdirs()
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        file.outputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }

    @Test
    fun generatePdfFromPhotos_preservesReorderedPagesAndCreatesMultiPagePdf() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_photos_pdf_${System.nanoTime()}")
        val f1 = createTestPngFile(tempDir, "page_1.png", 120, 160, Color.RED)
        val f2 = createTestPngFile(tempDir, "page_2.png", 180, 120, Color.GREEN)
        val f3 = createTestPngFile(tempDir, "page_3.png", 140, 200, Color.BLUE)
        val outFile = File(tempDir, "reordered_output.pdf")

        try {
            val initial = listOf(
                PhotoPdfPageDraft("p1", Uri.fromFile(f1).toString(), "page_1.png", f1.length()),
                PhotoPdfPageDraft("p2", Uri.fromFile(f2).toString(), "page_2.png", f2.length()),
                PhotoPdfPageDraft("p3", Uri.fromFile(f3).toString(), "page_3.png", f3.length())
            )
            val reordered = PdfCreationLogic.movePage(initial, 2, 0)
            assertEquals(listOf("p3", "p1", "p2"), reordered.map { it.pageId })

            val session = RecordingPdfDocumentSession()
            val res = AndroidPdfGenerator.generatePdfFromPhotos(context, reordered, outFile) { session }
            assertTrue("Expected success but got ${res.exceptionOrNull()}", res.isSuccess)
            assertTrue("Output PDF missing", outFile.exists())
            assertTrue("Output PDF empty", outFile.length() > 0L)
            assertTrue("Session not closed", session.closed)

            assertEquals(3, session.pages.size)
            assertTrue(session.pages.all { it.finished && it.widthPt == AndroidPdfGenerator.PAGE_WIDTH_PT && it.heightPt == AndroidPdfGenerator.PAGE_HEIGHT_PT })
            // Assert exact reordered page order [p3 (140x200), p1 (120x160), p2 (180x120)] and positive fitted bounds
            val recordedBitmaps = session.pages.map { it.bitmaps.single() }
            assertEquals(
                listOf(140 to 200, 120 to 160, 180 to 120),
                recordedBitmaps.map { it.width to it.height }
            )
            assertTrue(recordedBitmaps.all { it.destWidthPt > 0 && it.destHeightPt > 0 })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun generatePdfFromPhotos_cleansTempAndReturnsFailureOnMissingImage() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_fail_pdf_${System.nanoTime()}")
        val f1 = createTestPngFile(tempDir, "valid.png", 100, 100, Color.DKGRAY)
        val outFile = File(tempDir, "broken.pdf")
        val tmpFile = File(tempDir, "broken.pdf.tmp")

        try {
            val pages = listOf(
                PhotoPdfPageDraft("p1", Uri.fromFile(f1).toString(), "valid.png"),
                PhotoPdfPageDraft("p2", "file://${tempDir.absolutePath}/does_not_exist.png", "does_not_exist.png")
            )
            val session = RecordingPdfDocumentSession()
            val res = AndroidPdfGenerator.generatePdfFromPhotos(context, pages, outFile) { session }
            assertTrue(res.isFailure)
            assertFalse(outFile.exists())
            assertFalse(tmpFile.exists())
            assertTrue(session.closed)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun generatePdfFromNote_rendersDocumentAndLongMarkdownAcrossMultiplePages() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "test_memo_pdf_${System.nanoTime()}").apply { mkdirs() }
        val docOut = File(tempDir, "doc_export.pdf")
        val mdOut = File(tempDir, "md_export.pdf")

        try {
            val docHtml = """
                <h2>週間計画サンプル</h2>
                <p>確定版PDFの出力テスト本文です。</p>
                <ul data-lp-checklist="true"><li data-checked="true">☑ 完了済み項目</li><li data-checked="false">☐ 未完了項目</li></ul>
            """.trimIndent()
            val docSession = RecordingPdfDocumentSession()
            val docRes = AndroidPdfGenerator.generatePdfFromNote("週間計画", NoteFormat.DOCUMENT, docHtml, docOut) { docSession }
            assertTrue("Doc PDF failed: ${docRes.exceptionOrNull()}", docRes.isSuccess)
            assertTrue("Doc PDF missing or empty", docOut.exists() && docOut.length() > 0L)
            assertEquals(1, docSession.pages.size)
            assertTrue(docSession.pages.single().finished)
            val allDocText = docSession.pages.flatMap { it.drawnTexts }.joinToString("\n")
            assertTrue("Expected title in PDF text: $allDocText", allDocText.contains("週間計画"))
            assertTrue("Expected checked item in PDF text: $allDocText", allDocText.contains("[✓]"))

            val longMd = buildString {
                append("# 大容量設計メモサンプル\n\n")
                repeat(75) { idx ->
                    append("- セクション ${idx + 1}: サンプルの仕様説明テキストです。改ページ処理を確認します。\n")
                }
            }
            val mdSession = RecordingPdfDocumentSession()
            val mdRes = AndroidPdfGenerator.generatePdfFromNote("大容量設計メモ", NoteFormat.MARKDOWN, longMd, mdOut) { mdSession }
            assertTrue("Markdown PDF failed: ${mdRes.exceptionOrNull()}", mdRes.isSuccess)
            assertTrue("Markdown PDF missing or empty", mdOut.exists() && mdOut.length() > 0L)
            assertTrue("Expected >= 2 pages, got ${mdSession.pages.size}", mdSession.pages.size >= 2)
            assertTrue(mdSession.pages.all { it.finished && it.drawnTexts.isNotEmpty() })
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
