package vn.tuvanban

import org.junit.Assert.assertEquals
import org.junit.Test

class DocParserTest {
    private val types = listOf("Bản án", "Nghị quyết", "Quyết định", "Chỉ thị", "Thông báo", "Công văn", "Kế hoạch", "Báo cáo")

    @Test
    fun quyetDinh() {
        val s = """
            THỦ TƯỚNG CHÍNH PHỦ
            Số: 15/2009/QĐ-TTg
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            Hà Nội, ngày 21 tháng 01 năm 2009
            QUYẾT ĐỊNH
            Về việc hưởng chế độ phụ cấp đặc thù quân sự
            THỦ TƯỚNG CHÍNH PHỦ
            Căn cứ Luật Tổ chức Chính phủ ngày 25 tháng 12 năm 2001;
            Điều 1. Áp dụng.
            Nơi nhận:
            KT. THỦ TƯỚNG
            PHÓ THỦ TƯỚNG
            - Như Điều 3;
            - Lưu: VT.
            Nguyễn Sinh Hùng
        """.trimIndent()
        val p = DocParser.parse(s, types, listOf("Chính phủ"))
        assertEquals("15/2009/QĐ-TTg", p.code)
        assertEquals("2009-01-21", p.date)
        assertEquals("Quyết định", p.docType)
        assertEquals("Quyết định về việc hưởng chế độ phụ cấp đặc thù quân sự", p.title)
        assertEquals("Thủ Tướng Chính Phủ", p.issuer)
        assertEquals("Phó thủ tướng", p.position)
        assertEquals("Nguyễn Sinh Hùng", p.signer)
    }

    @Test
    fun congVan() {
        val s = """
            ỦY BAN NHÂN DÂN CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            TỈNH ABC Độc lập - Tự do - Hạnh phúc
            SỞ Y TẾ
            Số: 123 /SYT-NVY Hà Nội, ngày 5 tháng 3 năm 2024
            V/v hướng dẫn công tác phòng chống dịch
            Kính gửi: Các bệnh viện
            Nơi nhận: GIÁM ĐỐC
            - Như trên;
            (Đã ký)
            TRẦN VĂN BÌNH
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("123/SYT-NVY", p.code)
        assertEquals("2024-03-05", p.date)
        assertEquals("Công văn", p.docType)
        assertEquals("Công văn về việc hướng dẫn công tác phòng chống dịch", p.title)
        assertEquals("Giám đốc", p.position)
        assertEquals("Trần Văn Bình", p.signer)
    }

    @Test
    fun baoCaoVietTat() {
        val s = """
            UBND HUYỆN X
            Số: 45/BC-UBND
            CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM
            Độc lập - Tự do - Hạnh phúc
            X, ngày 1 tháng 12 năm 2023
            BÁO CÁO
            Kết quả thực hiện nhiệm vụ năm 2023
            và phương hướng năm 2024
            Căn cứ Kế hoạch số 1;
            TM. ỦY BAN NHÂN DÂN
            CHỦ TỊCH
            Lê Thị Cúc
        """.trimIndent()
        val p = DocParser.parse(s, types, emptyList())
        assertEquals("UBND Huyện X", p.issuer)
        assertEquals("Báo cáo kết quả thực hiện nhiệm vụ năm 2023 và phương hướng năm 2024", p.title)
        assertEquals("Lê Thị Cúc", p.signer)
    }
}
