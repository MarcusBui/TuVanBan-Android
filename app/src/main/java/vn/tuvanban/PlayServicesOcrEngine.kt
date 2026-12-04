package vn.tuvanban

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR bằng ML Kit bản "unbundled" qua Google Play Services
 * (`com.google.android.gms:play-services-mlkit-text-recognition`) — port từ
 * Law Viewer (PlayServicesOcrEngine.kt).
 *
 * Lịch sử (Law Viewer): bản đầu dùng ML Kit "bundled" trong dynamic feature
 * :feature_ocr (SplitInstall + Play Core) — gây crash lúc mở app khi cài APK
 * lẻ (không qua Play), đã tắt. Bản này thay thế: engine nằm ngay trong
 * module :app, KHÔNG còn dynamic feature, KHÔNG còn Play Core.
 * Artifact chỉ ~52 KB (thin client, không .so, không kèm model) nên APK vẫn nhẹ;
 * model OCR (~20 MB) do Play Services tải về lần đầu khi OCR (cần mạng lần đó),
 * các lần sau chạy offline trên máy.
 *
 * Đây là engine DỰ PHÒNG — chỉ dùng khi Tesseract chưa sẵn sàng (vd không
 * tải được vie.traineddata). ML Kit Latin KHÔNG có model tiếng Việt nên đọc
 * sai dấu là giới hạn cố hữu, nhưng vẫn hơn là không đọc được gì.
 *
 * Khác bản Tủ văn bản cũ: bản cũ dùng ML Kit bundled
 * (`com.google.mlkit:text-recognition`) và thử OCR mà KHÔNG kiểm tra Play
 * Services có sẵn không — lỗi của nó lọt ra UI dưới dạng mã thô khó hiểu
 * ("k3.R0", "j3.S0"). Bản unbundled này được chọn chỉ khi
 * [OcrEngines.mlKit] kiểm tra Play Services sẵn sàng, và lỗi tải model
 * được dịch ra tiếng Việt (xem [friendlyError]).
 *
 * Khác Law Viewer: thêm [ocrBitmap] để OCR ảnh đính kèm (PNG/JPG...) — Law
 * Viewer chỉ OCR trang PDF nên không có hàm này.
 */
class PlayServicesOcrEngine : OcrEngine {
    override val isAvailable: Boolean = true
    override val name: String = "ML Kit OCR (Play Services)"

    override suspend fun ocrPage(file: File, pageIndex: Int): String {
        // Mở file có thể lỗi (file bị xóa giữa chừng, file hỏng...) —
        // báo lỗi riêng rõ ràng, không để rơi vào message chung.
        val pfd = try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error("Không mở được file PDF để OCR (file có thể đã bị xóa hoặc hỏng).")
        }
        val renderer = try {
            PdfRenderer(pfd)
        } catch (e: Exception) {
            pfd.close()
            error("Không mở được file PDF.")
        }
        try {
            val count = renderer.pageCount
            if (count == 0) error("PDF không có trang nào.")
            val idx = pageIndex.coerceIn(0, count - 1)
            val bmp = renderPage(renderer, idx)
            val pre = preprocessForOcr(bmp)
            try {
                return ocr(pre)
            } finally {
                if (pre !== bmp) bmp.recycle()
                pre.recycle()
            }
        } finally {
            renderer.close()
            pfd.close()
        }
    }

    /**
     * OCR 1 ảnh bitmap đã tiền xử lý (ảnh đính kèm PNG/JPG...). Bitmap đã
     * được xám + tăng tương phản ở Extractor nên ở đây không xử lý lại.
     */
    override suspend fun ocrBitmap(bitmap: Bitmap): String = ocr(bitmap)

    private fun renderPage(r: PdfRenderer, index: Int): Bitmap {
        val page = r.openPage(index)
        try {
            val w = 2000
            val h = (page.height * (w.toFloat() / page.width)).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp
        } finally {
            page.close()
        }
    }

    /** Chuyển ảnh xám và tăng nhẹ độ tương phản giúp ML Kit nhận dấu tiếng Việt tốt hơn. */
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
                cont.resumeWithException(friendlyError(e))
            }
    }

    /**
     * Lần OCR đầu tiên Play Services phải tải model về: nếu không có mạng (hoặc
     * model chưa tải xong) ML Kit trả lỗi kỹ thuật, dịch ra tiếng Việt cho dễ hiểu.
     * Mã lỗi thô của thư viện (vd "k3.R0" — ngắn, không có khoảng trắng) user
     * đọc không hiểu nên cũng dịch ra câu chung (chi tiết đã ghi Logcat ở
     * Extractor, không để mã thô lọt ra UI).
     */
    private fun friendlyError(e: Exception): Exception {
        val msg = (e.message ?: "")
        val lower = msg.lowercase()
        return if ("download" in lower || "model" in lower || "unavailable" in lower) {
            Exception("Chưa tải được model OCR (lần đầu cần mạng để tải). Kiểm tra mạng rồi thử lại.")
        } else if (msg.isBlank() || (msg.length <= 16 && !msg.any { it.isWhitespace() })) {
            Exception("ML Kit chưa sẵn sàng (có thể model chưa tải xong hoặc Play Services lỗi). Kiểm tra mạng rồi thử lại.")
        } else {
            e
        }
    }
}
