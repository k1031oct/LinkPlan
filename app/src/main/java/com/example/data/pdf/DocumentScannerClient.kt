package com.example.data.pdf

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

sealed interface ScanLaunchResult {
    data class LaunchScanner(val intentSender: IntentSender) : ScanLaunchResult
    data class Failure(val message: String) : ScanLaunchResult
}

sealed interface ScanOutcome {
    data class ScannedPdf(val pdfUri: Uri, val pageCount: Int) : ScanOutcome
    data object Cancelled : ScanOutcome
    data class Error(val message: String) : ScanOutcome
}

/**
 * Wrapper around official Google ML Kit Document Scanner (`play-services-mlkit-document-scanner`).
 * Provides multi-page capture, perspective dewarp, and contrast enhancement outputting PDF.
 */
object DocumentScannerClient {

    fun buildOptions(pageLimit: Int = 24): GmsDocumentScannerOptions =
        GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(pageLimit.coerceIn(1, 50))
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()

    suspend fun requestStartScanIntent(activity: Activity): ScanLaunchResult {
        return try {
            val scanner = GmsDocumentScanning.getClient(buildOptions())
            val intentSender = scanner.getStartScanIntent(activity).await()
            ScanLaunchResult.LaunchScanner(intentSender)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ScanLaunchResult.Failure(
                e.localizedMessage ?: "ドキュメントスキャナの起動に失敗しました。Google Play開発者サービスを確認してください。"
            )
        }
    }

    fun parseScanResult(resultCode: Int, data: Intent?): ScanOutcome {
        if (resultCode != Activity.RESULT_OK || data == null) {
            return ScanOutcome.Cancelled
        }
        return try {
            val result = GmsDocumentScanningResult.fromActivityResultIntent(data)
            val pdf = result?.pdf
            if (pdf == null) {
                ScanOutcome.Error("スキャン結果のPDFを取得できませんでした。")
            } else {
                ScanOutcome.ScannedPdf(
                    pdfUri = pdf.uri,
                    pageCount = pdf.pageCount.coerceAtLeast(1)
                )
            }
        } catch (e: Exception) {
            ScanOutcome.Error(e.localizedMessage ?: "スキャン結果の処理に失敗しました。")
        }
    }
}
