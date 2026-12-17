package com.example.data.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import java.io.OutputStream

internal interface PdfPageSession {
    fun drawColor(color: Int)
    fun drawBitmapFitted(bitmap: Bitmap, destRect: RectF, paint: Paint)
    fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint)
    fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint)
    fun drawText(text: String, x: Float, y: Float, paint: Paint)
}

internal interface PdfDocumentSession : AutoCloseable {
    fun startPage(widthPt: Int, heightPt: Int, pageNumber: Int): PdfPageSession
    fun finishPage(page: PdfPageSession)
    fun writeTo(out: OutputStream)
}

internal class AndroidSdkPdfPageSession(
    val sdkPage: PdfDocument.Page
) : PdfPageSession {
    private val canvas: Canvas get() = sdkPage.canvas

    override fun drawColor(color: Int) {
        canvas.drawColor(color)
    }

    override fun drawBitmapFitted(bitmap: Bitmap, destRect: RectF, paint: Paint) {
        canvas.drawBitmap(bitmap, null, destRect, paint)
    }

    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        canvas.drawRect(left, top, right, bottom, paint)
    }

    override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
        canvas.drawLine(startX, startY, stopX, stopY, paint)
    }

    override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
        canvas.drawText(text, x, y, paint)
    }
}

internal class AndroidSdkPdfDocumentSession : PdfDocumentSession {
    private val pdfDocument = PdfDocument()

    override fun startPage(widthPt: Int, heightPt: Int, pageNumber: Int): PdfPageSession {
        val pageInfo = PdfDocument.PageInfo.Builder(widthPt, heightPt, pageNumber).create()
        return AndroidSdkPdfPageSession(pdfDocument.startPage(pageInfo))
    }

    override fun finishPage(page: PdfPageSession) {
        val sdkSession = page as? AndroidSdkPdfPageSession
            ?: throw IllegalArgumentException("Expected AndroidSdkPdfPageSession")
        pdfDocument.finishPage(sdkSession.sdkPage)
    }

    override fun writeTo(out: OutputStream) {
        pdfDocument.writeTo(out)
    }

    override fun close() {
        pdfDocument.close()
    }
}
