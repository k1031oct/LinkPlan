package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import com.example.data.pdf.AndroidPdfGenerator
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

            val res = AndroidPdfGenerator.generatePdfFromPhotos(context, reordered, outFile)
            assertTrue(res.isSuccess)
            assertTrue(outFile.exists())
            assertTrue(outFile.length() > 0L)

            val pfd = ParcelFileDescriptor.open(outFile, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use {
                val renderer = PdfRenderer(it)
                renderer.use { r ->
                    assertEquals(3, r.pageCount)
                }
            }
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
            val res = AndroidPdfGenerator.generatePdfFromPhotos(context, pages, outFile)
            assertTrue(res.isFailure)
            assertFalse(outFile.exists())
            assertFalse(tmpFile.exists())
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
            val docRes = AndroidPdfGenerator.generatePdfFromNote("週間計画", NoteFormat.DOCUMENT, docHtml, docOut)
            assertTrue(docRes.isSuccess)
            assertTrue(docOut.exists() && docOut.length() > 0L)
            ParcelFileDescriptor.open(docOut, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r -> assertEquals(1, r.pageCount) }
            }

            val longMd = buildString {
                append("# 大容量設計メモサンプル\n\n")
                repeat(75) { idx ->
                    append("- セクション ${idx + 1}: サンプルの仕様説明テキストです。改ページ処理を確認します。\n")
                }
            }
            val mdRes = AndroidPdfGenerator.generatePdfFromNote("大容量設計メモ", NoteFormat.MARKDOWN, longMd, mdOut)
            assertTrue(mdRes.isSuccess)
            assertTrue(mdOut.exists() && mdOut.length() > 0L)
            ParcelFileDescriptor.open(mdOut, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r -> assertTrue("Expected >= 2 pages, got ${r.pageCount}", r.pageCount >= 2) }
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
