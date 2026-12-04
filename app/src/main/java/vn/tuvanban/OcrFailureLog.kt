package vn.tuvanban

import android.content.Context
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Lỗi nhận diện gần nhất — để màn "Kiểm tra nhận diện" hiện được lý do
 * thật thay vì chỉ báo "không nhận diện được".
 *
 * Bối cảnh (04/12/2026): màn chẩn đoán cho cả 5 mục xanh (model đủ, init
 * đều ổn) mà nhận diện file thật vẫn lỗi — vì lỗi nằm ở lúc CHẠY thật
 * (mở file, OCR từng trang) còn chi tiết chỉ ghi vào Logcat, user không
 * đọc được. Từ bản này, mỗi lần nhận diện thất bại đều ghi lại ở đây
 * (file nhỏ trong filesDir, ghi đè lần lỗi mới nhất) để màn chẩn đoán
 * hiện ra cho user chụp gửi lại.
 */
data class LastOcrError(
    val fileName: String,
    val timeMs: Long,
    val stage: String,
    val detail: String,
    /** Id văn bản đã lưu (khi lỗi từ "Nhận diện lại" file đính kèm) — "" nếu file mới chọn chưa lưu. */
    val docId: String = "",
    /** Tên bản copy giữ lại trong filesDir khi nhận diện file mới chọn bị lỗi — "" nếu không giữ được. */
    val keptFile: String = "",
    /** Lý do riêng của Tesseract (khi lỗi là OcrEnginesFailedException) — "" nếu không có. */
    val tessReason: String = "",
    /** Lý do riêng của ML Kit — "" nếu không có. */
    val mlReason: String = "",
    /** Kết quả bước text layer của lần nhận diện thật — "" nếu không có / không phải PDF. */
    val layerInfo: String = "",
)

/**
 * Lỗi khi cả 2 engine OCR đều thất bại — mang theo lý do riêng của từng
 * engine (đã dịch ra tiếng Việt) để màn chẩn đoán phân biệt được nguyên
 * nhân, thay vì chỉ thấy câu chung chung. Message của exception vẫn là
 * câu chung thân thiện như cũ nên màn sửa văn bản không đổi gì
 * (xem friendlyOcrError ở EditScreen.kt).
 */
class OcrEnginesFailedException(
    /** "OCR PDF" hoặc "OCR ảnh" — bước nào của pipeline. */
    val kind: String,
    /** Lý do Tesseract lỗi (đã dịch). */
    val tessReason: String,
    /** Lý do ML Kit lỗi (đã dịch), hoặc "không dùng được vì thiếu Play Services". */
    val mlReason: String,
) : Exception("Không nhận diện được file này. Hãy kiểm tra file còn mở được không, hoặc nhập thông tin bằng tay.")

object OcrFailureLog {
    private const val FILE_NAME = "ocr_last_error.json"

    /** Ghi đè bản ghi lỗi gần nhất (chỉ giữ 1 lần lỗi mới nhất). Không ném lỗi. */
    fun record(
        context: Context,
        fileName: String,
        stage: String,
        detail: String,
        docId: String? = null,
        keptFile: String? = null,
        tessReason: String? = null,
        mlReason: String? = null,
        layerInfo: String? = null,
    ) {
        runCatching {
            val json = org.json.JSONObject()
                .put("fileName", fileName)
                .put("timeMs", System.currentTimeMillis())
                .put("stage", stage)
                .put("detail", detail)
                .put("docId", docId ?: "")
                .put("keptFile", keptFile ?: "")
                .put("tessReason", tessReason ?: "")
                .put("mlReason", mlReason ?: "")
                .put("layerInfo", layerInfo ?: "")
            File(context.filesDir, FILE_NAME).writeText(json.toString())
        }
    }

