package vn.tuvanban

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Một mục kiểm tra nhận diện: nhãn + đạt/không + chi tiết tiếng Việt. */
data class OcrCheck(val label: String, val ok: Boolean, val detail: String)

/**
 * Chẩn đoán nhanh các bộ phận nhận diện (OCR) trên máy này — để lần sau
 * nhận diện lỗi là biết ngay nguyên nhân thật (model mất? Tesseract không
 * chạy? thiếu Play Services? PdfBox lỗi?), khỏi phải đoán.
 *
 * Không ném lỗi: mỗi mục kiểm tra đều bắt lỗi riêng, mục nào lỗi cũng hiện
 * rõ lý do. Chạy trên Dispatchers.IO (có khởi tạo engine + đọc file).
 */
suspend fun runOcrDiagnostics(context: Context): List<OcrCheck> = withContext(Dispatchers.IO) {
    val app = context.applicationContext
    val out = mutableListOf<OcrCheck>()

    // 1. File model Tesseract — kiểm tra TRƯỚC khi gọi prepare() (prepare sẽ
    // tự khôi phục model từ asset gói trong app nên phải đo trước).
    val tess = TesseractOcrEngine(app)
    val (modelStatus, modelDetail) = try {
        tess.modelStatus()
    } catch (e: Throwable) {
        TessModelStatus.INVALID to "Không kiểm tra được file model (${e.message ?: "lỗi không rõ"})"
    }
    out.add(
        OcrCheck(
            "Model OCR tiếng Việt (vie.traineddata)",
            modelStatus == TessModelStatus.OK,
            modelDetail,
        ),
    )

    // 2. Tesseract — prepare() kiểm tra đủ: model (copy từ asset nếu thiếu)
    // + init thử engine. Lỗi ở đây đã là câu tiếng Việt rõ nghĩa.
    val tessResult = try {
        tess.prepare(app)
        val restored = modelStatus != TessModelStatus.OK &&
            runCatching { tess.modelStatus().first }.getOrNull() == TessModelStatus.OK
        OcrCheck(
            "Tesseract (engine OCR chính)",
            true,
            "Khởi động được" + if (restored) " — model đã khôi phục từ bản gói trong app" else "",
        )
    } catch (e: Throwable) {
        OcrCheck("Tesseract (engine OCR chính)", false, shortReason(e))
    }
    out.add(tessResult)
    // Cập nhật lại mục model nếu prepare() vừa khôi phục nó.
    if (tessResult.ok && modelStatus != TessModelStatus.OK &&
        runCatching { tess.modelStatus().first }.getOrNull() == TessModelStatus.OK
    ) {
        out[0] = out[0].copy(
            ok = true,
            detail = "$modelDetail → đã khôi phục từ bản gói trong app, giờ đã đúng",
        )
    }

    // 3. Google Play Services (điều kiện để dùng ML Kit dự phòng).
    val playResult = try {
        val code = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app)
        if (code == ConnectionResult.SUCCESS) {
            OcrCheck("Google Play Services", true, "Đã cài, phiên bản tương thích")
        } else {
            OcrCheck("Google Play Services", false, playServicesReason(code))
        }
    } catch (e: Throwable) {
        OcrCheck("Google Play Services", false, "Không kiểm tra được (${shortReason(e)})")
    }
    out.add(playResult)

    // 4. ML Kit (dự phòng) — chỉ sẵn sàng khi có Play Services; model của nó
    // (~20 MB) do Play Services tự tải lần đầu khi OCR (không có API công khai
    // để kiểm tra model đã tải hay chưa nên chỉ báo trạng thái sẵn sàng).
    out.add(
        if (playResult.ok) {
            OcrCheck(
                "ML Kit (engine dự phòng)",
                true,
                "Sẵn sàng — model sẽ tự tải lần đầu khi OCR (cần mạng lần đó)",
            )
        } else {
            OcrCheck("ML Kit (engine dự phòng)", false, "Không dùng được vì thiếu Play Services")
        },
    )

    // 5. PdfBox (trích text layer PDF).
    out.add(
        try {
            PdfBoxTextExtractor.ensurePdfBox(app)
            OcrCheck("PdfBox (trích text trong PDF)", true, "Khởi động được")
        } catch (e: Throwable) {
            OcrCheck("PdfBox (trích text trong PDF)", false, shortReason(e))
        },
    )

    out
}

private fun playServicesReason(code: Int): String = when (code) {
    ConnectionResult.SERVICE_MISSING -> "Chưa cài Google Play Services trên máy này"
    ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED -> "Play Services đã cũ, cần cập nhật"
    ConnectionResult.SERVICE_DISABLED -> "Play Services đang bị tắt"
    ConnectionResult.SERVICE_INVALID -> "Play Services không hợp lệ trên máy này"
    else -> "Không dùng được (mã lỗi $code)"
}

/** Lý do ngắn, gọn cho chẩn đoán — cắt message dài, không để mã thô đứng một mình. */
private fun shortReason(e: Throwable): String {
    val m = (e.message ?: "").trim()
    if (m.isEmpty()) return "Lỗi không rõ (${e.javaClass.simpleName})"
    return m.take(160)
}
