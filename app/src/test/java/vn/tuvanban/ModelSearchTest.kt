package vn.tuvanban

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelSearchTest {
    @Test
    fun foldViRemovesDiacriticsAndHandlesD() {
        assertEquals("quyet dinh", foldVi("Quyết định"))
        assertEquals("cong hoa xa hoi chu nghia viet nam", foldVi("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM"))
        assertEquals("dang - doan the", foldVi("Đảng - Đoàn thể"))
    }

    @Test
    fun haystackMatchesWithoutAccents() {
        val doc = Doc(
            id = "doc_1",
            code = "15/2009/QĐ-TTg",
            title = "Quyết định về việc hưởng chế độ phụ cấp đặc thù",
            issuer = "Thủ tướng Chính phủ",
        )
        val h = haystack(doc)
        assertTrue(h.contains(foldVi("quyet dinh")))
        assertTrue(h.contains(foldVi("phu cap dac thu")))
        assertTrue(h.contains(foldVi("thu tuong")))
        assertFalse(h.contains(foldVi("thong bao")))
    }

    @Test
    fun dateConversionAndDownloadName() {
        assertEquals("2009-01-21", vnToIso("21/01/2009"))
        assertEquals("", vnToIso("   "))
        assertNull(vnToIso("31/02/2009"))
        assertEquals("21/01/2009", isoToVn("2009-01-21"))

        val doc = Doc(
            id = "doc_1",
            type = "Quyết định",
            code = "15/2009/QĐ-TTg",
            date = "2009-01-21",
            fileName = "van_ban.pdf",
        )
        assertEquals("Quyết định 15.2009.QĐ-TTg_21.01.2009.pdf", makeDownloadName(doc))
    }
}