    /** Ghi lỗi từ một exception nhận diện — tự suy ra giai đoạn + lý do. */
    fun recordError(
        context: Context,
        fileName: String,
        e: Throwable,
        docId: String? = null,
        keptFile: String? = null,
        layerInfo: String? = null,
    ) {
        when (e) {
            is OcrEnginesFailedException -> record(
                context,
                fileName,
                e.kind,
                formatEngineReasons(e.tessReason, e.mlReason),
                docId,
                keptFile,
                tessReason = e.tessReason,
                mlReason = e.mlReason,
                layerInfo = layerInfo,
            )
            else -> record(context, fileName, "Nhận diện", translateOcrReason(e), docId, keptFile, layerInfo = layerInfo)
        }
    }

    /** Đọc bản ghi lỗi gần nhất, null khi chưa có lần nào lỗi (hoặc file hỏng). */
    fun load(context: Context): LastOcrError? {
        return try {
            val f = File(context.filesDir, FILE_NAME)
            if (!f.exists()) return null
            val json = org.json.JSONObject(f.readText())
            LastOcrError(
                fileName = json.optString("fileName", ""),
                timeMs = json.optLong("timeMs", 0L),
                stage = json.optString("stage", ""),
                detail = json.optString("detail", ""),
                docId = json.optString("docId", ""),
                keptFile = json.optString("keptFile", ""),
                tessReason = json.optString("tessReason", ""),
                mlReason = json.optString("mlReason", ""),
                layerInfo = json.optString("layerInfo", ""),
            ).takeIf { it.fileName.isNotEmpty() && it.timeMs > 0 }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Hai dòng lý do riêng từng engine — dùng chung cho bản ghi lỗi gần nhất
 * và màn chẩn đoán, để lần sau nhìn là biết mã lỗi (vd "p5.T0") thuộc về
 * engine nào. Engine nào không chạy (chỉ 1 engine lỗi) thì ghi
 * "không chạy/không lỗi" ở dòng đó thay vì để trống.
 */
fun formatEngineReasons(tessReason: String, mlReason: String): String {
    val t = tessReason.ifBlank { "không chạy/không lỗi" }
    val m = mlReason.ifBlank { "không chạy/không lỗi" }
    return "Tesseract: $t\nML Kit: $m"
}

/**
 * Dịch lý do lỗi OCR ra tiếng Việt rõ nghĩa, dùng chung cho màn chẩn đoán
 * và bản ghi lỗi gần nhất. Mã lỗi thô của thư viện (vd "k3.R0" — một token
 * ngắn, không khoảng trắng) không hiện nguyên xi mà không dịch: dịch ra
 * câu chung rồi giữ mã trong ngoặc để còn đối chiếu với log kỹ thuật.
 */
fun translateOcrReason(e: Throwable): String {
    val raw = (e.message ?: "").trim()
    if (raw.isEmpty()) return "Lỗi không rõ (${e.javaClass.simpleName})"
    val lower = raw.lowercase()
    if (e is java.io.FileNotFoundException) {
        return "Không tìm thấy file (file có thể đã bị xóa hoặc chưa lưu xong)."
    }
    val isRawCode = Regex("^[A-Za-z0-9_.\\-]{1,24}$").matches(raw)
    if (isRawCode) {
        return "Engine OCR báo lỗi nội bộ, chưa rõ nguyên nhân (mã: $raw). Hãy thử nhận diện lại, nếu vẫn lỗi thì chụp màn Kiểm tra nhận diện gửi lại."
    }
    if ("dlopen" in lower || "unsatisfiedlink" in lower || "library" in lower) {
        return "Không nạp được thư viện OCR của máy này (thiếu file native)."
    }
    if ("download" in lower || "model" in lower || "unavailable" in lower) {
        return "Chưa tải được model OCR (lần đầu cần mạng để tải). Kiểm tra mạng rồi thử lại."
    }
    if ("unable to resolve host" in lower || "connectexception" in lower ||
        "network" in lower || "timeout" in lower
    ) {
        return "Lỗi mạng khi chuẩn bị OCR. Kiểm tra mạng rồi thử lại."
    }
    return raw.take(300)
}

/** "04/12/2026 08:57" — giờ hệ thống của máy. */
fun formatOcrTime(ms: Long): String {
    return try {
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
    } catch (_: Exception) {
        ""
    }
}
