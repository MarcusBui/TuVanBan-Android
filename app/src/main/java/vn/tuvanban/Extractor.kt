package vn.tuvanban

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import java.util.zip.ZipFile
import kotlin.coroutines.resume
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resumeWithException

class Analysis(val method: String, val text: String, val fields: Parsed)

/**
 * Đọc nội dung file đính kèm rồi tách thông tin:
 * DOCX / TXT đọc thẳng; ảnh và PDF được OCR bằng Tesseract 5 + model tiếng Việt
 * `vie` (chạy offline trên máy sau lần tải model đầu tiên). Nếu Tesseract chưa
 * sẵn sàng (lần đầu mất mạng nên chưa tải được model, hoặc máy không chạy được
 * thư viện native) thì tự rớt về ML Kit Latin làm dự phòng.
 */
object Extractor {
    suspend fun analyze(context: Context, file: File, name: String, types: List<String>, issuers: List<String>): Analysis =
        withContext(Dispatchers.Default) {
            val ext = name.substringAfterLast('.', "").lowercase()
            val (text, method) = when (ext) {
                "docx" -> docxText(file) to "DOCX"
                "txt" -> file.readText() to "TXT"
                "pdf" -> ocrPdf(context, file)
                "png", "jpg", "jpeg", "bmp", "webp", "gif" -> {
                    val bmp = decodeImage(file)
                    val pre = preprocessForOcr(bmp)
                    if (pre !== bmp) bmp.recycle()
                    try {
                        ocrSmart(context, listOf(pre), "OCR ảnh")
                    } finally {
                        pre.recycle()
                    }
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

    /**
     * OCR bằng Tesseract `vie` trước; nếu chưa sẵn sàng (lần đầu chưa tải được
     * model do mất mạng, hoặc máy không chạy được native) thì rớt về ML Kit
     * Latin. Trả về cặp (text, method) để UI báo rõ engine nào đã đọc.
     */
    private suspend fun ocrSmart(context: Context, bitmaps: List<Bitmap>, kind: String): Pair<String, String> {
        val tesseractMethod = "$kind bằng Tesseract (tiếng Việt)"
        val mlkitMethod = "$kind bằng ML Kit (dự phòng)"
        var tessError: Throwable? = null
        try {
            TesseractOcr.prepare(context)
            val text = TesseractOcr.ocrBitmaps(context, bitmaps)
            return text to tesseractMethod
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Giữ lại lỗi Tesseract để báo rõ khi ML Kit cũng lỗi — trước đây
            // lỗi Tesseract bị nuốt lặng, màn hình chỉ hiện mỗi message khó
            // hiểu của ML Kit (vd "j3.S0"). Bắt Throwable (không chỉ
            // Exception) để lỗi native (vd thiếu .so) cũng được rớt về ML Kit.
            tessError = e
            Log.e("Extractor", "Tesseract thất bại, rớt về ML Kit", e)
        }
        try {
            val sb = StringBuilder()
            for (b in bitmaps) sb.append(ocr(b)).append('\n')
            return sb.toString() to mlkitMethod
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val tessMsg = tessError?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "không rõ"
            val mlMsg = "${e.javaClass.simpleName}: ${e.message}"
            // Mã lỗi thô của thư viện (vd "k3.R0" của ML Kit) chỉ ghi vào Logcat
            // — user không đọc được mã đó, màn hình chỉ hiện câu tiếng Việt
            // chung chung (xem thêm friendlyOcrError ở EditScreen.kt).
            Log.e("Extractor", "Cả 2 engine OCR đều thất bại. Tesseract lỗi ($tessMsg); ML Kit lỗi ($mlMsg).", e)
            error("Không nhận diện được file này. Hãy kiểm tra file còn mở được không, hoặc nhập thông tin bằng tay.")
        }
    }

    private fun decodeImage(f: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3000) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeFile(f.path, opts) ?: error("Không đọc được ảnh.")
        val rot = runCatching {
            when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (rot == 0f) return raw
        val m = Matrix().apply { postRotate(rot) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }

    /** Chuyển ảnh xám và tăng nhẹ độ tương phản giúp OCR nhận dấu tiếng Việt tốt hơn. */
    private fun preprocessForOcr(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.25f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    /** Đọc trang đầu (số, ngày, tiêu đề, cơ quan) và trang cuối (người ký).
     *  Ưu tiên text layer có sẵn trong PDF (văn bản đánh máy xuất PDF, hoặc
     *  scan đã OCR sẵn như ABBYY): đọc thẳng chữ, vừa nhanh vừa không sai
     *  dấu như OCR lại từ ảnh. Chỉ OCR khi layer trống/rác — cùng nguyên tắc
     *  với Law Viewer ("trích text trước, scan mới OCR"). */
    private suspend fun ocrPdf(context: Context, f: File): Pair<String, String> {
        pdfLayerText(context, f)?.let { layer ->
            if (layer.count { it.isLetterOrDigit() } >= 20) return layer to "Text layer trong PDF"
        }
        val pages = mutableListOf<Bitmap>()
        var extraPage: Bitmap? = null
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
            for (i in idx) pages.add(preprocessForOcr(renderPage(renderer, i)))
            if (n >= 3) extraPage = preprocessForOcr(renderPage(renderer, 1))
        } finally {
            renderer.close()
            pfd.close()
        }
        try {
            var (text, method) = ocrSmart(context, pages, "OCR PDF")
            if (extraPage != null && text.count { it.isLetterOrDigit() } < 40) {
                val (extraText, _) = ocrSmart(context, listOf(extraPage), "OCR PDF")
                text += "\n" + extraText
            }
            return text to method
        } finally {
            pages.forEach { it.recycle() }
            extraPage?.recycle()
        }
    }

    /** Trích text layer của trang đầu + trang cuối (2 trang parse cần) bằng
     *  PdfBox-Android — cùng thư viện và cách dùng với Law Viewer (PdfText.kt):
     *  PDFBoxResourceLoader.init() 1 lần, PDDocument.load, PDFTextStripper
     *  sortByPosition. Trả null khi file không mở được / không trích được
     *  (caller rớt về OCR như cũ). */
    private fun pdfLayerText(context: Context, f: File): String? {
        return try {
            ensurePdfBox(context)
            PDDocument.load(f).use { doc ->
                val n = doc.numberOfPages
                if (n == 0) return null
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                    lineSeparator = "\n"
                }
                val sb = StringBuilder()
                val idx = if (n > 1) listOf(0, n - 1) else listOf(0)
                for (i in idx) {
                    stripper.startPage = i + 1
                    stripper.endPage = i + 1
                    sb.append(stripper.getText(doc)).append('\n')
                }
                sb.toString()
            }
        } catch (e: Exception) {
            Log.e("Extractor", "Không trích được text layer PDF, sẽ OCR lại", e)
            null
        }
    }

    @Volatile
    private var pdfBoxReady = false

    /** PdfBox-Android bắt buộc init 1 lần trước khi dùng (xem Law Viewer). */
    private fun ensurePdfBox(context: Context) {
        if (!pdfBoxReady) {
            PDFBoxResourceLoader.init(context.applicationContext)
            pdfBoxReady = true
        }
    }

    private fun renderPage(r: PdfRenderer, index: Int): Bitmap {
        val page = r.openPage(index)
        try {
            // Rộng 2480px ≈ 300 DPI cho trang A4 dọc — Tesseract đọc chính xác hơn
            // hẳn so với 2000px (kinh nghiệm từ Law Viewer).
            val w = 2480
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

