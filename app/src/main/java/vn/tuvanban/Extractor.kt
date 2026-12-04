package vn.tuvanban

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import java.util.zip.ZipFile
import kotlin.coroutines.cancellation.CancellationException

class Analysis(val method: String, val text: String, val fields: Parsed)

/**
 * Đọc nội dung file đính kèm rồi tách thông tin — pipeline OCR port từ
 * Law Viewer (PdfText.kt, OcrEngine.kt, TextClean.kt):
 *
 * - PDF: PdfBox trích text layer trước (đã làm sạch + kiểm tra layer rác);
 *   đủ chữ và không rác thì dùng luôn, không OCR. Chỉ OCR khi layer trống
 *   (file scan) hoặc rác (máy scan tự OCR sai rồi nhúng text sai vào PDF).
 * - OCR: engine chính Tesseract 5 + model tiếng Việt `vie` (chạy offline
 *   trên máy sau lần tải model đầu tiên); nếu Tesseract chưa sẵn sàng
 *   (lần đầu mất mạng nên chưa tải được model, hoặc máy không chạy được
 *   thư viện native) thì tự rớt về ML Kit qua Play Services làm dự phòng.
 * - DOCX / TXT đọc thẳng.
 *
 * Vì sao bản cũ (trước port này) hỏng hàng loạt: PR #5 tin text layer thô
 * vô điều kiện (chỉ cần ≥ 20 ký tự chữ/số) mà KHÔNG làm sạch và KHÔNG kiểm
 * tra layer rác — layer của file scan OCR sẵn thường toàn ký tự lạ ("c6n",
 * "t0", "{", "|"...), tin nó thì parse ra toàn trường trống/sai và không
 * bao giờ OCR lại. Bản này sửa cả hai (xem PdfText.kt + TextClean.kt).
 */
object Extractor {
    /** Ngưỡng chữ để coi là "có text": dưới ngưỡng này thì coi file là scan. */
    private const val MIN_LETTERS = 20

    /**
     * Kết quả bước text layer của lần phân tích PDF gần nhất (chỉ để chẩn
     * đoán): vd "Trích được 3183 ký tự chữ/số, dùng luôn không cần OCR" /
     * "Chỉ trích được 0 ký tự — file scan hoặc layer trống, cần OCR lại" /
     * "PdfBox không khởi tạo được, bỏ qua text layer". AppViewModel đọc
     * giá trị này khi analyze thất bại để ghi vào log lỗi gần nhất — probe
     * đối chiếu được đường thật có lấy được layer không (vd NQ 04/2025:
     * probe trích được layer mà form vẫn lỗi). Ghi đè mỗi lần analyze
     * chạy; app chỉ nhận diện 1 file tại 1 thời điểm nên không lo lẫn.
     * Rỗng khi không phải PDF hoặc chưa chạy bước layer.
     */
    @Volatile
    var lastLayerInfo: String = ""
        private set

