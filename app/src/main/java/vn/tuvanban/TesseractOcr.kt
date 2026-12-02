package vn.tuvanban

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * OCR bằng Tesseract 5 (Tesseract4Android 4.9.0) + model tiếng Việt `vie`.
 *
 * Vì sao bỏ ML Kit Latin làm engine chính: ML Kit Text Recognition (Latin)
 * KHÔNG có model tiếng Việt — nó không xuất được dấu tiếng Việt (ơ, ư, đ, ệ...)
 * nên đọc văn bản scan sai dấu là giới hạn cố hữu. Tesseract `vie` là engine
 * offline tốt nhất hiện có cho văn bản in tiếng Việt (đã đo trên Law Viewer:
 * lỗi ~12,6% trên scan thật chinhphu.vn so với ~20,7% của PaddleOCR mặc định).
 * Bản Windows của Tủ văn bản cũng dùng Tesseract + `vie` — giờ 2 bản chung
 * một engine, kết quả giống nhau.
 *
 * - Dữ liệu `vie.traineddata` (bản tessdata_fast, 531 KB): tải 1 lần lúc OCR
 *   đầu tiên (cần mạng lần đó), lưu ở files/tessdata/, kiểm tra SHA-256 rồi
 *   mới dùng; các lần sau chạy offline hoàn toàn. Tải lỗi / máy không chạy
 *   được native → ném Exception để Extractor rớt về ML Kit.
 * - APK nặng thêm ~10 MB do .so native (chỉ giữ ABI ARM, xem build.gradle.kts).
 */
object TesseractOcr {
    private const val TRAINED_DATA_URL =
        "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/vie.traineddata"
    private const val TRAINED_DATA_SIZE = 531275L
    private const val TRAINED_DATA_SHA256 =
        "79df64caf7bcfb2a27df5042ecb6121e196eada34da774956995747636d5bfa1"

    private fun tessDir(context: Context): File =
        File(context.filesDir, "tessdata").apply { mkdirs() }

    private fun trainedDataFile(context: Context): File =
        File(tessDir(context), "vie.traineddata")

    /**
     * Chuẩn bị engine: đảm bảo `vie.traineddata` đã có và đúng (tải về nếu
     * chưa có), rồi init thử 1 lần để chắc máy chạy được (nạp .so native).
     * Lỗi ở đây được ném ra để bên gọi kịp fallback sang ML Kit.
     */
    suspend fun prepare(context: Context) {
        withContext(Dispatchers.IO) {
            ensureTrainedData(context)
            val api = try {
                TessBaseAPI()
            } catch (e: Throwable) {
                error("Máy này không chạy được Tesseract (${e.message ?: "thiếu thư viện native"}).")
            }
            try {
                // datapath = filesDir (chứa thư mục con tessdata/vie.traineddata).
                // Tesseract4Android không có end() như tess-two cũ — dọn dẹp
                // bằng recycle(), init có sẵn tham số OEM (LSTM only).
                if (!api.init(context.filesDir.absolutePath, "vie", TessBaseAPI.OEM_LSTM_ONLY)) {
                    error("Không khởi động được Tesseract.")
                }
            } finally {
                try {
                    api.recycle()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(8192)
            var n: Int
            while (input.read(buf).also { n = it } > 0) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isValid(f: File): Boolean {
        if (!f.exists() || f.length() != TRAINED_DATA_SIZE) return false
        return try {
            sha256(f) == TRAINED_DATA_SHA256
        } catch (_: Exception) {
            false
        }
    }

    private fun ensureTrainedData(context: Context) {
        val f = trainedDataFile(context)
        if (isValid(f)) return
        if (f.exists()) f.delete()
        val conn = (URL(TRAINED_DATA_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", "TuVanBan-Android")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                error(
                    "Không tải được dữ liệu OCR tiếng Việt (mạng lỗi ${conn.responseCode}). " +
                        "Kiểm tra mạng rồi thử lại."
                )
            }
            conn.inputStream.use { input ->
                f.outputStream().use { out -> input.copyTo(out) }
            }
        } finally {
            conn.disconnect()
        }
        if (!isValid(f)) {
            f.delete()
            error("Tải dữ liệu OCR tiếng Việt về nhưng file lỗi, kiểm tra mạng rồi thử lại.")
        }
    }

    /**
     * OCR nhiều bitmap đã tiền xử lý, init Tesseract 1 lần cho cả đợt.
     * Chạy trên Dispatchers.Default (nặng CPU native).
     */
    suspend fun ocrBitmaps(context: Context, bitmaps: List<Bitmap>): String =
        withContext(Dispatchers.Default) {
            val api = TessBaseAPI()
            try {
                if (!api.init(context.filesDir.absolutePath, "vie", TessBaseAPI.OEM_LSTM_ONLY)) {
                    error("Không khởi động được Tesseract.")
                }
                api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
                api.setVariable("preserve_interword_spaces", "1")
                val sb = StringBuilder()
                for (bmp in bitmaps) {
                    val text = synchronized(api) {
                        api.setImage(bmp)
                        api.utF8Text ?: ""
                    }
                    sb.append(text).append('\n')
                }
                sb.toString()
            } finally {
                try {
                    api.recycle()
                } catch (_: Exception) {
                }
            }
        }

    suspend fun ocrBitmap(context: Context, bitmap: Bitmap): String =
        ocrBitmaps(context, listOf(bitmap))
}
