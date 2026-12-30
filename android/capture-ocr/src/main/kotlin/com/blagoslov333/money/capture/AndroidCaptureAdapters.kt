package com.blagoslov333.money.capture

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import com.blagoslov333.money.parser.NraQrParser
import com.blagoslov333.money.parser.RawOcrRow
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Bundled 100% offline ZXing QR decoder (zero Play Services downloads).
 * Scans full frame + bottom 45% crop where Bulgarian NRA H-18 fiscal QR codes print.
 */
class ZxingQrDecoderAdapter : QrDecoderAdapter {
    private val hints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
    )

    override suspend fun decodeQr(imageBytes: ByteArray): String? = withContext(Dispatchers.Default) {
        val full = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size) ?: return@withContext null
        try {
            val bottomStart = (full.height * 0.50f).toInt().coerceIn(0, max(0, full.height - 1))
            val bottomCrop = Bitmap.createBitmap(full, 0, bottomStart, full.width, full.height - bottomStart)
            try {
                val candidates = listOf(bottomCrop, full)
                for (bmp in candidates) {
                    val decoded = decodeBitmap(bmp)
                    if (decoded != null && NraQrParser.parse(decoded) != null) {
                        return@withContext decoded
                    }
                }
                candidates.firstNotNullOfOrNull { decodeBitmap(it) }
            } finally {
                if (bottomCrop !== full) bottomCrop.recycle()
            }
        } finally {
            full.recycle()
        }
    }

    private fun decodeBitmap(bitmap: Bitmap): String? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val source = RGBLuminanceSource(w, h, pixels)
        val binary = BinaryBitmap(HybridBinarizer(source))
        return runCatching {
            val reader = MultiFormatReader().apply { setHints(hints) }
            reader.decodeWithState(binary).text?.trim()
        }.getOrNull()
    }
}

/**
 * Bundled 100% offline PDF text extractor using PDFBox-Android for Lidl Plus / Kaufland Card PDFs.
 */
class PdfBoxTextAdapter(private val context: Context) : PdfTextAdapter {
    @Volatile
    private var initialized = false

    override suspend fun extractLines(pdfBytes: ByteArray): List<String> = withContext(Dispatchers.IO) {
        if (!initialized) {
            PDFBoxResourceLoader.init(context.applicationContext)
            initialized = true
        }
        PDDocument.load(ByteArrayInputStream(pdfBytes)).use { doc ->
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            val text = stripper.getText(doc) ?: ""
            text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        }
    }
}

/**
 * Android ContentResolver URI reader adapter with safe memory cap (20 MB).
 */
class AndroidUriReaderAdapter(private val context: Context) : UriReaderAdapter {
    companion object {
        private const val MAX_BYTES = 20 * 1024 * 1024
    }

    override suspend fun readUri(uriString: String): ReadUriResult? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: guessMimeFromName(uriString)
        var fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "receipt"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0) {
                    val resolved = cursor.getString(nameIdx)
                    if (!resolved.isNullOrBlank()) fileName = resolved
                }
            }
        }
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val data = stream.readBytes()
            if (data.size > MAX_BYTES) return@withContext null
            data
        } ?: return@withContext null
        ReadUriResult(bytes = bytes, mimeType = mime, fileName = fileName)
    }

    private fun guessMimeFromName(uri: String): String = when (uri.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "json" -> "application/json"
        "html", "htm" -> "text/html"
        "csv" -> "text/csv"
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }
}

/**
 * On-device quantized PaddleOCR (PP-OCRv6 det + PP-OCRv5 eslav Cyrillic/Latin rec) via ONNX Runtime Android.
 * Uses bundled models in `assets/models/` with zero network access and $0.00 cost.
 */
class OnnxPaddleOcrAdapter(private val context: Context) : OcrEngineAdapter {
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val detSession: OrtSession by lazy { loadAssetModel("models/PP-OCRv6_det_small.onnx") }
    private val recSession: OrtSession by lazy { loadAssetModel("models/eslav_PP-OCRv5_rec_mobile.onnx") }
    private val dictionary: List<String> by lazy {
        val raw = context.assets.open("models/eslav_dict.txt").bufferedReader().use { it.readLines() }
        // Index 0 = CTC blank, then dictionary chars, trailing space token
        listOf("") + raw + listOf(" ")
    }

    private fun loadAssetModel(assetPath: String): OrtSession {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        return env.createSession(bytes, opts)
    }