    suspend fun analyze(context: Context, file: File, name: String, types: List<String>, issuers: List<String>): Analysis =
        withContext(Dispatchers.Default) {
            lastLayerInfo = ""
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
                        ocrWithFallback(context, "OCR ảnh") { it.ocrBitmap(pre) }
                    } finally {
                        pre.recycle()
                    }
                }
                else -> error("Định dạng này chưa hỗ trợ nhận diện (hỗ trợ: PDF, DOCX, TXT, ảnh PNG/JPG).")
            }
            val clean = Normalizer.normalize(text, Normalizer.Form.NFC)
            if (clean.count { it.isLetterOrDigit() } < MIN_LETTERS) error("Không đọc được nội dung từ file (file trống hoặc ảnh quá mờ).")
            Analysis(method, clean, DocParser.parse(clean, types, issuers))
        }

    // ---------------------------------------------------------------- OCR

    /**
     * OCR có fallback lúc chạy (runtime): thử engine chính Tesseract trước;
     * nếu prepare/OCR lỗi (chưa tải được model, thiếu .so...) thì rớt về
     * ML Kit qua Play Services (chỉ khi máy có Play Services); cả hai đều
     * lỗi thì ném [OcrEnginesFailedException] mang theo lý do riêng của
     * từng engine (đã dịch ra tiếng Việt) — AppViewModel ghi lại làm "lỗi
     * nhận diện gần nhất" để màn chẩn đoán hiện ra, thay vì chỉ thấy câu
     * chung chung. Message của exception vẫn là câu chung thân thiện như
     * cũ nên màn sửa văn bản không đổi gì (xem friendlyOcrError ở
     * EditScreen.kt).
     *
     * Khác Law Viewer: OcrEngines.load() của Law Viewer chỉ fallback lúc
     * khởi tạo engine — nhưng constructor Tesseract không ném lỗi bao giờ,
     * lỗi thật chỉ lộ ra lúc prepare() chạy nên Tủ văn bản fallback ở đây.
     */
    private suspend fun ocrWithFallback(
        context: Context,
        kind: String,
        run: suspend (OcrEngine) -> String,
    ): Pair<String, String> {
        var tessError: Throwable? = null
        val first = OcrEngines.load(context)
        try {
            first.prepare(context)
            return run(first) to methodName(kind, first)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (first is TesseractOcrEngine) tessError = e
            Log.e("Extractor", "Engine ${first.name} thất bại, rớt về ML Kit", e)
        }
        val mlkit = OcrEngines.mlKit(context)
        if (!mlkit.isAvailable) {
            val tessReason = tessError?.let { translateOcrReason(it) } ?: "không rõ nguyên nhân"
            Log.e("Extractor", "Không có engine OCR dự phòng (thiếu Play Services). Lỗi Tesseract: ${tessError?.message}")
            throw OcrEnginesFailedException(kind, tessReason, "không dùng được vì thiếu Play Services")
        }
        try {
            mlkit.prepare(context)
            return run(mlkit) to "$kind bằng ML Kit (dự phòng)"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val tessReason = tessError?.let { translateOcrReason(it) } ?: "không rõ nguyên nhân"
            val mlReason = translateOcrReason(e)
            // Chi tiết vẫn ghi Logcat đầy đủ để đối chiếu kỹ thuật.
            Log.e("Extractor", "Cả 2 engine OCR đều thất bại. Tesseract lỗi (${tessError?.javaClass?.simpleName}: ${tessError?.message}); ML Kit lỗi (${e.javaClass.simpleName}: ${e.message}).", e)
            throw OcrEnginesFailedException(kind, tessReason, mlReason)
        }
    }

    private fun methodName(kind: String, engine: OcrEngine): String =
        if (engine is TesseractOcrEngine) "$kind bằng Tesseract (tiếng Việt)" else "$kind bằng ML Kit (dự phòng)"

    // ---------------------------------------------------------------- PDF

    /**
     * Đọc trang đầu (số, ngày, tiêu đề, cơ quan) và trang cuối (người ký).
     * Ưu tiên text layer có sẵn trong PDF (văn bản đánh máy xuất PDF, hoặc
     * scan đã OCR sẵn): đọc thẳng chữ, vừa nhanh vừa không sai dấu như OCR
     * lại từ ảnh — NHƯNG chỉ tin layer khi đã làm sạch và không phải layer
     * rác. Chỉ OCR khi layer trống/rác — cùng nguyên tắc với Law Viewer
     * ("trích text trước, scan mới OCR").
     */
    private suspend fun ocrPdf(context: Context, f: File): Pair<String, String> {
        // Khởi tạo PdfBox có thể ném lỗi (vd thiếu tài nguyên khi
        // PDFBoxResourceLoader.init()) — phải bắt NGAY Ở ĐÂY: pageCount/
        // extractPages thì có bắt Throwable, nhưng constructor thì không,
        // lỗi init sẽ giết toàn bộ nhận diện mà không bao giờ rớt về OCR.
        val extractor = try {
            PdfBoxTextExtractor(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e("Extractor", "Không khởi tạo được PdfBox, bỏ qua text layer", e)
            lastLayerInfo = "PdfBox không khởi tạo được, bỏ qua text layer"
            null
        }
        var pageCount = 0
        if (extractor != null) {
            pageCount = extractor.pageCount(f)
            val idx = if (pageCount > 1) listOf(0, pageCount - 1) else listOf(0)
            when (val res = extractor.extractPages(f, idx)) {
                is PdfExtractResult.Text -> {
                    val text = res.fullText
                    if (res.letterCount >= MIN_LETTERS && !isGarbageTextLayer(text)) {
                        lastLayerInfo = "Trích được ${res.letterCount} ký tự chữ/số, dùng luôn không cần OCR"
                        return text to "Text layer trong PDF"
                    }
                    lastLayerInfo = if (res.letterCount < MIN_LETTERS) {
                        "Chỉ trích được ${res.letterCount} ký tự — file scan hoặc layer trống, cần OCR lại"
                    } else {
                        "Trích được ${res.letterCount} ký tự nhưng là layer rác (nhiều ký tự lạ), cần OCR lại"
                    }
                    Log.i("Extractor", "Bỏ text layer PDF (ít chữ hoặc layer rác), sẽ OCR lại")
                }
                is PdfExtractResult.Error -> {
                    lastLayerInfo = "Không trích được layer (${res.message}) — sẽ OCR lại"
                    Log.i("Extractor", "Không trích được text layer PDF, sẽ OCR lại: ${res.message}")
                }
            }
        }
        if (pageCount <= 0) pageCount = pdfPageCount(f)
        val idx = if (pageCount > 1) listOf(0, pageCount - 1) else listOf(0)
        var (text, method) = ocrWithFallback(context, "OCR PDF") { it.ocrPages(f, idx) }
        if (pageCount >= 3 && text.count { it.isLetterOrDigit() } < 40) {
            val (extraText, _) = ocrWithFallback(context, "OCR PDF") { it.ocrPages(f, listOf(1)) }
            text += "\n" + extraText
        }
        return text to method
    }

    /** Số trang PDF qua PdfRenderer — dùng khi PdfBox không khởi tạo được. */
    private fun pdfPageCount(f: File): Int {
        return try {
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        } catch (e: Exception) {
            0
        }
    }

    // ---------------------------------------------------------------- Ảnh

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
