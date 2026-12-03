package vn.tuvanban

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Test cho TextClean.kt (port từ Law Viewer): sửa lỗi trích text PDF
 * ("Hiê• u" → "Hiệu", "v ề" → "về") và phát hiện text layer rác.
 *
 * Các ví dụ "•" lấy đúng từ ghi chú của Law Viewer (đã kiểm chứng bằng
 * file thật Nghị quyết 04/2025/NQ-HĐTP, trích bằng PdfBox).
 */
class TextCleanTest {

    @Test
    fun repairDotBelow() {
        assertEquals("Hiệu", repairDotBelow("Hiê• u"))
        assertEquals("luật", repairDotBelow("luâ• t"))
        assertEquals("Bộ luật", repairDotBelow("Bô•  luâ• t"))
        // "•" đầu dòng (bullet) thì giữ nguyên, không đụng vào.
        assertEquals("• Mục 1", repairDotBelow("• Mục 1"))
        assertEquals("Không có dấu chấm", repairDotBelow("Không có dấu chấm"))
    }

    @Test
    fun repairSplitSyllable() {
        assertEquals("về", repairSplitSyllable("v ề"))
        assertEquals("Điều 2. về các tình tiết", repairSplitSyllable("Điều 2. v ề các tình tiết"))
        // Phụ âm + nguyên âm KHÔNG dấu cách nhau thì không gộp nhầm.
        assertEquals("c a", repairSplitSyllable("c a"))
    }

    @Test
    fun cleanExtractedText() {
        assertEquals("Hiệu lực về", cleanExtractedText("Hiê• u lực v ề"))
    }

    @Test
    fun garbageLayerDetected() {
        // 60 từ, 12 từ nghi (20% > 10%) → layer rác, phải OCR lại.
        val words = List(48) { "từ" } + listOf(
            "c6n", "t0", "{a", "|b", "x9y", "m2",
            "k3", "r0", "q7", "z1", "w8", "e5",
        )
        assertTrue(isGarbageTextLayer(words.joinToString(" ")))
    }

    @Test
    fun cleanLayerNotGarbage() {
        // Text sạch, đủ dài (≥ 50 từ), không từ nghi → không phải rác.
        val sentence = "Nghị quyết hướng dẫn áp dụng các tình tiết giảm nhẹ " +
            "trách nhiệm hình sự quy định tại Điều và Bộ luật Hình sự"
        assertFalse(isGarbageTextLayer((sentence + " ").repeat(3)))
    }

    @Test
    fun shortTextNeverGarbage() {
        // Dưới 50 từ thì không kết luận rác (tránh oan file ngắn).
        assertFalse(isGarbageTextLayer("c6n t0 {a |b"))
    }

    @Test
    fun garbageBoundary() {
        // Đúng 10% từ nghi thì chưa đủ ngưỡng rác (phải > 10% mới rác).
        val words = List(45) { "văn" } + listOf("c1n", "c2n", "c3n", "c4n", "c5n")
        assertFalse(isGarbageTextLayer(words.joinToString(" ")))
    }

    @Test
    fun docNumberNotSuspicious() {
        // Số hiệu văn bản ("04/2025/NQ-HĐTP") không bị tính là từ nghi —
        // nếu không thì mọi văn bản có số hiệu đều bị coi là layer rác.
        val sentence = "Số hiệu văn bản là 04/2025/NQ-HĐTP ban hành ngày 30 tháng 9 năm 2025"
        assertFalse(isGarbageTextLayer((sentence + " ").repeat(4)))
    }
}