    override suspend fun recognizeRows(imageBytes: ByteArray): List<RawOcrRow> = withContext(Dispatchers.Default) {
        val src = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
            ?: return@withContext emptyList()
        val cropped = ReceiptEdgeCropper.cropReceiptStrip(src)
        try {
            val boxes = detectTextBoxes(cropped)
            if (boxes.isEmpty()) return@withContext emptyList()
            val recognized = boxes.mapNotNull { box ->
                val crop = Bitmap.createBitmap(
                    cropped,
                    box.x0.coerceIn(0, cropped.width - 1),
                    box.y0.coerceIn(0, cropped.height - 1),
                    (box.x1 - box.x0).coerceIn(1, cropped.width - box.x0.coerceIn(0, cropped.width - 1)),
                    (box.y1 - box.y0).coerceIn(1, cropped.height - box.y0.coerceIn(0, cropped.height - 1)),
                )
                try {
                    val (txt, conf) = recognizeLineCrop(crop)
                    if (txt.isBlank()) null else DetectedWord(txt, conf, box.x0, box.y0, box.x1, box.y1)
                } finally {
                    crop.recycle()
                }
            }
            clusterWordsIntoRows(recognized)
        } finally {
            if (cropped !== src) cropped.recycle()
            src.recycle()
        }
    }

    private data class RectBox(val x0: Int, val y0: Int, val x1: Int, val y1: Int)
    private data class DetectedWord(val text: String, val confidence: Double, val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val cy: Float get() = (y0 + y1) / 2f
        val h: Int get() = max(1, y1 - y0)
    }

