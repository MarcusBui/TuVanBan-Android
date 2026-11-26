package vn.tuvanban

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import java.util.zip.ZipFile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class Analysis(val method: String, val text: String, val fields: Parsed)

/**
 * Đọc nội dung file đính kèm rồi tách thông tin:
 * DOCX / TXT đọc thẳng; ảnh và PDF được OCR bằng ML Kit (chạy offline trên máy).
 */
object Extractor {
    suspend fun analyze(file: File, name: String, types: List<String>, issuers: List<String>): Analysis =
        withContext(Dispatchers.Default) {
            val ext = name.substringAfterLast('.', "").lowercase()
            val (text, method) = when (ext) {
                "docx" -> docxText(file) to "DOCX"
                "txt" -> file.readText() to "TXT"
                "pdf" -> ocrPdf(file) to "OCR PDF"
                "png", "jpg", "jpeg", "bmp", "webp", "gif" -> {
                    val bmp = decodeImage(file)
                    val t = try {
                        ocr(bmp)
                    } finally {
                        bmp.recycle()
                    }
                    t to "OCR ảnh"
                }
                else -> error("Định dạng này chưa hỗ trợ nhận diện (hỗ trợ: PDF, DOCX, TXT, ảnh PNG/JPG).")
            }
            val clean = Normalizer.normalize(text, Normalizer.Form.NFC)
            if (clean.count { it.isLetterOrDigit() } < 20) error("Không đọc được nội dung từ file (file trống hoặc ảnh quá mờ).")
            Analysis(method, clean, DocParser.parse(clean, types, issuers))
        }

    // ---------------------------------------------------------------- OCR

    private suspend fun ocr(bmp: Bitmap): String = suspendCancellableCoroutine { cont ->
        val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        rec.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { t ->
                val s = t.textBlocks.joinToString("\n") { b -> b.lines.joinToString("\n") { it.text } }
                rec.close()
                cont.resume(s)
            }
            .addOnFailureListener { e ->
                rec.close()
                cont.resumeWithException(e)
            }
    }

    private fun decodeImage(f: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3000) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(f.path, opts) ?: error("Không đọc được ảnh.")
    }

    /** OCR trang đầu (số, ngày, tiêu đề, cơ quan) và trang cuối (người ký). */
    private suspend fun ocrPdf(f: File): String {
        val bitmaps = mutableListOf<Bitmap>()
        val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(pfd)
        } catch (e: Exception) {
            pfd.close()
            error("Không mở được file PDF.")
        }
        try {
            val n = renderer.pageCount
            if (n == 0) error("PDF không có trang nào.")
            val idx = if (n > 1) listOf(0, n - 1) else listOf(0)
            for (i in idx) bitmaps.add(renderPage(renderer, i))
        } finally {
            renderer.close()
            pfd.close()
        }
        val sb = StringBuilder()
        try {
            for (b in bitmaps) sb.append(ocr(b)).append('\n')
        } finally {
            bitmaps.forEach { it.recycle() }
        }
        return sb.toString()
    }

    private fun renderPage(r: PdfRenderer, index: Int): Bitmap {
        val page = r.openPage(index)
        try {
            val w = 1800
            val h = (page.height * (w.toFloat() / page.width)).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            page.close()
        }
    }

    // ---------------------------------------------------------------- DOCX

    private fun docxText(f: File): String {
        val xml = ZipFile(f).use { z ->
            val e = z.getEntry("word/document.xml") ?: error("Không thấy nội dung trong file DOCX (file .doc cũ chưa hỗ trợ).")
            z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) }
        }
        val out = StringBuilder()
        var skip = false
        var i = 0
        while (i < xml.length) {
            val c = xml[i]
            if (c == '<') {
                val end = xml.indexOf('>', i)
                if (end < 0) break
                val tag = xml.substring(i + 1, end)
                i = end + 1
                val closing = tag.startsWith("/")
                val name = tag.trimStart('/').split(' ', '/', '\t', '\n', '\r').firstOrNull() ?: ""
                when {
                    name == "w:instrText" -> skip = !closing
                    name == "w:p" && closing -> out.append('\n')
                    name == "w:tab" && !closing -> out.append(' ')
                    (name == "w:br" || name == "w:cr") && !closing -> out.append('\n')
                }
            } else {
                if (!skip) out.append(c)
                i++
            }
        }
        return out.toString()
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
    }
}
