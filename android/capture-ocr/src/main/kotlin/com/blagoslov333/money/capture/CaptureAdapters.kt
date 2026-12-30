package com.blagoslov333.money.capture

import com.blagoslov333.money.data.IngestOutcome
import com.blagoslov333.money.parser.RawOcrRow

data class ReadUriResult(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
)

fun interface QrDecoderAdapter {
    suspend fun decodeQr(imageBytes: ByteArray): String?
}

fun interface OcrEngineAdapter {
    suspend fun recognizeRows(imageBytes: ByteArray): List<RawOcrRow>
}

fun interface PdfTextAdapter {
    suspend fun extractLines(pdfBytes: ByteArray): List<String>
}

fun interface UriReaderAdapter {
    suspend fun readUri(uriString: String): ReadUriResult?
}

sealed class CaptureProgress {
    data class QrLocked(
        val fiscalMemoryNo: String,
        val receiptNo: String,
        val dateIso: String,
        val totalCents: Long,
        val qrPayload: String,
    ) : CaptureProgress()

    data object BackgroundOcrRunning : CaptureProgress()

    data class Completed(val outcome: IngestOutcome) : CaptureProgress()

    data class ManualFallbackRequired(
        val imageUri: String,
        val reason: String,
    ) : CaptureProgress()
}
