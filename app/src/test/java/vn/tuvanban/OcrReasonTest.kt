package vn.tuvanban

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

/**
 * Test cho translateOcrReason + OcrEnginesFailedException (OcrFailureLog.kt):
 * mã lỗi thô của thư viện phải được dịch ra tiếng Việt, không hiện nguyên
 * xi mà không dịch; màn sửa văn bản vẫn giữ message chung thân thiện.
 */
class OcrReasonTest {

    @Test
    fun rawCodeTranslated() {
        val msg = translateOcrReason(Exception("k3.R0"))
        assertTrue(msg.contains("k3.R0"))
        assertTrue(msg.contains("chưa rõ nguyên nhân"))
    }

    @Test
    fun blankMessageHasReason() {
        val msg = translateOcrReason(Exception(""))
        assertTrue(msg.startsWith("Lỗi không rõ"))
    }

    @Test
    fun vietnameseMessageKept() {
        val msg = translateOcrReason(Exception("Không mở được file PDF."))
        assertEquals("Không mở được file PDF.", msg)
    }

    @Test
    fun fileNotFoundTranslated() {
        val msg = translateOcrReason(FileNotFoundException("/tmp/x.pdf: open failed"))
        assertTrue(msg.contains("Không tìm thấy file"))
    }

    @Test
    fun modelDownloadKeywordTranslated() {
        val msg = translateOcrReason(Exception("Waiting for the text recognition model to be downloaded."))
        assertTrue(msg.contains("Chưa tải được model OCR"))
    }

    @Test
    fun nativeLibKeywordTranslated() {
        val msg = translateOcrReason(Exception("dlopen failed: library \"libtesseract.so\" not found"))
        assertTrue(msg.contains("Không nạp được thư viện OCR"))
    }

    @Test
    fun bothEnginesFailedCarriesReasons() {
        val e = OcrEnginesFailedException("OCR PDF", "Tesseract lỗi A", "ML Kit lỗi B")
        assertEquals("OCR PDF", e.kind)
        assertEquals("Tesseract lỗi A", e.tessReason)
        assertEquals("ML Kit lỗi B", e.mlReason)
        assertTrue(e.message!!.startsWith("Không nhận diện được file này"))
    }

    @Test
    fun rawCodeP5T0Translated() {
        // Mã mới gặp trên file NQ 04/2025 (13:30 04/12/2026): cùng họ với
        // "k3.R0" trước đây, hậu tố đổi R0 -> T0.
        val msg = translateOcrReason(Exception("p5.T0"))
        assertTrue(msg.contains("p5.T0"))
        assertTrue(msg.contains("chưa rõ nguyên nhân"))
    }

    @Test
    fun formatEngineReasonsTwoLines() {
        assertEquals(
            "Tesseract: lỗi A\nML Kit: lỗi B",
            formatEngineReasons("lỗi A", "lỗi B"),
        )
    }

    @Test
    fun formatEngineReasonsBlankMeansNotRun() {
        // Chỉ 1 engine lỗi: dòng còn lại ghi rõ là không chạy, không để trống.
        assertEquals(
            "Tesseract: không chạy/không lỗi\nML Kit: lỗi B",
            formatEngineReasons("", "lỗi B"),
        )
    }
}