    private fun detectTextBoxes(bitmap: Bitmap): List<RectBox> {
        val maxSide = 960
        val scale = min(1f, maxSide.toFloat() / max(bitmap.width, bitmap.height).toFloat())
        val rw = max(32, ((bitmap.width * scale).toInt() / 32) * 32)
        val rh = max(32, ((bitmap.height * scale).toInt() / 32) * 32)
        val resized = Bitmap.createScaledBitmap(bitmap, rw, rh, true)
        try {
            val pixels = IntArray(rw * rh)
            resized.getPixels(pixels, 0, rw, 0, 0, rw, rh)
            val data = FloatArray(3 * rw * rh)
            val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
            val std = floatArrayOf(0.229f, 0.224f, 0.225f)
            val hw = rw * rh
            for (i in 0 until hw) {
                val p = pixels[i]
                data[i] = (((p shr 16) and 0xFF) / 255f - mean[0]) / std[0]
                data[hw + i] = (((p shr 8) and 0xFF) / 255f - mean[1]) / std[1]
                data[2 * hw + i] = ((p and 0xFF) / 255f - mean[2]) / std[2]
            }
            val inputName = detSession.inputNames.first()
            val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, rh.toLong(), rw.toLong()))
            tensor.use { t ->
                detSession.run(mapOf(inputName to t)).use { res ->
                    @Suppress("UNCHECKED_CAST")
                    val probMap = (res[0].value as Array<Array<Array<FloatArray>>>)[0][0]
                    return extractBoxesFromProbMap(probMap, rw, rh, bitmap.width, bitmap.height)
                }
            }
        } finally {
            if (resized !== bitmap) resized.recycle()
        }
    }

    private fun extractBoxesFromProbMap(
        prob: Array<FloatArray>,
        mapW: Int,
        mapH: Int,
        origW: Int,
        origH: Int,
    ): List<RectBox> {
        val visited = Array(mapH) { BooleanArray(mapW) }
        val boxes = mutableListOf<RectBox>()
        val sx = origW.toFloat() / mapW.toFloat()
        val sy = origH.toFloat() / mapH.toFloat()
        val qx = IntArray(mapW * mapH)
        val qy = IntArray(mapW * mapH)

        for (y in 0 until mapH) {
            for (x in 0 until mapW) {
                if (visited[y][x] || prob[y][x] < 0.30f) continue
                var head = 0
                var tail = 0
                qx[tail] = x
                qy[tail] = y
                tail++
                visited[y][x] = true
                var minX = x
                var maxX = x
                var minY = y
                var maxY = y
                while (head < tail) {
                    val cx = qx[head]
                    val cy = qy[head]
                    head++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy
                    val dirs = intArrayOf(-1, 0, 1, 0, 0, -1, 0, 1)
                    var d = 0
                    while (d < 8) {
                        val nx = cx + dirs[d]
                        val ny = cy + dirs[d + 1]
                        d += 2
                        if (nx in 0 until mapW && ny in 0 until mapH && !visited[ny][nx] && prob[ny][nx] >= 0.30f) {
                            visited[ny][nx] = true
                            qx[tail] = nx
                            qy[tail] = ny
                            tail++
                        }
                    }
                }
                if (tail >= 8 && (maxX - minX) >= 4 && (maxY - minY) >= 3) {
                    val padX = max(2, ((maxX - minX) * 0.05f).toInt())
                    val padY = max(2, ((maxY - minY) * 0.25f).toInt())
                    boxes.add(
                        RectBox(
                            x0 = ((minX - padX) * sx).toInt().coerceIn(0, origW - 1),
                            y0 = ((minY - padY) * sy).toInt().coerceIn(0, origH - 1),
                            x1 = ((maxX + padX) * sx).toInt().coerceIn(1, origW),
                            y1 = ((maxY + padY) * sy).toInt().coerceIn(1, origH),
                        )
                    )
                }
            }
        }
        return boxes
    }

    private fun recognizeLineCrop(crop: Bitmap): Pair<String, Double> {
        val targetH = 48
        val targetW = max(32, min(640, (crop.width * targetH / max(1, crop.height))))
        val resized = Bitmap.createScaledBitmap(crop, targetW, targetH, true)
        try {
            val pixels = IntArray(targetW * targetH)
            resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
            val data = FloatArray(3 * targetW * targetH)
            val hw = targetW * targetH
            for (i in 0 until hw) {
                val p = pixels[i]
                data[i] = (((p shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
                data[hw + i] = (((p shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
                data[2 * hw + i] = ((p and 0xFF) / 255f - 0.5f) / 0.5f
            }
            val inputName = recSession.inputNames.first()
            val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, targetH.toLong(), targetW.toLong()))
            tensor.use { t ->
                recSession.run(mapOf(inputName to t)).use { res ->
                    @Suppress("UNCHECKED_CAST")
                    val logits = (res[0].value as Array<Array<FloatArray>>)[0]
                    val sb = StringBuilder()
                    var prevIdx = 0
                    var confSum = 0.0
                    var count = 0
                    for (step in logits) {
                        var bestIdx = 0
                        var bestVal = step[0]
                        for (c in 1 until step.size) {
                            if (step[c] > bestVal) {
                                bestVal = step[c]
                                bestIdx = c
                            }
                        }
                        if (bestIdx != 0 && bestIdx != prevIdx && bestIdx < dictionary.size) {
                            sb.append(dictionary[bestIdx])
                            confSum += bestVal.toDouble().coerceIn(0.0, 1.0)
                            count++
                        }
                        prevIdx = bestIdx
                    }
                    val avgConf = if (count > 0) confSum / count else 0.0
                    return sb.toString().trim() to avgConf
                }
            }
        } finally {
            if (resized !== crop) resized.recycle()
        }
    }

    private fun clusterWordsIntoRows(words: List<DetectedWord>): List<RawOcrRow> {
        if (words.isEmpty()) return emptyList()
        val heights = words.map { it.h }.sorted()
        val yTol = max(8f, heights[heights.size / 2] * 0.48f)
        val sorted = words.sortedWith(compareBy<DetectedWord>({ it.cy }, { it.x0 }))
        val rows = mutableListOf<MutableList<DetectedWord>>()
        for (w in sorted) {
            val best = rows.minByOrNull { row -> kotlin.math.abs(row.map { it.cy }.average().toFloat() - w.cy) }
            if (best != null && kotlin.math.abs(best.map { it.cy }.average().toFloat() - w.cy) <= yTol) {
                best.add(w)
            } else {
                rows.add(mutableListOf(w))
            }
        }
        return rows
            .sortedBy { r -> r.map { it.cy }.average() }
            .map { r ->
                val ordered = r.sortedBy { it.x0 }
                RawOcrRow(
                    text = ordered.joinToString(" ") { it.text }.trim(),
                    confidence = ordered.map { it.confidence }.average(),
                )
            }
            .filter { it.text.isNotEmpty() }
    }
}

object ReceiptEdgeCropper {
    /**
     * Lightweight bright-paper receipt strip cropper (no OpenCV native binary bloat).
     */
    fun cropReceiptStrip(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return bitmap
        val step = max(4, min(w, h) / 120)
        var minX = w
        var maxX = 0
        var minY = h
        var maxY = 0
        var brightCount = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val p = bitmap.getPixel(x, y)
                val luma = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                if (luma >= 150) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    brightCount++
                }
                x += step
            }
            y += step
        }
        val cw = maxX - minX
        val ch = maxY - minY
        val ratio = (cw.toFloat() * ch.toFloat()) / (w.toFloat() * h.toFloat())
        if (brightCount < 40 || ratio < 0.16f || ratio > 0.88f || cw < w * 0.25f || ch < h * 0.45f) {
            return bitmap
        }
        val padX = (cw * 0.06f).toInt()
        val padY = (ch * 0.04f).toInt()
        val x0 = (minX - padX).coerceIn(0, w - 1)
        val y0 = (minY - padY).coerceIn(0, h - 1)
        val x1 = (maxX + padX).coerceIn(x0 + 1, w)
        val y1 = (maxY + padY).coerceIn(y0 + 1, h)
        return Bitmap.createBitmap(bitmap, x0, y0, x1 - x0, y1 - y0)
    }
}
